# MIUIX 301cdfcc snapshot

KeiHome moved from `0.9.5-aae541d3-SNAPSHOT` to `0.9.5-301cdfcc-SNAPSHOT`
on December 14, 2026. Publish run `49006236220` succeeded for
`301cdfccd0b7b84bf2f232b03cda8c6455026b5a` (`main` HEAD at the time of audit).
The comparison covers 12 commits.
[Publish run](https://github.com/compose-miuix-ui/miuix/actions/runs/49006236220)
· [Upstream comparison](https://github.com/compose-miuix-ui/miuix/compare/aae541d3...301cdfcc)

| Upstream change | KeiHome integration |
| --- | --- |
| Unified `navigationBarBottomPadding` across `NavigationBar` and `GlassNavigationBar` (`d035bac1`) and compacted fixed navigation bars above large bottom insets (`5c732e11`). | `KeiHomeGlassNavigationBar` delegates directly to `GlassNavigationBar` and inherits the unified inset behavior automatically. `IosLiquidGlassNavigationBar` retains its separate iOS-style bottom geometry and inset calculation. |
| `GlassScrollableTabRow` expands horizontal and vertical scroll bounds so edge shadows are not clipped (`e2e92df3`). | KeiHome retains `Os4ViewTabs` / `Os4CategoryTabs` over `GlassSegmentedTabRow` and `GlassTabRow` to preserve equal-width fitting before overflow, automatic selected-tab scrolling, and single-node tab accessibility. Its `os4ViewTabsShadowPadding` formula matches upstream `GlassShadows.Float / GlassDefaults.SourceDensity`. |
| `miuix-squircle` aligns shader coverage and `Path` geometry with smooth end caps and draws inner borders without an offscreen layer when path intersection succeeds (`b2c4c115`). | Inherited automatically across cards, pills, borders, and clips without API changes. |
| Example `AboutPage` uses `squircleSurface` for the app icon (`fb53914e`), and `ThemeSettingsPage` resolves live Monet colors in the light/dark mode illustrations (`7ee3d0df`). | `AboutAppIcon` fallback in `SettingsAbout.kt` now uses `Modifier.squircleSurface(...)`. `Theme.kt` exposes `LocalKeiHomePalettePreview` and `withDarkStyle`, allowing `AppThemeSettings.kt` to preview live Monet and follow-icon palettes (with dark-style lift) in both light and dark illustrations while keeping the blue gradient for default mode. |
| Added `MiuixIcons.Symbol.InfoFill` (`301cdfcc`). | Available in `miuix-icons-symbol`; KeiHome keeps its consistent outlined `MiuixIcons.Symbol.Info` set across existing info triggers and badges. |

Gradle resolved all nine Android MIUIX modules (`miuix-blur`, `miuix-core`,
`miuix-glass`, `miuix-icons-symbol`, `miuix-material`, `miuix-nav`,
`miuix-preference`, `miuix-squircle`, `miuix-ui`) on `releaseRuntimeClasspath`
to `0.9.5-301cdfcc-SNAPSHOT:20261212.175554-1` with zero failed nodes.
`THIRD_PARTY_NOTICES.md` was updated to the same snapshot coordinate and full
commit SHA. Debug/release Kotlin compilation, `compileDebugAndroidTestKotlin`,
the JVM suite (`233` suites, `2,631` tests, `0` failures, `0` errors, `8`
skipped), and `lintRelease` (`0` errors) all passed locally. Phone and Pad
visual acceptance and Baseline Profile regeneration were not run on hardware
in this pass.
