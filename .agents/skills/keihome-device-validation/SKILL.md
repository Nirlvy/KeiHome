---
name: keihome-device-validation
description: Validate KeiHome on an authorized Android device. Use for in-place APK deployment, API 102 hot reload, Phone/Pad visual QA, or actual icon-pack and Monet application. Use focused repository checks directly for source-only work.
---

# KeiHome device validation

Confirm the authorized serial, form factor, installed builds, and scope; pass
the serial to every device command. Reuse a fixture or receipt only when its
identities match live inputs. For read-only status and log snapshots, use
[device-inspect.py](../../../scripts/device-inspect.py) with
`--serial SERIAL` before the subcommand.

For a multi-stage Codex task, pick one reported surface and one exact fixture
first. Name the observations that would pass or fail the requested device gate;
a before/after capture should match device, display size, build, and state. Do
not extend to another fixture or device just to turn a blocked gate green.

## Choose the checks

- **App UI.** Use the focused groups in [testing.md](../../../docs/testing.md).
  For shared layout changes, exercise the actual Phone and Pad windows. Check
  selection, scroll position, overlay coverage, and touch ownership when they
  are affected. Capture real UI at the reported state and use the relevant
  interaction fixtures from the [Pad guide](../../../docs/pad-adaptive-ui.md).
- **APK deployment and API 102.** For the managed HyperOS Phone and Pad AVDs, consult
  [the deployment script](../../../scripts/deploy-hyperos-avd.py) and its
  `--help` (use `--rollback-on-failure` when iterating on native changes so a
  failed reload restores the prior whole APK via `adb install -r -d` without
  `setprop` or raw `.so` pushes). Pass the authorized serial explicitly and save
  `--evidence` with the task artifacts. Follow the readiness checks in
  [testing.md](../../../docs/testing.md). Record the installed APK identity,
  `tombstones.json` / `crash-delta.log` (or `device-inspect.py tombstones` on
  physical devices) proving zero new tombstones or fatal crashes, and
  `all-target-reloads.json` to report observed outcomes and coverage gaps. If
  packaged native bytes change, verify the native load separately using the
  [launcher matrix](../../../docs/launcher-native-matrix.md).
- **Launcher cold boot.** For a framework candidate boot test, follow the
  [cold-boot acceptance procedure](../../../docs/testing.md#lsposed-cold-boot-on-the-native-hyperos-launcher).
  Collect stable foreground HOME, boot crash buffer, and native load evidence
  for the live launcher PID from the same boot.
- **Icon packs and Monet.** Follow the [rendering contracts](../../../docs/icon-rendering-contracts.md).
  For a reported import or visual issue, start with the exact source pack and
  reproduce through the normal UI. Verify the applied theme and visible
  artwork at the affected surface, including light/dark or palette transitions
  as applicable. For a release, use the full
  [icon-pack acceptance gate](../../../docs/release-iconpack-acceptance.md) and
  confirm the live device matches the selected workflow.
- **Performance.** Compare the same build type, scenario, device state, and
  workload before and after. Keep measured stages and cache states explicit.
  Use the Android profiler skill when a trace or allocation profile is needed.

## Preserve and verify state

Before a test temporarily changes theme, palette, appearance, custom selections,
or rotation, capture the relevant starting state. Restore and verify that state
after the test, including after failure. Retain the original reporter fixtures
and the APK, mapping, and receipts needed to identify the tested build.

For installation-only work, use the in-place update rules in
[AGENTS.md](../../../AGENTS.md#device-work); check candidate identity and
installation only. Do not substitute a different device, fixture, or acceptance
gate without approval. If a device gate is blocked, finish independent
authorized checks and report the device/build and missing evidence separately.
