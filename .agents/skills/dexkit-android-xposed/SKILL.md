---
name: dexkit-android-xposed
description: >-
  Design, implement, optimize, cache, debug, and audit LuckyPray DexKit (`org.luckypray:dexkit`)
  in Android and libxposed API 102 Xposed modules. Use whenever adding or upgrading DexKit,
  resolving obfuscated host/OEM APK classes, methods, or fields, designing `:resolver` process
  isolation or `DexKitCacheBridge` + MMKV caches, fixing FlatBuffers `FLATBUFFERS_23_5_26`
  `NoSuchMethodError`, `RecyclableBridge` / ClassLoader hot-reload leaks, `libdexkit.so`
  `UnsatisfiedLinkError` across reloads, native thread-pool `SIGABRT`, offline desktop
  `libdexkit.dylib`/`.so` verification, or LGPL 3.0 compliance notices.
---

# DexKit Android & libxposed API 102 Engineering Guide

Practical contract for using `org.luckypray:dexkit` (verified baseline `2.3.1`) safely and fast
in production Android Xposed modules under `libxposed` API 102 (`autoHotReload=true`).

---

## Core Iron Rules

1. **Never force-upgrade DexKit's transitive `flatbuffers-java` runtime.**
   DexKit `2.3.x` generated classes call `com.google.flatbuffers.Constants.FLATBUFFERS_23_5_26()`.
   Forcing `com.google.flatbuffers:flatbuffers-java` to `25.x` removes that symbol and crashes at
   runtime with `NoSuchMethodError`. Keep FlatBuffers pinned to DexKit's companion `23.5.26`.
2. **Never put `libdexkit.so` in `META-INF/xposed/native_init.list`.**
   `libdexkit.so` is a plain JNI analysis library and exports no `native_init` symbol. Also never
   blindly copy `packaging.resources.excludes += "**"` from minimal samples (it strips Kotlin and
   DexKit metadata).
3. **Never confuse `RecyclableBridge.close()` with `destroy()`, and never host `MMKV` + `DexKitCacheBridge` inside API 102 hooked processes.**
   - `RecyclableBridge.close()` only returns the wrapper to a weak pool; always call
     `bridge.destroy()` in `finally` on both cache-only and query passes.
   - `MMKV` retains a permanent JNI global class reference to `com.tencent.mmkv.MMKV` with no
     `JNI_OnUnload`. Running `MMKV + DexKitCacheBridge` directly in hooked hosts pins old module
     `ClassLoader`s across reloads until LSPosed hits its 8-generation limit. Isolate them in an
     unhooked `:resolver` `ContentProvider` process outside `scope.list` and pass only
     classloader-neutral descriptor strings across Binder.
4. **Enforce zero-JNI cache hits (`Pass.CACHE_ONLY` before `Pass.QUERY`).**
   Do **not** call `System.loadLibrary("dexkit")` until a cache-only lookup misses or fails
   integrity checks. A warm hit on an unchanged host APK must prove
   `queries=0, bridges=0, jniLoads=0`.
5. **Handle multi-ClassLoader `libdexkit.so` reload conflicts whenever DexKit runs inside a hooked host.**
   If a module intentionally runs `DexKitBridge` inside a hooked process (e.g., SystemUI plugin
   scanning without a `:resolver` provider), API 102 hot reload will throw `UnsatisfiedLinkError`
   (`already loaded in another ClassLoader` / `no implementation found`) when the new generation
   calls `System.loadLibrary("dexkit")`. Fall back to copying `libdexkit.so` from the current
   generation's `BaseDexClassLoader.findLibrary("dexkit")` into host `codeCacheDir`, setting
   `setReadOnly()` (Android 14+ DCL rule), calling `System.load(...)`, and deleting the temp file
   in `finally`. Always check `bridge.isValid` immediately after `DexKitBridge.create(...)`.
6. **Never trust `versionCode` alone for cache validity, and never silently grab `.first()` on ambiguous matches.**
   Bind cache identity to `packageName + versionCode + matcherSchema` **plus** APK content/metadata
   identity (ZIP DEX/Manifest CRC stamp or SHA-256 across base + split APKs). Enforce candidate
   budgets (`<= 64`) and strict uniqueness (`matches.size == 1`); fail closed on `MISS` (`0`) or
   `AMBIGUOUS` (`> 1`).
7. **Keep DexKit off Main/UI and `onHotReloaded()` Binder threads, and cap native fan-out.**
   Use an owned, coalescing, drainable background worker (`THREAD_PRIORITY_BACKGROUND`,
   `isDaemon = true`, `contextClassLoader = ClassLoader.getSystemClassLoader()`), call
   `dex.setThreadNum(1)` (or `2` on 250+ MB APKs), and wait for active scans to drain in
   `onHotReloading()`.
8. **Use DexKit only to locate runtime symbols already proven by static reverse engineering.**
   Matches and cached descriptors never replace inspecting the exact target APK's control flow
   (e.g., via DexSQL / JADX).
9. **Ship LGPL 3.0 + Apache 2.0 compliance notices.**
   DexKit's Java/Kotlin layer is Apache 2.0, while its native C++ `Core/` is **LGPL 3.0**. Bundle
   both license texts, GPL 3.0, an attribution notice, and rebuild/relink instructions for modified
   DexKit builds without restricting reverse engineering to debug DexKit modifications.

