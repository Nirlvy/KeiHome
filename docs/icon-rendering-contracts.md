# Shared icon rendering contracts

## Resolve ownership before rendering

`IconPackEntryIndex` is shared by ordinary preview, export, native recommended
completion and the custom picker. It resolves exact components, package entries,
qualified native activity names, legacy activity names, then package stems.
It does not guess from application labels or package substrings.

Perfect Icons static customization stores each launcher identifier as a pair
of square PNGs. `0.png` is the background and `1.png` is the foreground.
Generation keeps the PNG bytes and replaces the upstream static entry for
the same identifier. Original dynamic resources retain their precedence
when included. Saved pairs can generate a pack on their own when the selected
upstream style is unavailable. Resource and generated cache cleanup preserve
the saved pairs.

`IconPackRenderer.Session.completionDonor` selects permitted phone/Telegram donors.
Both colored artwork and ColorOS monochrome lookup use that selection.
Borrowing colored artwork must not leave monochrome lookup pointed at a
different application's mask. Mapping opt-outs and authored native resources
retain their existing protection.

An installed Telegram fork can reuse an upstream launcher class, including an
alternate icon alias. The fork's package owns the qualified component and its
package-wide mapping. Bare upstream class resources remain available to the
official channels. Lookups for installed-only Perfect generation, previews,
and runtime snapshots follow the same component names.

HyperOS 4 launcher 0308 can select a bare-class MAML program even when a
qualified static resource exists. The shared handoff adds both the qualified
static entry and, for a single active launcher component, a package-owned
MAML program. It uses the icon pack's component or package artwork when
available and falls back to the installed APK's artwork in both modes.
Native and converted packs use the resource formats supported by their
respective import paths. Reapplying an existing pack in KeiHome republishes
its icon module with these entries.

The Xiaomi 17 Pro check on `OS4.0.8.0.XBLCNXM`, launcher `801030308`, used
Nnngram `v13.2.2-01f3cd9` and KeiHome `115000745`. Manual application covered
Perfect HyperOS4 and iOS with original dynamics, static and dark adaptation,
installed-only generation, and fixed dark artwork. It also covered ColorOS
Classic light and dark, generated Apple iOS, Arcticons Day & Night, and an
imported MTZ. The MTZ's own Nnngram artwork appeared on the launcher. The
other tested packs showed the APK's blue N. Automatic application through
the normal Perfect and ColorOS screens changed the active native archive.
The original archive, night mode and custom icon preferences were verified
after restoration. Screenshots and import receipts are in
`.artifacts/research/perfect-nnngram-20261124/shared-745/`.

## Convert raw layers once

Raw native numbered textures and raw supplied ColorOS monochrome images are
child layers. `NativeLayerViewport` obtains the child bounds from Android's
`AdaptiveIconDrawable`. Completed PNGs and generated `mask.png` files already
occupy the final canvas and must not receive that expansion again.

For `layer_animating_icons`, prefer a complete, readable stack of per-slot quiet
textures. It uses the same adaptive child viewport as numbered static layers, in
`config.xml` order. HyperOS Classic supplies these layers on the raw 108dp
canvas. When a complete stack is unavailable, try the group-level
`quiet/quietImage.png`, then a single-slot quiet image, both in final output
bounds. Archive previews, cross-surface snapshots, and generic Monet use this
selection order alongside their existing Weather and appearance handling.

APK monochrome paths can contain intentional whitespace. A small authored glyph
is not evidence of another scale operation. Compare against the actual APK
adaptive child on the same device before changing its dimensions.

Saved custom previews now use `SurfaceIconSnapshotRenderer`, the same closed
template/static-layer renderer used by runtime surfaces. Selecting the first
PNG from a resource closure could show a background texture alone. Unknown
foreign MAML is still not executed.

`NativePaletteIcon.recognizes` owns exact canonical template recognition for
both runtime snapshots and saved-mask migration. It accepts the historical
generated variants without treating arbitrary authored XML as a known template.

