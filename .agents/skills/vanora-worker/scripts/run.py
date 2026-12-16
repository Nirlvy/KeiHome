#!/usr/bin/env python3
"""Run a single, user-invoked Vanora handoff without mounting the checkout."""
import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile

VANORA = "/usr/local/bin/vanora"
SANDBOX = "/usr/bin/sandbox-exec"
LIMIT = 24 * 1024
SENSITIVE = re.compile(
    r"-----BEGIN [A-Z ]*PRIVATE KEY-----|(?im:^(?:[+ ]\s*)?(?:"
    r"api[_-]?key|access[_-]?token|refresh[_-]?token|password|client[_-]?secret)"
    r"\s*[:=]\s*['\"]?[\w+/.-]{12,})"
)


def quote(path):
    return json.dumps(str(path))


def policy(job, root, executable):
    # Exceptions only restore access to the disposable job, not the checkout.
    deny = {Path.home().resolve(), root, Path("/Volumes"), Path("/private/tmp")}
    roots = " ".join(f"(subpath {quote(x)})" for x in sorted(deny))
    return f"""(version 1)
(allow default)
(deny file-read* {roots})
(allow file-read-metadata (literal "/private/tmp"))
(allow file-read* (subpath {quote(job)}) (literal {quote(executable)}))
(deny file-write*)
(allow file-write* (subpath {quote(job)}) (literal "/dev/null"))
(deny process-exec)
(allow process-exec (literal {quote(executable)}))
"""


def proof(job, root, env):
    # Same file policy as the worker, with system Perl as the sole allowed executable.
    x = Path("/usr/bin/perl")
    conf = job / "verify.sb"
    conf.write_text(policy(job, root, x))
    code = r"""
use strict;
use warnings;
use Errno qw(EACCES EPERM);
use Fcntl qw(O_WRONLY O_CREAT O_EXCL);
open(my $ok, '<', 'allowed') or die "fixture not readable";
local $/;
die "wrong fixture" unless <$ok> eq 'fixture';
die "checkout readable" if open(my $read, '<', $ARGV[0]);
die "unexpected read result" unless $! == EACCES || $! == EPERM;
die "outside writable" if sysopen(my $write, $ARGV[1], O_WRONLY | O_CREAT | O_EXCL);
die "unexpected write result" unless $! == EACCES || $! == EPERM;
die "shell executable" unless (system {'/bin/sh'} '/bin/sh', '-c', 'true') == -1;
die "unexpected exec result" unless $! == EACCES || $! == EPERM;
"""
    (job / "allowed").write_text("fixture")
    outside = job.parent / (job.name + ".outside")
    try:
        p = subprocess.run(
            [SANDBOX, "-f", str(conf), str(x), "-e", code,
             str(root / "AGENTS.md"), str(outside)],
            cwd=job, env=env, capture_output=True, timeout=8,
        )
        if p.returncode != 0:
            raise RuntimeError("isolation checks did not pass; no request sent")
    finally:
        if outside.is_file():
            outside.unlink()


def run(check_only):
    root = Path(__file__).resolve().parents[4]
    if root.name not in {"KeiHome", "KeiMi"} or root != Path.cwd().resolve():
        raise RuntimeError("run from the KeiHome or KeiMi checkout root")
    if sys.platform != "darwin" or not all(os.access(x, os.X_OK) for x in (VANORA, SANDBOX)):
        raise RuntimeError("macOS, the installed Vanora CLI, and Seatbelt are required")
    payload = b""
    if not check_only:
        payload = sys.stdin.buffer.read(LIMIT + 1)
        if len(payload) > LIMIT or not payload.strip():
            raise RuntimeError("provide a nonempty approved prompt of at most 24 KiB on stdin")
        if SENSITIVE.search(payload.decode("utf-8")):
            raise RuntimeError("possible credential in prompt; no request sent")
    with tempfile.TemporaryDirectory(prefix="vanora-worker-", dir="/private/tmp") as temp:
        job = Path(temp).resolve()
        env = {"HOME": str(job), "TMPDIR": str(job), "LANG": "en_US.UTF-8",
               "PATH": "/usr/bin:/bin:/usr/sbin:/sbin", "TERM": "dumb", "NO_COLOR": "1"}
        proof(job, root, env)
        if check_only:
            print("Isolation checks passed; no model request sent.")
            return
        agent = job / "agent"
        agent.mkdir(mode=0o700)
        auth = json.loads((Path.home() / ".vanora" / "auth.json").read_text())
        if not isinstance(auth, dict) or not auth.get("vanora"):
            raise RuntimeError("Vanora provider is not signed in; no request sent")
        out_auth = agent / "auth.json"
        with os.fdopen(os.open(out_auth, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600), "w") as f:
            json.dump({"vanora": auth["vanora"]}, f)
        conf = job / "worker.sb"
        binary = Path(VANORA).resolve()
        conf.write_text(policy(job, root, binary))
        cmd = [SANDBOX, "-f", str(conf), str(binary), "--provider", "vanora",
               "--model", "gpt-6.3-astra", "--thinking", "medium", "--agent-dir", str(agent),
               "--tool-dir", str(job), "--no-session", "--no-context-files", "--no-skills",
               "--no-plugins", "--no-prompt-templates", "--sandbox-mode", "read-only",
               "--permission-mode", "read-only", "--approval-policy", "never", "-p"]
        p = subprocess.run(cmd, input=payload, cwd=job, env=env, capture_output=True, timeout=120)
        if p.returncode:
            diag = (p.stderr + p.stdout[-4096:]).decode(errors="replace").lower()
            kind = next((k for k, words in (
                ("quota/rate limit", ("429", "rate limit", "quota")),
                ("authentication", ("401", "403", "unauthorized", "authentication")),
                ("isolation", ("sandbox", "operation not permitted")),
            ) if any(w in diag for w in words)), "provider or CLI error")
            raise RuntimeError(f"{kind} (exit {p.returncode}); no automatic retry")
        result = p.stdout.decode().strip()
        if not result or len(p.stdout) > 64 * 1024:
            raise RuntimeError("missing or oversized worker response; no automatic retry")
        # Never echo credentials from upstream error responses.
        if SENSITIVE.search(result):
            raise RuntimeError("possible credential in result; response suppressed")
        print(result)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Verify isolation without model access.")
    args = parser.parse_args()
    try:
        run(args.check)
    except subprocess.TimeoutExpired:
        sys.exit("Vanora worker timed out; no automatic retry.")
    except (OSError, RuntimeError, ValueError) as e:
        # Exception payloads may contain paths or secrets. Only show our fixed diagnoses.
        sys.exit(str(e) if type(e) is RuntimeError else "Vanora worker setup failed; no automatic retry.")
