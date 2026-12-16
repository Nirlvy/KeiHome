# DexKit & Host Reflection Optimization Handoff for KeiHome

- **Status**: Completed & Archived (2026-12-16)
- **Date**: 2026-12-16
- **Landing Commits**:
  - `a902df68` (`fix(xposed): use pure-Java HostDescriptorReflector and Sidebar codeCacheDir`) — P0-2, P0-3
  - `d3ddd216` (`perf(xposed): share SystemUiDexKitSession and cache lightweight app-icon profiles`) — P0-1
  - `d30c7587` (`perf(xposed): use getClassData and usingEqStrings in DexKit scanners`) — P1-1
  - `254c15fa` (`docs(skills): sync dexkit-android-xposed with DexKit 2.3.1 engine guide`) — P2
- **Source**: Distilled from KeiMi's DexKit `2.3.1` C++ (`Core/` `f86a036`) & DexSQL `0.1.1` audit + KeiMi Phase A/B production implementation, cross-checked against KeiHome's current `app/src/main/kotlin/os/kei/hyper/home/xposed/` files.
- **Updated Global Skill**: `/Users/voyager/.gemini/config/skills/dexkit-android-xposed/` (`SKILL.md`, `references/pitfalls-and-patterns.md`, and new `references/engine-internals-and-optimization.md`), synced to `.agents/skills/dexkit-android-xposed/`.
- **Scope**: Historical handoff record archived under `docs/research/` after all P0/P1/P2 items were implemented and verified.

---

## 1. Executive Summary of What Already Works Well in KeiHome

Before changing anything, preserve KeiHome's existing strengths:
- **Zero-MMKV in-host isolation**: KeiHome keeps `SystemUiMaterialDexKit` in-host with ZIP central-directory `AndroidManifest.xml + classes*.dex` CRC fingerprinting, atomic file caches, and `codeCacheDir` read-only temp `libdexkit.so` copy fallback for API 102 hot reload. Do **not** pull MMKV into hooked hosts.
- **Strict role-proof structural graphs & hintless fallbacks** (`SystemUiMaterialProfile`, `SystemUiControlCenterRefreshProfile`, commit `2f624c7a`): keep candidate budgets (`<= 64`), strict uniqueness, nullable secondary hooks (`slot != null && id !in oldHookIds`), and caller `deoptimize()`.
- **Hot-path `XposedReflectionCache`** (`docs/hook-hot-path-performance.md`): keep zero-allocation per-generation reflection caching outside `mGlobalLock`.

---

## 2. Prioritized Optimization & Hardening Targets in KeiHome

### P0-1: Consolidate 7 Independent `MiuiSystemUI.apk` `DexKitBridge` Opens on Cold Miss

**Observed first-hand** (`app/src/main/kotlin/os/kei/hyper/home/xposed/`):
On a cold boot or SystemUI OTA (when per-profile caches miss), `com.android.systemui` currently calls `SystemUiMaterialDexKit.open(apkPath, ...)` **7 separate times** on the exact same `MiuiSystemUI.apk` (`~32.5 MB`):
1. `SystemUiAppIconRuntime.kt:451`
2. `SystemUiControlCenterRefreshProfile.kt:50`
3. `SystemUiFoldedIconProfile.kt:56`
4. `SystemUiIslandAppIconProfile.kt:101`
5. `SystemUiMaterialProfile.kt:60` (and diagnostic `inspect()` at `:99`)
6. `SystemUiNotificationAppIconProfile.kt:118`
7. `SystemUiStatusBarIconProfile.kt:296`

**Why this matters in DexKit 2.3.1 C++ (`Core/`)**:
- Each `DexKitBridge.create(apkPath)` re-parses every DEX header/index and discards all warmed C++ cross-reference tables (`kMethodUsingString`, `kMethodInvoking`, `kCallerMethod`, `kRwFieldMethod`) on `.use { ... }` close.
- Several of these profiles call `.invokes` or `.callers`, which warms **both** `kMethodInvoking` and full reverse `kCallerMethod` across the entire APK (`analyze.cpp:407-417`). Doing that 7 separate times multiplies cold-miss CPU time and SystemUI startup contention.