`NativeDayNightIcon.artworkEntries` writes both native flat fallbacks and only
adds a selector if the encoded images differ or a native compatibility
override requires it. The handoff uses the same decision when both flat
fallbacks are already in its output. Palette generation always keeps its
live binding and uses the complete closure from `NativeDayNightIcon.entries`.
Explicit native night files retain their normal precedence when indexing a
source pack. Neither rule strips descriptors from authored resource closures.

`LayerProgramIdleRate` is the only publication rewrite of authored layer
programs. It keeps every authored element and attribute except the root
`frameRate`. It moves a continuous root rate into `FrameRateCommand`s on the
lifecycle triggers, so the back-home animation keeps its frames and an idle
desktop does not. It applies only to the closed, trigger-driven programs it
recognizes; any other program is published unchanged. See the
[Perfect HyperOS4 lag report](perfect-hyperos4-mtz-lag-20261202.md#frame-rate-normalization).

## Refresh derived state without replacing user choices

A regenerated main pack does not replace durable custom snapshots. Snapshot
`captureRevision` distinguishes old captures from current output.
`CustomIconGeometry` refreshes only an exact installed built-in ColorOS source,
the same saved source entry, and a recognized generated palette template.
Only `mask.png` changes; all colored artwork, other files, mapping metadata and
appearance choices remain intact. Missing sources and unrecognized templates
retain their saved resources.

Publication compares the complete expected selection under the store lock.
Cancellation and concurrent selection changes cannot overwrite a newer choice.
Preview-list loading and final handoff invoke the same migration. New captures
and successfully migrated captures do not repeat it. Migration verifies one
eligible snapshot at a time, using the same integrity reader as publication;
opening the list does not load every saved resource closure merely to inspect
an unavailable or unrelated legacy source.

Generation schema 14 marks the corrected monochrome source selection. Existing
ColorOS-derived output requests regeneration through the normal update notice.
Generation schema 26 marks shared intrinsic-viewport composition via
`DrawableViewport` (fixing fixed-size `<layer-list>` / `InsetDrawable` icons
such as MiShare across `ColorOsFallbackRenderer`, `OriginalAppIcons`,
`IconPackRenderer`, and `IconResourceProbeService`) and stops `prefersAppIcon`
from preempting `SystemIconFallbackRenderer` on uncovered targets.
Generation schema 27 adds both the independent `dark-dim` policy (`off`,
`unadapted`, or `all`) decoupled from `IconPackAppearance` (`SYSTEM`, `LIGHT`,
`DARK`; legacy `DIM_AT_NIGHT` auto-migrates to `LIGHT` + `darkIconDimming=true`
+ `ALL`) and `ColorOsFlatArtworkGeometry` pre-shaped plate detection in
`ColorOsFallbackRenderer`: legacy padded rounded-square icons and MIUI/HyperOS
pre-shaped squircles with outer transparent rims (e.g. `com.dp.logcatapp`,
`com.miui.securityadd`, `com.xiaomi.macro`, `com.lbe.security.miui`) are cropped
to their tight opaque plate and drawn edge-to-edge instead of being double-framed
and shrunk inside ColorOS's `#FBFBFB` 38/60 plate, while genuinely irregular
transparent silhouettes, circles, and hexagons keep the `#FBFBFB` plate.
`PublishedDarkIconDimming` runs inside `IconPackHandoffs.prepare` after
`PublishedIconCompositeMask` and before `PublishedGenericMonet` for both
converted and native packs (ColorOS, Apple, Installed APK, Classic ZIP, Native
MTZ/icons ZIP, and Perfect Icons). Under `UNADAPTED_ONLY`, icons that already
provide dedicated dark artwork keep their dark artwork untouched while
light-only icons and uncovered installed launcher apps without dedicated night
artwork get dimmed dark variants (`LightingColorFilter(0x00D6D6D6, 0)`). Under
`ALL`, all eligible covered and uncovered icons receive dimmed dark variants.
Preserved packages (`preservedIconPackages`), live dynamic clocks/calendars/
weather, and authored `animating_icons/`/`nightmode/fancy_icons/` keep their
existing protection; `NativeAppearanceVariants` ("静态明暗切换") activates
whenever `SYSTEM` appearance or `darkIconDimming` is enabled; and dimmed
uncovered originals are shielded from being treated as foreign pack entries by
`PublishedGenericMonet` so official `<monochrome>` masks stay intact.

Generation schema 31 marks the corrected adaptive viewport for layered quiet
snapshots and the switch to finished 72dp Classic system fallback artwork.
The update notice requests regeneration for older Classic fallback or native
generic Monet output. Schema 31 uses the same manifest rows as schema 30.

Generation schema 32 marks `ColorOsNativeDarkPolicy` across the three light-only
ColorOS styles (`material`, `pebble`, `daylight`) for non-`LIGHT` appearances:
- `IconPackEntry.hasDedicatedNightArtwork()` unifies dark detection across
  `TelegramChannelIcons` and `IconPackRenderer`.
- `ColorSpace` (including Display P3) is preserved across `IconMaskPolicy.clip()`,
  `IconPackPreviewRepository` (`applyColorOsStyleMask` / `dimBitmap`), and
  `PublishedDarkIconDimming.dimPngBytes()`.
- `PublishedDarkIconDimming.apply()` checks `nativelyDimmedNames` unconditionally
  across both `UNADAPTED_ONLY` and `ALL`, verifies `NativePaletteIcon.isKnownManifest()`
  before flattening `PALETTE_SELECTOR`, and removes replaced selector/pair files
  (including orphan `night.png` / `{0,1}.png`) via `onReplaced` -> `excludeReplaced`.
- `PublishedExtraIcons`, `PublishedGenericMonet`, and `IconPackHandoff` thread
  ColorOS style masks, `customDarkAdaptedNames`, and `dimmedAnimatingNames`
  uniformly.
- `ActiveIconTheme.countArchiveNightResources` excludes byte-identical
  `nightmode/` pairs while counting differing `fancy_icons/`, dynamic
  `#__darkmode`, and dark `layer_animating_icons/` entries; `ThemeAppearanceVariants`
  and `MonetColorSynchronizer` preserve `primarySha256`, `appliedAtMillis`, and
  `nightResourceCount` across Light/Dark `dark.icons` swaps (falling back to
  private `lightCopy` in `DARK` mode when primary FUSE metadata is unavailable).
- Verified end-to-end on Xiaomi 17 Pro (`pandora`, `OS4.0.8.0.XBLCNXM`, signed
  Release `121001200` via API 102 hot reload): ColorOS `Pebble` and `Material`
  achieved crisp edges (0 white-rim/square-corner defects), `29–35ms` Light/Dark
  fast-swaps without launcher restart, exact `0.839` (`214/255`) single-pass
  archive dim ratios, and identical `581 / 515` counts across Dark and Light modes.

Generation schema 33 (`UNIFIED_MASK_POLICY_SCHEMA = 33`) unifies the 4-mode
`IconMaskMode` (`AUTO`, `HYPER_OS4`, `CUSTOM`, `OFF`) and `FORCE_HYPER_OS4_IDENTITY`
across preview, export, and runtime snapshot consumers:
- `IconPackHandoff.prepare()` resolves `hasLegacyShapeStyle` and completes
  `transform_config.xml` before Stage 1 so Custom Icons, `PublishedExtraIcons`,
  Foreign Shield, `PublishedIconCompositeMask`, `PublishedDarkIconDimming`, and
  `PublishedGenericMonet` all share the final `shieldMask`.
- `IconMaskPolicy.clipIfExceeds` replaces `canvas.clipPath(...)` in preview,
  export, dynamic Clock/Calendar assets, and `PublishedExtraIcons.composeLayeredDay`
  with single-pass destination alpha clipping (`ColorSpace` preserved).
- `NativeIconShapeConfig.usesLegacyStyle` guards `PublishedGenericMonet`,
  `SurfaceIconSnapshotRenderer`, `CurrentIconPreviewRepository`, and
  `IconPackExporter` so `transform_config.xml` alone determines whether an
  external mask is applied.
- When an external target mask is active, `ColorOsFallbackRenderer` renders
  `material`/`pebble` uncovered fallbacks full-bleed (`useStyleGeometry = false`)
  and `TRANSPARENT_GLYPH` without forced `#FBFBFB` plates; builtin `material`
  `rectangle_fallback` entries export as full-bleed `1.00` `unmasked_paths`.

Generation schema 34 preserves a source layer's tint when a ColorOS fallback is rendered in dark mode.
The renderer checks the drawable's state-change response using an equivalent state set, restores the
original state, and dims eligible leaves individually. A layer with an explicit color filter also keeps
its filter. An affected older export shows the existing reapply notice so its stored night artwork can
be regenerated. Historical generation schemas remain readable.

The installed-app scan fingerprints both `overlayPaths` and `resourceDirs` from the public
`ApplicationInfo.dump` output. The effective sequence starts with `overlayPaths`, followed by legacy
paths that were absent there. Priority changes and fabricated overlay paths therefore participate in
the disk key. Each profile scan shares file metadata reads across packages for that scan only.

### Mixed native MTZ and icons ZIP archives

[PerfectIconsPacker IconArchives.kt](https://github.com/YifePlayte/PerfectIconsPacker/blob/f91ec957284400d5a28780410a800da20bd0df88/app/src/main/java/io/github/perfecticons/domain/build/IconArchives.kt)
writes background and foreground to sibling `0.png` and `1.png` resources.
The 20261210-204122 HyperOS 4 sample (MTZ SHA-256
`e0013c56afe8f3e41aa61b4f872eaae3725ea94c533b4989da17d4b6c8e0b54b`)
also contains flat PNGs, dynamic packages, four fallback style assets and
a complete `IconTransform`. Its nested module hashes to
`6507ecb0abed0a46648b724202a39974d956cd75cbfe046dd420c0ce4e79d310`.

- The b1191 packaging error `Unsupported static layer resource` came from
  applying component-name checks to all static resource directories.
  Preserve paired single resource IDs such as `Wenet` and `sym_def_app_icon`
  without promoting them to application targets. Continue validating both
  images and every dynamic module.
- A style PNG alone cannot disable an explicit layer mask. Require a sibling
  pair and a simple, unique set of Config elements with SupportLayerIcon true
  and a nonempty ConfigIconMask. Leave legacy-only, incomplete and filter
  programs on their existing path. Off preserves authored XML. Auto fills
  missing contracts. Both keep this sample's mask. Composite the layers
  before clipping, preserving the original pair for native consumers.
- Set `KEIHOME_MIXED_LAYER_MTZ` to the original file for
  `MixedNativePackFixtureTest`. Both archive forms yield 2,480 entries,
  2,479 with native day layers. The test covers storage, index, admission and
  shape policy. It does not exercise Android rasterization or publication.
- Archive receipts cache validation. Reparse the index on a warm read and
  derive the native rendering revision from the stored module. Include it in
  both the published source identity and pending component fingerprint.
  Change the revision when generated pixels or layer handling change. Keep
  the original archive ID, imported timestamp and mapping choices stable.
  Only affected mixed packs receive `mixed-layer-mask-1`. To regenerate,
  use the existing KeiHome entry to import into Themes and apply it.
- On pandora OS4.0.10.0 / Home 1029, the b1187 entry showed square
  thumbnails. The b1203 in-place update displayed rounded thumbnails for
  that same entry (116 matched apps). Both Auto and Off imported and applied
  from the saved module. The live generation changed from complete to
  original while the authored path remained effective. Checked launcher
  home icons and restored the original ColorOS Classic dark variant and
  mask preference in the initial run.
- Sidebar follow-up on the same build with Security Center 40001381 and
  Auto applied confirmed rounded corners in both the shortcut rail and
  expanded small-window grid, including after a light/dark cycle. On the
  1220 × 2656 phone, slowly swipe from (1, 1350) to (350, 1340) over 1450 ms
  and open the grid button. Quick swipes can trigger Back. Inspect the grid
  separately from Settings, app management, resolver targets, Recents and
  notification thumbnails. Those sampled surfaces also showed rounded icons.
  A separate limitation remains for Calendar. The sidebar showed the fixed
  Tuesday 24 from the author's quiet image, not a live date.

## Monet coverage and application

Pixel / AOSP and ColorOS Inspiration select a palette. Both use the same
icon-pack generation preferences for static artwork coloring and full-bleed
foreground padding. Compatible APK, classic ZIP, MTZ and native icons ZIP
sources enter the shared handoff. Imported Monet layers and dynamic resources
retain ownership. Padding is independent of coloring and applies to eligible
foregrounds generated or converted by KeiHome.

Generation schema 16 adds coverage for static native layer pairs without flat
aliases. Their original numbered resources remain intact. A qualifying pair
gets a palette tree, while any native flat aliases already present use the same
day/night snapshots. Older native packs with static coloring enabled can use
the existing update action to pick up the added coverage.

Converted APK and classic ZIP handoffs can include native static layers from
saved per-app icons. Admission requires `0.png` and `1.png` together under
each `res/drawable-xxhdpi/<native-name>/` directory and each supplied
`nightmode/` directory. Daytime layers supply the dark appearance when the
icon has no night override. The native bitmap validator checks the actual
image format and bounds, and packaging keeps the original bytes.

The 1.14.0 beta report for `com.nowcoder.app.florida/0.png` reproduced at
converted MTZ admission. The b0725 Phone AVD regression ran the full handoff
with and without a flat icon from the base pack and compared the resulting
layer bytes. A separate admission check used both original Nowcoder layers
from the retained physical-device publication. Results are under
`.artifacts/research/classic-zip-native-static-pair-20261124/`.

Generation schema 19 uses original foreground coverage for a qualifying native
layer pair after geometry normalization. Author-supplied palette masks still
have priority. For a flat two-color icon, the shared stencil can recover the
coverage of anti-aliased edges. Ambiguous flat images continue through the
existing generic fallback. The pack update action offers regeneration when
static coloring was enabled on an older generation.

Perfect static night revision 15 uses the same stencil to replace a proven
light plate and rebuild mixed edge pixels. For a saturated plate and inset
light mark, it can move the plate color to the mark if sufficient contrast
is possible with a limited color adjustment. The day PNG and the verified
native-layer paths retain their existing ownership. See the
[iOS appearance experiments](ios-icon-appearances-research.md) for the inputs
that motivated these cases.

The Monet page can update a current pack whose source KeiHome can resolve, or
open the pack library to select its original source. The normal import and
application receipts govern this shortcut. Artwork changes reach the desktop
when the rebuilt pack is applied. Enabling Monet icons and applying a palette
remain separate actions.

## Manual application in Themes

Icon Pack Settings can show a manual Themes link for an imported pack even
when the converted-icon validation receipt is incomplete. KeiHome opens the
existing local record without an automatic-application token. System Themes
still decides whether to offer or accept manual application. A failed or
pending import does not establish a local record for that attempt. The usual
validation, application receipt, and applied-pack status remain authoritative.

Manual detail launches use a separate full-screen task so Themes can show its
Apply action. When Themes immediately returns a cancellation or the launch
fails, KeiHome prompts users to update or reimport the pack. The detail result
does not identify why Themes closed. A normal Back action within the
1.5-second cancellation window can show the same prompt.

To verify manual application, tap Apply in Themes, check the same desktop page
before and after, and compare the active icon archive with the imported record.
Reapply the original pack in Themes and verify its active archive matches the
pre-test checksum.

On Xiaomi 17 Pro (`OS4.0.8.0.XBLCNXM`, Themes `11.5.6.0`), signed `b0695`
opened the Apple pack from KeiHome directly in full screen. Apply switched
the active archive and the icons on the same desktop page. Reapplying the
original Perfect pack restored its archive byte for byte. A separate test app
with a deliberately missing local record reproduced the immediate Themes
exit and displayed KeiHome's update/reimport message. The original failed
record was unavailable for replay.

## Preservation and fallback boundaries

Preserved packages use original APK artwork in previews, are excluded from
pack completion/export, and cannot acquire a recommended monochrome donor.
Explicit custom selections retain precedence through the existing mutually
exclusive UI actions and final custom-resource publication.
Removing an existing selection can finish while application inventory refreshes;
that background read does not own the saved selection or its original-icon
preference. Resource edits remain serialized by the controller's busy state.

Perfect/native fallback pairs use the same raw child viewport. Flattened
fallback images retain final bounds. Dynamic resources, authored mappings and
custom resource closures must not be replaced merely to equalize optical size.

The device regression suite checks native layer previews, canonical mask
migration, missing sources, cancellation, concurrent edits, mapping opt-outs,
preserved targets and the reporter's actual installed source assets.

## Unified resolver, ColorOS curation, and provenance

- **Single precedence core**: `IconMappingResolver.resolve()` enforces `EXACT_MATCH`
  / `COLOROS_THEME_STORE` -> companion donors (`PHONE_COMPANION`, `WEIBO_LITE`,
  `MT_MANAGER_CANARY`) -> `TELEGRAM_CHANNEL` -> `SYSTEM_APP_NAME` uniformly across
  `IconPackRenderer`, `IconPackExporter`, and `CompletionProbeSession`, preserving
  non-ColorOS day/night same-origin fallback (partial night packs mirror their
  own light artwork rather than stitching ColorOS or system fallback art).
- **Dynamic foreign-class isolation**: `ForeignLauncherClasses.contestedForeignClasses()`
  detects foreign launcher activity classes claimed by multiple packages or
  colliding with known package namespaces, preventing un-namespaced resource collisions
  while leaving uncontested legacy aliases intact.
- **ColorOS built-in curation**: `docs/coloros-hyperos-exclusions.json` removes
  colliding/placeholder `runtime-uxicons` entries (such as `com.google.android.gms`
  and `com.android.phone`) from all ColorOS built-ins, `docs/coloros-runtime-fallback-exclusions.json`
  additionally protects core HyperOS packages inside `coloros-runtime-fallback.zip`,
  `select_runtime` replaces non-preset packages atomically per package, and
  `docs/coloros-hyperos-aliases.json` pairs explicit activity splits (`com.android.contacts`)
  with single-role HyperOS package aliases.
- **Provenance records**: `MappingProvenance` records `dynamic-port` and
  `custom-applied` entries alongside `rule`, `extra-applied`, and `shield-*`
  records so UI diagnostics distinguish ported dynamic icons from static ColorOS
  assets and unapplied custom drafts.

### Perfect Hyper browser animation aliases

The original dynamic Hyper ZIP on pandora (SHA-256
`932f2d64ab6c38cb61ccdb16d5eb7190ee880221531154421b8bcfcc4718ab8a`)
contains a local browser Lottie file. The b1191 error named the exported
SplashActivity alias, not the original package. When a native alias moves
the owner's JSON, rewrite the matching fancy manifest with the same
resource rekeying used for custom icons. Charge the rewritten bytes to the
copy budget. Preserve original paths and JSON payloads, including night
variants, and keep local Lottie validation active. The unmodified saved ZIP
passed import and application on pandora with original dynamic icons enabled.

### Blank native icons after a background appearance change

On pandora OS4.0.10.0 with Home 801031029 and the Perfect Hyper dynamic pack,
a background Home startup followed by light → dark before returning to Home
produced 17 `Failed to load quiet layer image` messages at once. Workspace
labels and tap targets survived but the icon and dock surfaces were blank.
The same archive rendered correctly after a fresh foreground start. All 164
quiet PNG offsets matched between light and dark. Home's QuietLayerImageProvider
uses ThemeIconLoader and ThemePackage, separate from MAML's archive reader.
The exact internal reason for an empty read during the transition is unproven.

For a foreign launcher alias, `ForeignTelegramAliases` receives a complete
icon from the renderer. Keep the exact static fallback and the package-level
`fancy_icons` selector in final icon coordinates. Creating a one-layer
`layer_animating_icons` copy sends the same bitmap through adaptive overscan
again. On Home 1029 this cropped MT Canary, Nnngram and Telegram Beta.
Keep authored layer programs intact. `telegram-native-closure-2` invalidates
older native builds on regeneration. Check the three icons alongside their
regular counterparts after applying the pack, switching appearance and unlocking.

For native publication, PublishedQuietLayers uses a local zero-rate Image
as the explicit quiet base. It only replaces absent or simple inactive
plate programs. Preserve quiet PNGs, animated foregrounds, time programs
and more complex authored modes. Never activate dormant code to obtain a
fallback. Use an identical sibling image when possible. The native source
revision `quiet-plate-2` requests regeneration of affected archives. Generated
PNG plates opt out of minute updates with `useVariableUpdater="none"`. Keep
the authored foreground, day/night selectors and their update subscriptions intact.
Regenerate in Themes from the stored pack. No redownload is needed.

The b1226 test kept Home PID 23557 through a background light/dark cycle,
page traversal and Settings launch/return. No quiet load failures appeared.
Check both retained and newly mounted pages, including the camera in the
dock. Unchanged input, final archive identity and captures are under
`.artifacts/blank1213/`. Set KEIHOME_TEST_QUIET_HYPER to the original
active.zip for the complete archive regression. The smaller HyperOS4 test
fixture uses the two dynamic and two static owners expected by the fixture
test. Measure additional native surface cost separately from ZIP size.

#### Release regression for downloaded Perfect styles

On pandora (OS4.0.10.0, Home 1029, b1226, catalog adf060282775), the
following six combinations passed the background appearance change.
All kept original dynamic icons enabled, installed apps only, automatic
masking and system appearance. The second column is the generator's
light/dark adaptation setting. It is independent of the system night mode.

| Style | Adaptation | Light archive SHA-256 prefix | Dark archive SHA-256 prefix |
| --- | --- | --- | --- |
| Hyper | Off | b107d1e5 | d7fb0d09 |
| HyperOS4 | Off | fb614878 | 5acbc3d0 |
| iOS | Off | 04c29f0e | dd48215c |
| Hyper | On | afbb0860 | a1f8b138 |
| HyperOS4 | On | 4f8028d6 | 921c1824 |
| iOS | On | 6a4920c6 | 0a66e8e2 |

For each available style, generate locally and apply through Themes. Check
the live build source against the local ZIP and wait for the post-apply
Home rebuild to finish. Start Home in the background and record its PID.
Switch dark → light → dark. Require distinct active files for light and
dark, a return to the original dark hash and the same Home PID throughout
the cycle. Repeat if Home restarted. A cold start can hide a failed read.
Check launcher logs for quiet layer failures and inspect mounted and newly
visible icons, the dock and the Settings return animation. Recheck the
resting layout after returning. Keep local hashes and screenshots with the
run. The prefixes above identify this run only. Do not hardcode them as
future expectations. Restore the previous settings and applied archive.
