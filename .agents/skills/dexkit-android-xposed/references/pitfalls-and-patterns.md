# DexKit Production Pitfalls, Patterns & Provenance

Detailed implementation patterns distilled from production `libxposed` API 102 modules running
DexKit `2.3.x` on Android 15–17 / HyperOS 4, plus cleanly separated external community references.

---

## 1. Dependency, FlatBuffers ABI & R8 Boundaries

### 1.1 FlatBuffers `FLATBUFFERS_23_5_26` Binary Lock
- DexKit `2.3.0` / `2.3.1` generated FlatBuffers schema classes emit an explicit static guard:
  `invokestatic com/google/flatbuffers/Constants.FLATBUFFERS_23_5_26:()V`.
- Upgrading transitive `com.google.flatbuffers:flatbuffers-java` (for example to `25.2.10`) removes
  `FLATBUFFERS_23_5_26()` and throws `NoSuchMethodError` at runtime when constructing any query.
- Keep FlatBuffers at DexKit's published transitive version (`23.5.26`). Treat it as a documented
  ABI exception in dependency audits rather than forcing it up via Gradle `constraints` or
  `resolutionStrategy`. (AndroidX `emoji2` uses a relocated FlatBuffers copy and upgrades
  independently.)

### 1.2 Upgrade Floor (`2.3.0` → `2.3.1`)
- **Fixed shared thread-pool `SIGABRT` (`2.3.0+`)**: DexKit `2.3.0` fixed a native teardown race
  where tasks held a `shared_ptr` to the shared query scheduler and could drop the last reference
  on a worker thread; teardown now drains in-flight tasks and joins worker threads cleanly.
- **Typed cache keys (`2.3.0+`)**: `DexKitCacheBridge` keys isolate result type and
  class/method/field kind, preventing cross-kind collisions; `CacheBridgeKeys` URL-encodes `:` as
  `%3A`, so package-prefix scans use `dkcb:<packageName>%3A`.
- **New matcher helpers (`2.3.0+`)**: `accessFlags` (raw DEX access bits, distinct from Java
  `modifiers`) and `usingNumbers` data interfaces are available when needed; always bump your
  `matcherSchema` whenever matcher semantics, required keys, or output shape change.

### 1.3 Packaging & R8 Rules
- **Do not add `libdexkit.so` to `META-INF/xposed/native_init.list`**: it exports no `native_init`.
- **Do not use wildcard resource exclusion (`packaging.resources.excludes += "**"`)**: keep
  `merges += "META-INF/xposed/*"` and narrow exclusions so Kotlin/DexKit metadata stays intact.
- **Keep `useLegacyPackaging = false` on `minSdk >= 26`**: allows aligned direct `.so` mapping
  from the APK without extraction overhead.
- **R8**: DexKit bundles its own native-member consumer ProGuard rules. Host reflection targets
  classes inside the **host APK**, so you do not need broad `-keep` rules on your own resolver
  wrapper packages.

---

## 2. Process Isolation vs. In-Host Hot-Reload Loading

### 2.1 Pattern A: Dedicated `:resolver` ContentProvider Process (Recommended for MMKV + Multi-Scope)

When a module uses `DexKitCacheBridge` backed by `MMKV` across multiple hooked system/app scopes:

1. **Why host-side MMKV + CacheBridge leaks ClassLoaders**:
   - `MMKV`'s JNI bridge stores a permanent global reference to `com.tencent.mmkv.MMKV` loaded by the
     current module `ClassLoader` and exposes no `JNI_OnUnload` hook for generation retirement.
   - `DexKitCacheBridge.RecyclableBridge.close()` only moves the wrapper to a weak reference pool;
     only `destroy()` removes strong/weak pool entries permanently.
   - Combined inside API 102 hooked hosts, old `LspModuleClassLoader` generations accumulate until
     LSPosed rejects hot reload at its generation cap.
2. **Isolation contract**:
   - Declare an unhooked helper process (e.g., `android:process=":resolver"`, **not** in
     `scope.list`) hosting a `ContentProvider` with strict caller UID/package validation.
   - Keep `MmkvDexKitCache`, `DexKitCacheBridge`, `libdexkit.so`, and stats listeners strictly
     inside `:resolver`.
   - Return only classloader-neutral strings (`DexMethod`/`DexField` descriptors, class names,
     cache state, schema version) inside the returned `Bundle`.
   - Never stuff large DexKit caches into `libxposed` `RemotePreferences` (read-only in hooked
     processes and backed by Binder `Bundle` serialization).