---

## Quick Triage Decision Table

| Symptom | Likely Root Cause | First Check & Fix |
| --- | --- | --- |
| `NoSuchMethodError: Constants.FLATBUFFERS_23_5_26` | Transitive `flatbuffers-java` upgraded past `23.5.26` | Check `./gradlew :app:dependencyInsight --dependency flatbuffers-java`; remove forced bump and align with DexKit's generated version. |
| `UnsatisfiedLinkError: already loaded in another ClassLoader` / `No implementation found` after hot reload | New API 102 generation calling `System.loadLibrary("dexkit")` in a host where an older generation still holds the mapping | Prefer moving DexKit to an unhooked `:resolver` process; if in-host is required, use the `codeCacheDir` read-only temp copy loader (see [references/pitfalls-and-patterns.md](./references/pitfalls-and-patterns.md#2-process-isolation-vs-in-host-hot-reload-loading)). |
| Native `SIGABRT` on teardown / shared thread-pool destroy | Pre-`2.3.0` shared query scheduler destruction race | Upgrade to DexKit `2.3.1+`, destroy bridges deterministically in `finally`, and avoid concurrent overlapping bridges in one host. |
| Old `LspModuleClassLoader` stuck across hot reloads (`pending` grows to 8) | `MMKV` JNI global ref or `RecyclableBridge.close()` (instead of `destroy()`) retained inside a hooked host | Move `MMKV + DexKitCacheBridge` to `:resolver`; replace `use { }` with explicit `try { ... } finally { bridge.destroy() }`. |
| Unexpected `<clinit>` / unrelated class init crash on background worker | Calling `DexMethod.getMethodInstance(loader)` directly on sensitive SystemUI/framework classes | Use `DexMethod(descriptor)` only as a parser + `Class.forName(name, false, loader)` + `getDeclaredMethod(...)` + exact `DexSignUtil.getDescriptor` & `modifiers` check. |
| Cache hit returns wrong method after silent OEM update or matcher refactor | Cache keyed only on `versionCode` without content stamp or `matcherSchema` bump | Add `matcherSchema` to `appTag` (and validate it across hot-reload handoff bundles) + ZIP DEX/Manifest CRC or SHA-256 fingerprint verification. |
| Cold scan takes seconds on large APKs (200+ MB) | Heavy `findMethod { matcher { declaredClass { ... } } }` re-scanning class predicates per method, or unrestricted string contains | Narrow via `findClass { ... }.findMethod { ... }`, `searchPackages` / `excludePackages`, tiered `usingEqStrings` -> `usingStrings` -> structural fallback, or `batchFind*UsingStrings`. |
| `DexKitBridge.create(apkPath)` returns unusable bridge or crashes | Unreadable/split APK path or invalid handle not checked | Verify `File(apkPath).isFile && canRead()`, check `bridge.isValid` immediately, and close on `!isValid`. |

---

## Standard Implementation Workflow

1. **Prove control flow statically first**: inspect the exact target APK (base + splits) to define
   each role's exact semantic contract (owner, parameters, return type, static/instance, invoked
   callees, field reads/writes, string anchors).
2. **Choose deployment boundary**:
   - Multi-scope module or MMKV-backed `DexKitCacheBridge` → dedicated unhooked `:resolver`
     `ContentProvider` process returning neutral descriptors.
   - Single-host lightweight scanner without MMKV → in-host `DexKitBridge` with single-owner JNI
     loader, `codeCacheDir` read-only reload fallback, atomic JSON/text descriptor cache, and
     bounded `setThreadNum(1)`.
3. **Implement cache-first resolution**:
   - Serialize per target package with a `ReentrantLock` so fingerprint verification, schema clear,
     and multi-key resolution execute atomically.
   - Run Pass 1 (`CACHE_ONLY`) with zero JNI load; only on miss/corruption clear the single schema
     namespace (`DexKitCacheBridge.clearCache(appTag)`), lazy-load `libdexkit.so`, run Pass 2
     (`QUERY`), and `destroy()`/`close()` in `finally`.
4. **Write strict role-proof matchers**:
   - Prefer tiered anchors (fast exact string → trace string → structural graph) with hard
     candidate budgets and `matches.size == 1` assertions.
   - Re-verify reflected `Method`/`Field` descriptor and modifiers against the live `ClassLoader`
     without prematurely initializing target classes (`initialize = false`).
5. **Verify on three layers**:
   - **Offline / JVM**: run queries offline against pulled OEM APKs (`libdexkit.dylib`/`.so` +
     `dexkit.jar`) and unit-test cache schema isolation, corruption recovery, and exact reflection.
   - **Cache-only invariant**: assert a warm run executes with `queries=0, bridges=0, jniLoads=0`
     (never opening DexKit).
   - **Release R8 + 2-round API 102 hot reload**: confirm minified Release preserves DexKit consumer
     rules, does not leak old `ClassLoader`s, and survives two consecutive in-place updates.

Detailed code patterns, cache key encoding (`dkcb:<pkg>%3A`), reflection helpers, offline desktop
setup, LGPL 3.0 checklist, and attributed external notes live in
[references/pitfalls-and-patterns.md](./references/pitfalls-and-patterns.md).