**Recommended Action**:
- Keep each profile's existing fast cache-hit path completely bridge-free (`bridges=0, jniLoads=0`).
- Introduce a lightweight, scoped **`SystemUiDexKitSession`** (or shared lazy `DexKitBridge` holder owned by SystemUI's cold-miss initialization batch) so that any subset of those 7 SystemUI profiles that misses cache in the same boot/OTA shares **one** `DexKitBridge` (with `dex.setThreadNum(1)`), each profile isolated in its own `runCatching`, and closes the bridge deterministically in `finally` as soon as the batch finishes.
- Preserve independent standalone `resolve(...)` overloads for `SystemUiProfilesCacheDeviceTest` and individual fallback/diagnostic callers.

---

### P0-2: Fix `HyperOsSidebarProfile.kt:92` Passing `context.cacheDir` Instead of `context.codeCacheDir`

**Observed first-hand**:
- `HyperOsSidebarProfile.kt:92`:
  ```kotlin
  return SystemUiMaterialDexKit.open(context.applicationInfo.sourceDir, context.cacheDir).use { dex ->
  ```
- Every other call site (`HyperOsShareIcons.kt:103`, `SystemUiAppIconRuntime.kt:451`, `SystemUiFoldedIconProfile.kt:56`, `SystemUiIslandAppIconProfile.kt:101`, `SystemUiNotificationAppIconProfile.kt:118`) passes `context.codeCacheDir`.
- **Action**: Switch `HyperOsSidebarProfile.kt:92` to `context.codeCacheDir` so API 102 hot-reload temp `libdexkit.so` copies stay inside Android's designated executable code-cache directory under SELinux / Android 14+ DCL rules.

---

### P0-3: Replace `getMethodInstance(loader)` / `getFieldInstance(loader)` With a Shared Pure-Java `HostDescriptorReflector`

**Observed first-hand** — 9 production files still call DexKit's `InstanceUtil` helpers (`getMethodInstance` / `getFieldInstance`):
1. `BilibiliComposeFooter.kt:377`
2. `BilibiliHomeFooterRuntime.kt:828`
3. `HyperOsSidebarProfile.kt:233,234,266,378,389`
4. `RecentTaskIconProfile.kt:239,240,241,245,255`
5. `SystemUiAppIconRuntime.kt:500,502`
6. `SystemUiFoldedIconProfile.kt:62,63`
7. `SystemUiIslandAppIconProfile.kt:127,129,130,132`
8. `SystemUiNotificationAppIconProfile.kt:150,157,166,183`
9. `SystemUiStatusBarIconProfile.kt:373,374,375,377,378,379,393,527,560`

**Why this matters**:
- DexKit's `InstanceUtil.getMethodInstance` / `getFieldInstance` calls `Class.forName(name, true, loader)` (running `<clinit>` on worker threads), retains `ClassLoader` references inside `AdaptiveLoaderCache` (a hot-reload ClassLoader leak vector), and falls back to `NativeReflect` JNI if standard reflection hits hidden/private boundaries.
- `SystemUiMaterialProfile.kt:103-118` already avoids this with `Class.forName(node.owner, false, loader)` + `getDeclaredMethod(...)`.

**Recommended Action**:
- Extract one shared pure-Java helper (e.g., `HostDescriptorReflector.kt`, matching the pattern in `dexkit-android-xposed/references/pitfalls-and-patterns.md` §4.1):
  - Parse descriptors via `DexMethod` / `DexField` (or directly from `MethodData.descriptor` / `FieldData.descriptor`).
  - Load owner & parameter & return types with `Class.forName(name, false, loader)` (never triggering `<clinit>`).
  - Match `declaredMethods` by exact `name + returnType + parameterTypes` (disambiguating bridge methods) and walk `superclass` when needed; set `isAccessible = true`.
- Migrate all 9 production files above and add a unit test asserting zero `<clinit>` execution during reflection (using a test fixture whose `<clinit>` sets an external boolean probe).

---

### P1-1: C++ Query Engine Hot-Path Wins in KeiHome Scanners

Verified directly against DexKit `2.3.1` C++ (`Core/`):

1. **Replace `dex.findMethod { matcher { declaredClass = owner } }` with `dex.getClassData(owner)?.methods` where metadata-only**:
   - `SystemUiMaterialProfile.kt:450` and `SystemUiControlCenterRefreshProfile.kt:759` call `dex.findMethod { matcher { declaredClass = owner } }` to fetch all methods of a known owner class.
   - `dex.getClassData(owner)?.methods` runs under `EnterQueryExecution(0)` with zero query-matcher FlatBuffers serialization overhead (check whether inherited/constructor filtering matches expectations; `classData.methods` returns all declared methods & constructors in that class).
2. **Audit `usingStrings(...)` → `usingEqStrings(...)` (with `findFirst = false`) on verified exact DEX literals**:
   - In DexKit `2.3.1`, `usingStrings(...)` defaults to `StringMatchType.Contains`, which disables `PlanRootStringCandidates` $O(\log |S|)$ binary search and heap-allocates `std::vector<int>` via `kmp::FindIndex` on every check (`string_match.h:90-93`).
   - Check these candidates against the pulled target APKs via DexSQL first — switch to `usingEqStrings(...)` **only** if the DEX string pool holds the exact literal (no prefix/suffix):
     - `BilibiliComposeFooter.kt:345` (`usingStrings("HomeBottomTabContainer")` — especially impactful on Bilibili's 250+ MB DEFLATED APK!)
     - `HyperOsSidebarProfile.kt:95` (`usingStrings("pkg_icon://", "pkg_icon_xspace://")` — check whether these are exact constants or prefixes; if prefixes, `StringMatchType.StartsWith` with `ignoreCase = false` STILL hits `Route::Range` binary search!)
   - Note: `BilibiliComposeFooter.kt:336` (`usingEqStrings("切换底部导航页")`) and `BilibiliHomeFooterRuntime.kt:824` (`usingEqStrings("bottom_tab_id", "bottom_tab_name")`) are already well-tuned (note that non-ASCII UTF-8 strings like `"切换底部导航页"` do not hit the ASCII-only `Route::Range` fast path, which is fine as long as the warm cache skips DexKit completely).
3. **Bilibili 250+ MB `COMP_DEFLATE` APK Startup Awareness (`KeiHomeModule.kt:328-329`)**:
   - On `COMP_DEFLATE` APKs, `DexKitBridge.create(apk)` spawns `hardware_concurrency()` unzip threads and allocates anonymous `mmap` equal to all uncompressed DEX bytes **before** `dex.setThreadNum(2)` executes.
   - Keep Bilibili's single shared `open(apk)` for both `home` and `compose` (`KeiHomeModule.kt:328`) and keep its fast ZIP CRC warm-cache hit completely JNI-free; avoid ever splitting Bilibili into two bridges.
4. **Keep `HyperOsShareIcons.kt:103-141` structural proof cached & single-bridge**:
   - Already nicely guarded by `keihome-share-profile-v1.txt` fingerprint cache and runs `getMethodData(...)` + `.invokes`/`.usingFields` in a single `open`. Verify `SystemUiStatusBarIconProfile.sourceFingerprint(sourceDir)` stays fast (ZIP central-directory metadata only, no full-DEX decompression).

---

### P2: Sync KeiHome's Local Skill Copy & Verification Gates

1. **Sync `.agents/skills/dexkit-android-xposed/`** inside KeiHome with `/Users/voyager/.gemini/config/skills/dexkit-android-xposed/` (which now already includes KeiHome commit `2f624c7a`'s hintless structural fallback, nullable secondary hook `needsResolution`, and `target.getCallers()` deoptimization notes, plus the new `references/engine-internals-and-optimization.md`).
2. **Verification gates after implementing P0/P1 in KeiHome**:
   - Unit tests: new `HostDescriptorReflectorTest` (proving `initialize = false` skips `<clinit>`, handles primitives/arrays/superclasses/bridge methods).
   - Instrumented / device cache gate: `SystemUiProfilesCacheDeviceTest` + confirm warm-hit SystemUI boot reports `bridges=0, jniLoads=0` and cold-miss SystemUI boot opens **1** `DexKitBridge` instead of **7**.
   - 2-round API 102 hot reload on physical device: verify zero `UnsatisfiedLinkError`, zero `LspModuleClassLoader` retention growth, and continuous PIDs across SystemUI / Launcher / Sidebar / Bilibili.