### 2.2 Pattern B: In-Host `DexKitBridge` with Private-Copy Reload Fallback

When a lightweight scanner runs `DexKitBridge` directly inside a hooked process (no `MMKV`, plain
atomic JSON/text cache in host `codeCacheDir`):

- During API 102 hot reload, the old generation's `ClassLoader` already mapped
  `base.apk!/lib/<abi>/libdexkit.so`. When the new generation calls `System.loadLibrary("dexkit")`,
  ART throws `UnsatisfiedLinkError` (`already loaded in another ClassLoader` / `no implementation
  found`).
- **Verified loader contract**:
  1. Synchronize native loading under a single per-ClassLoader owner and assert
     `Owner::class.java.classLoader === DexKitBridge::class.java.classLoader`.
  2. On `UnsatisfiedLinkError` matching loader conflict (`("already loaded" || "already opened") &&
     ("classloader" || "class loader")`) or post-load JNI binding failure (`"no implementation
     found"` / `"native method not found"`), locate `libdexkit.so` strictly via
     `(moduleLoader as? BaseDexClassLoader)?.findLibrary("dexkit")` (supporting both `apk!/entry`
     via `ZipFile` and plain extracted files — never guess paths or read the host/plugin APK).
  3. Copy to `File.createTempFile("libdexkit-", ".so", File(hostCodeCacheDir, "<subdir>"))`, call
     **`check(copy.setReadOnly())`** (required by Android 14+ dynamic code loading / SELinux),
     call `System.load(copy.absolutePath)`, and **delete `copy` in `finally`** (`dlopen` retains
     the live mapping without accumulating temp `.so` files across reloads).
  4. Immediately verify `bridge.isValid` after `DexKitBridge.create(apkPath)`; if `!bridge.isValid`,
     call `bridge.close()` and fail fast.

---

## 3. Two-Pass Zero-JNI Cache & Atomic Identity Verification

### 3.1 Two-Pass `DexKitCacheBridge` Transaction (`CACHE_ONLY` → `QUERY`)

```kotlin
// Conceptual contract (inside :resolver)
val appTag = "$packageName:$versionCode:$matcherSchema"
targetLocks.computeIfAbsent(packageName) { ReentrantLock() }.withLock {
    ensureTargetFingerprintCurrent(context, packageName, versionCode)

    // Pass 1: query-free cache read, ZERO System.loadLibrary("dexkit")
    val cached = runCatching {
        DexKitCacheBridge.create(appTag, apkPath).let { bridge ->
            try { bridge.readCacheOnly() } finally { bridge.destroy() }
        }
    }
    if (cached.isSuccess) return@withLock cached.getOrThrow()

    // Clear ONLY this schema namespace after cache miss/corruption (never after query failure)
    DexKitCacheBridge.clearCache(appTag)
    ensureDexKitNativeLoadedOnce()

    // Pass 2: single shared bridge for all keys in this schema, destroyed in finally
    DexKitCacheBridge.create(appTag, apkPath).let { bridge ->
        try { bridge.runAllQueries() } finally { bridge.destroy() }
    }
}
```

Key invariants:
- **Per-package lock (`targetLocks`)**: DexKit `2.3.0`'s single-query single-flight does **not**
  replace a package-level transaction locking fingerprint verification + schema clear + multi-key
  projection.
- **Explicit `destroy()`**: always prefer `try { ... } finally { bridge.destroy() }` over `use {}`
  on `RecyclableBridge`.
- **Cache-only telemetry**: track `resultCacheHits`, `queryExecutions`, `nativeBridgeCreations`,
  and `nativeLibraryLoads` via a thread-local session attached to one process-wide
  `CacheBridgeListener`; a warm cache hit must report `queries=0, bridges=0, jniLoads=0`.
- **Rethrow fatal VM errors**: never swallow `VirtualMachineError`, `ThreadDeath`,
  `InterruptedException`, or `CancellationException` when catching cache misses.

### 3.2 Defending Against Silent OEM APK Updates & Schema Drift
- **Never key solely on `versionCode`**: OEMs can replace system/plugin APK bytes while preserving
  `versionCode` (and sometimes `Build.FINGERPRINT`).
