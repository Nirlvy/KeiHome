# Contributing to KeiHome

Focused pull requests for translations, corrections, and app improvements are
welcome. Explain the affected behavior, keep unrelated changes separate, and
include the checks relevant to the change.

Start with the [project structure guide](docs/project-structure.md) to find the
code or build convention that owns the behavior.

For language contributions, start with the [localization guide](docs/localization.md).
It covers the English fallback, feature resource files, partial new languages,
App language registration, fixed source identities, and a Python-only audit:

```sh
python3 scripts/checks.py i18n --run
```

Use the [OEM terminology reference](docs/oem-localization-reference.md) when a
label refers to a system destination. Include the language, affected page, and
OEM/OS version when reporting a translation issue. Preserve canonical source
links and attribution; contribute original translations rather than copied
OEM resources.

For code changes, see the [testing guide](docs/testing.md) and choose the
smallest relevant check group with `python3 scripts/checks.py --list`. The
checks runner previews commands unless `--run` is passed. Include the actual
validation performed and any remaining limitation in the pull request.

Pull requests use the repository template to keep scope, localization,
verification, visual checks, and compatibility notes visible to reviewers.
Every pull request runs separate wrapper, resource, `build-logic`, JVM, and
Debug lint/build jobs. Pushes to `main` run the same gates and then publish
Debug and Release APK artifacts for maintainers to inspect. The workflow needs
read access to the public MIUIX GitHub Packages snapshot repository so
dependency resolution matches local builds.

## Codex guidance

Keep project-wide requirements in [AGENTS.md](AGENTS.md) and recurring device
checks in the [device-validation skill](.agents/skills/keihome-device-validation/SKILL.md).
Reusable engineering skills for DexKit (`dexkit-android-xposed`), libxposed API 102
hot reload (`libxposed-api102-hotreload`), Android ARM64 native hooking
(`android-arm64-native-hook`), and MIUIX OS4 Glass/snapshot workflows
(`miuix-os4-adaptation`, `miuix-snapshot-migration`, `miuix-glass-mishka-reference`)
are also maintained in [`.agents/skills/`](.agents/skills/) for forks and contributors.
For a difficult Codex task, specify the outcome and the smallest proof that
would falsify it. Start with the affected owner and a current receipt or
reproducer; consult only the prior decisions that resolve a real ambiguity.
When replacing overlapping paths, make one representative journey pass before
widening the change. Do not redesign adjacent flows just to simplify a diff.

For example, for an icon-pack fallback regression, start with the same exact
pack, affected entry, and expected mapping. Prove the owning resolver behavior
with a focused check, then distinguish preview, publication, and actual visible
application on the authorized target. For a shared Phone/Pad interaction,
capture the affected state or transition on both applicable windows. Match
visuals against the intended behavior rather than counting screenshots.

Use Persistent only when the user selects it for bounded multi-stage work with
a repeatable gate and a stop boundary (blocked required fixture, device, or
authorization; or the agreed investigation budget). An ordinary fix needs no
special mode. With authorized delegation, assign non-overlapping paths, the
check and expected return artifact; keep the parent as owner of shared device,
Gradle, application, and final verification. Vanora stays an explicitly invoked
draft worker in KeiHome, not a device or publishing route.

When revising agent guidance, change one broad rule at a time and compare the
same inputs, tools, model, effort, and acceptance rubric. Use a positive
mapping and a meaningful fallback case; a source-only comparison is not a
device pass. See the [official migration guide](https://developers.openai.com/api/docs/guides/latest-model?model=gpt-6.3-astra),
[Gabriel's simplification example](https://x.com/gabriel1/status/2130749150522114306),
and [Codez's practical workflow](https://x.com/0xcodez/status/2131667061084446925).
