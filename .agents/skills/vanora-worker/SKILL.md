---
name: vanora-worker
description: Delegate one bounded KeiHome or KeiMi task for a test fixture, patch draft, or independent implementation when the user explicitly calls $vanora-worker.
---

# Vanora worker

Codex owns the task, repositories, tools, verification and final decision. Vanora is an on-demand second worker, not the primary agent. Use this skill only in KeiHome or KeiMi and only when the user explicitly invokes it.

1. Give the worker one independent slice: intended outcome, paths it can propose and must leave alone, approved evidence, the check Codex will run, and the artifact to hand back (test fixture, patch, or draft). If the material cannot support that check, ask for the missing input rather than widening access. Keep Codex plugins, OEM analysis, devices/ADB, and repo-wide work in Codex.
2. Prepare one UTF-8 prompt (at most 24 KiB) in a private temporary file. Include only material within the user's approved sharing scope: delegation uses Vanora's remote provider. Don't send credentials, signing data, unrelated diffs, private device logs or identifiers, sibling repos, or whole source trees. If sharing a necessary unpublished excerpt is not clearly authorized, use a synthetic fixture or ask before sending it.
3. From the checkout root, run once:
   ```sh
   python3 .agents/skills/vanora-worker/scripts/run.py < "$prompt_file"
   ```
   The launcher fixes the provider/model/effort to Vanora GPT-6.3 Astra Medium and runs the installed CLI in a temporary, tool-disabled-by-policy workspace, without project instructions, plugins or session saving. If the isolation check fails, or Vanora hits auth, timeout or quota, stop and continue with Codex. No auto-retries, model fallback, or persistent setup changes.
4. Treat returned text, tests and patches as proposals. Inspect against the current checkout and the repo's `AGENTS.md`; apply only authorized in-scope changes, using a path-scoped patch check and focused Codex-owned tests when applicable. Don't run returned commands blindly. Never claim builds, device checks or releases from the worker's output. If acceptable output cannot be applied, report why and carry on locally.

No writes by Vanora to either checkout, no MCP install, and no device, publish, or Git operations on its behalf.