- **Two-tier identity check**:
  - *In-host lightweight cache*: fast-path check `canonicalPath + apkLength + apkLastModified`; on
    mismatch compute a ZIP central-directory stamp of `AndroidManifest.xml` + every
    `classes*.dex` (`name:size:crc`, fast with zero full-DEX decompression).
  - *`:resolver` multi-split fingerprint store*: fast-path check `PackageInfo` metadata + split APK
    paths/sizes/mtimes + `Build.FINGERPRINT`; compute SHA-256 across base + all split APKs on first
    encounter, version/metadata change, or periodic interval (e.g., 7 days).
- **Schema versioning everywhere**: include `matcherSchema` in `appTag` / file identity **and**
  verify it when accepting hot-reload handoff descriptor bundles so a matcher refactor never reuses
  descriptors from an older schema.
- **Atomic file writes**: write to `<name>.<uuid>.tmp` → `stream.fd.sync()` → `renameTo(target)`;
  bound max bytes read from cache files; cache write failures must never discard an already
  verified in-memory resolution.

---

## 4. Reflection Safety & High-Precision Query Design

### 4.1 Safe Descriptor Reflection Without Premature `<clinit>`
In sensitive hosts (SystemUI, Themes, system components), `DexMethod.getMethodInstance(loader)` can
fall back to JNI or trigger class initialization on unrelated host types on a worker thread. Prefer
using `DexMethod(descriptor)` **purely as a descriptor parser**:

```kotlin
val sig = DexMethod(descriptor)
require(sig.isMethod)
val owner = Class.forName(sig.className, false, loader)
val params = sig.paramTypeNames.map { name ->
    when (name) {
        "boolean" -> java.lang.Boolean.TYPE
        "byte" -> java.lang.Byte.TYPE
        "char" -> java.lang.Character.TYPE
        "short" -> java.lang.Short.TYPE
        "int" -> java.lang.Integer.TYPE
        "long" -> java.lang.Long.TYPE
        "float" -> java.lang.Float.TYPE
        "double" -> java.lang.Double.TYPE
        "void" -> Void.TYPE
        else -> Class.forName(
            if (name.endsWith("[]")) DexSignUtil.getTypeSign(name).replace('/', '.') else name,
            false,
            loader,
        )
    }
}.toTypedArray()
val method = owner.getDeclaredMethod(sig.name, *params)
require(DexSignUtil.getDescriptor(method) == descriptor && !Modifier.isNative(method.modifiers))
method.isAccessible = true
```

### 4.2 Role-Proof & Tiered Matchers
- **Tiered anchors & strict structural fallback when upstream removes a flag/string**:
  - Tier 1: exact string-pool anchor (`usingEqStrings(...)`) — fastest lookup;
  - Tier 2: source-trace / log / Compose anchor (`usingStrings(...)`);
  - Tier 3: pure structural graph fallback (callers/callees, field Read/Write, parameter/return types, enum-constant proofs). Keep the primary anchor strict (`markers.size == 1`) and enter the hintless structural graph fallback **only** when `markers.isEmpty()` (e.g., upstream deleted an old feature flag or diagnostic string): walk from a known surviving method/owner via instance field types, exact invoke/field-use counts, and caller ownership, still enforcing `matches.size == 1` and logging per-stage candidate counts (`coordinators / gates / models / targets`) so misses and ambiguities remain diagnosable.
- **Optional secondary hooks across host versions**: when a newer host version removes a secondary target (such as a constructor flag initializer that became unnecessary), represent that resolved slot as nullable and gate API 102 hot-reload re-resolution (`needsResolution`) on `slot != null && id !in oldHookIds` so reloads never rescan DexKit searching for a deleted hook.
- **Deoptimize small gates/constructors together with callers**: for small 0-arg `boolean` gates or constructors prone to ART JIT inlining, use DexKit `target.getCallers()` to `deoptimize` both the hooked executable and every caller (methods and constructors), logging `deoptimized=succeeded/attempted` at `INFO` on full success and `WARN` on partial failure.
- **Fail closed with budgets**: cap candidate count (`check(candidates.size <= 64)`) and require
  strict uniqueness (`check(matches.size == 1)`). Distinguish `MISS` vs `UNIQUE` vs `AMBIGUOUS`
  in diagnostics; never blindly take `.first()`.
