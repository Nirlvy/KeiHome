#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
"""Summarize one Home process's threadtime logcat, without printing asset paths."""

import argparse
import collections
import re

HEADER = re.compile(
    r"^\d+-\d+\s+\S+\s+(\d+)\s+\d+\s+\w\s+(flutter|rust_maml_sdk)\s*:\s*(.*)"
)
INIT = re.compile(
    r"init_maml with info : MamlInfo \{ id: (\d+), path: .*?inner_path: (None|Some)"
)
INTERVAL = re.compile(r"Maml:(\d+) updateRefreshInterval:(\d+)ms")


FOLDER = re.compile(
    r"MamlIconWidget _refreshMamlState: (\S+) (folder_icon_)?mamlIcon_(\S+) "
    r"isResume=(true|false)\b"
)


FOLDER_DISPOSE = re.compile(r"MamlIconWidget dispose: (\S+) (folder_icon_)?mamlIcon_(\S+)\b")


def folder_states(lines):
    """Pair only observed counterparts. Transitions may legitimately overlap."""
    states = {}
    pid = None
    for line in lines:
        header = HEADER.match(line)
        if not header:
            continue
        current, tag, message = header.groups()
        if pid is not None and pid != current:
            raise ValueError("mixed launcher PIDs, capture a single process")
        pid = current
        if tag != "flutter":
            continue
        disposed = FOLDER_DISPOSE.search(message)
        if disposed:
            app, preview, key = disposed.groups()
            states.setdefault((app, key), {})[bool(preview)] = False
            continue
        match = FOLDER.search(message)
        if match:
            app, preview, key, active = match.groups()
            states.setdefault((app, key), {})[bool(preview)] = active == "true"
    labels = {(True, False): "preview", (False, True): "expanded",
              (False, False): "paused", (True, True): "both"}
    return collections.Counter(labels[pair[True], pair[False]]
                               for pair in states.values() if len(pair) == 2)


def summarize(lines):
    intervals = {}
    sources = {}
    drawer = {}
    resumes = collections.Counter()
    pid = None
    for line in lines:
        header = HEADER.match(line)
        if not header:
            continue
        current, tag, message = header.groups()
        if pid is not None and pid != current:
            raise ValueError("mixed launcher PIDs, capture a single process")
        pid = current
        if tag == "rust_maml_sdk":
            init = INIT.search(message)
            if init:
                key, inner = init.groups()
                sources[key] = "archive" if inner == "Some" else "standalone"
                intervals.pop(key, None)
            continue
        update = INTERVAL.search(message)
        if update:
            key, interval = update.groups()
            intervals[key] = int(interval)
        if "MamlIconWidget _refreshMamlState:" in message:
            match = re.search(
                r" ((?:drawer_[0-9]{1,10}|recommend)_mamlIcon_\S+) isResume=(true|false)\b",
                message,
            )
            if match:
                drawer[match[1]] = match[2] == "true"
        if "MamlVisibility | resume |" in message and "tag=sd_maml_cell_" in message:
            reason = re.search(r" reason=(\S+)", message)
            if reason:
                resumes[reason[1]] += 1
    if not intervals:
        raise ValueError("no refresh intervals found in this capture")
    rates = collections.Counter(
        (sources.get(key, "unknown"), ms) for key, ms in intervals.items()
    )
    return rates, sum(drawer.values()), len(drawer), resumes


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=argparse.FileType("r", encoding="utf-8"))
    parser.add_argument("--folder", action="store_true",
                        help="Last reported state of paired preview and expanded icons")
    args = parser.parse_args()
    try:
        if args.folder:
            pairs = folder_states(args.log)
            if not pairs:
                parser.error("no matching preview and expanded keys")
            print("Last reported folder pairs", dict(sorted(pairs.items())))
            raise SystemExit(0)
        rates, resumed, seen, reasons = summarize(args.log)
    except ValueError as error:
        parser.error(str(error))
    print("Last reported intervals (not measured frames)")
    for (source, ms), count in sorted(rates.items()):
        print(f"  {source} {ms} ms x {count}")
    print(f"Drawer keys last reporting resume {resumed}/{seen}")
    for reason, count in sorted(reasons.items()):
        print(f"Carousel resume {reason} x {count}")