- **Match runtime binder/hook constraints**: ensure every constraint assumed at hook/call time
  (exact parameter types, static vs instance, non-abstract, non-synthetic `modifiers and 0x1000 == 0`,
  bounded transitive dependency walk) is checked inside the matcher rather than failing later at
  runtime.
- **Kotlin / R8 obfuscation quirks**: OEMs frequently obfuscate `kotlin.jvm.internal.Intrinsics`
  simple names; match its namespace + descriptor regex (`Lkotlin/jvm/internal/[^;]+;->[^;(]+\(Ljava/lang/Object;Ljava/lang/String;\)V`)
  instead of hardcoding `Intrinsics.checkNotNullParameter`.
- **Thread budgeting & coalescing**: call `dex.setThreadNum(1)` inside system processes (`2` max for
  huge app APKs on a background worker) and coalesce repeated lifecycle triggers onto one pending
  slot so concurrent `DexKitBridge` scans never race inside the same process.

---

## 5. Offline Desktop Testing & LGPL 3.0 Compliance

### 5.1 Offline Verification Against Pulled OEM APKs
- Pull the exact target APK set (`pm path <pkg>`) and record SHA-256 hashes before writing queries.
- DexKit can execute offline on macOS/Linux JVM against pulled APKs using desktop `libdexkit.dylib`
  / `libdexkit.so` alongside `dexkit.jar`, validating `UNIQUE` / `MISS` / `AMBIGUOUS` outcomes and
  `getDexNum()` across multiple OEM builds before deploying to a device.
- Pair offline matcher verification with automated cache-only unit/instrumented tests asserting
  every required role restores with zero `DexKitBridge` creation and zero JNI loads.

### 5.2 LGPL 3.0 + Apache 2.0 Distribution Checklist
Because DexKit's native `Core/` is licensed under **LGPL 3.0** (and Kotlin/Java wrapper under
**Apache 2.0**), any APK distributing `org.luckypray:dexkit` should include:
1. Bundled license texts: `DexKit-Apache-2.0.txt`, `DexKit-LGPL-3.0.txt`, and `GPL-3.0.txt`.
2. Prominent attribution notice (e.g., `META-INF/DEXKIT-NOTICE` and in-app Third-Party Notices).
3. Corresponding DexKit release source link (`https://github.com/LuckyPray/DexKit/tree/<version>`)
   and step-by-step instructions (`DexKit-SOURCE.txt`) for rebuilding/relinking the app against a
   user-modified DexKit AAR, explicitly preserving the recipient's right to modify DexKit and
   reverse-engineer the app to debug those modifications.

---

## 6. External Community Reference Notes (Non-Authoritative)

> **Provenance notice**: The items below are summarized from external open-source skill
> documentation and are **not** primary firsthand measurements from this repository. Verify
> benchmark numbers and API specifics against the resolved DexKit JAR and your target APK before
> relying on them.

- **Source**: [sakura520222/skill](https://github.com/sakura520222/skill) →
  `skills/lsposed-module-dev/references/reflection-dexkit.md` (v1.0.0, snapshot `2026-12-03`, citing
  `LuckyPray/DexKit@57701b7f` / `2.3.1`):
  - **Chained `findClass` → `findMethod` performance** *(benchmark from upstream DexKit docs,
    unmeasured locally)*: prefer `bridge.findClass { ... }.findMethod { ... }` over
    `bridge.findMethod { matcher { declaredClass { ... } } }`, which re-evaluates the class matcher
    for every method in DEX (upstream example cites `4310ms` → `77ms`).
  - **Batch string queries**: merge multiple independent string-anchor lookups with
    `batchFindClassUsingStrings` / `batchFindMethodUsingStrings` to scan once.
  - **`modifiers` vs `accessFlags`**: `modifiers` mirrors `java.lang.reflect.Modifier`, while
    `accessFlags` exposes raw DEX `DexAccessFlags` (such as `CONSTRUCTOR` and
    `DECLARED_SYNCHRONIZED`).
  - **Descriptor syntax**: Dalvik descriptors name constructors `<init>` and static initializers
    `<clinit>`, while query fields like `className` / `returnType` use Java notation (`int`,
    `java.lang.String`, `int[]`).
