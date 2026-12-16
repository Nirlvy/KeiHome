package os.kei.hyper.home.xposed

import java.io.Closeable
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile
import org.luckypray.dexkit.DexKitBridge

/**
 * Lazily opens at most one closeable bridge per canonical APK path for a single initialization
 * batch, and closes all opened handles deterministically in [close].
 */
internal open class ScopedBridgeSession<T : Closeable>(
  private val opener: (String) -> T,
) : Closeable {
  private val bridges = LinkedHashMap<String, T>()
  private var closed = false

  var openedCount: Int = 0
    private set

  fun <R> withBridge(apkPath: String, block: (T) -> R): R {
    check(!closed) { "Scoped bridge session is already closed" }
    val key = canonicalApkKey(apkPath)
    val bridge = bridges.getOrPut(key) {
      opener(apkPath).also { openedCount++ }
    }
    return block(bridge)
  }

  override fun close() {
    if (closed) return
    closed = true
    var firstFailure: Throwable? = null
    for (bridge in bridges.values) {
      try {
        bridge.close()
      } catch (failure: Throwable) {
        if (firstFailure == null) firstFailure = failure
        else firstFailure.addSuppressed(failure)
      }
    }
    bridges.clear()
    if (firstFailure != null) throw firstFailure
  }

  private companion object {
    fun canonicalApkKey(apkPath: String): String =
      try { File(apkPath).canonicalPath } catch (_: Exception) { File(apkPath).absolutePath }
  }
}

/**
 * Shared `DexKitBridge` session for a single SystemUI initialization batch.
 *
 * SystemUI resolves up to 7 profiles spanning two APKs (`com.android.systemui` and
 * `miui.systemui.plugin`). Sharing one lazy bridge per APK (with `setThreadNum(1)`) prevents
 * repeated DEX parsing and global cross-reference warm-ups on cold miss while opening zero
 * bridges when every profile hits its descriptor cache.
 */
internal class SystemUiDexKitSession(
  cacheDir: File?,
) : ScopedBridgeSession<DexKitBridge>({ apkPath ->
  SystemUiMaterialDexKit.open(apkPath, cacheDir).apply { setThreadNum(1) }
}) {
  companion object {
    inline fun <R> useBridge(
      session: SystemUiDexKitSession?,
      apkPath: String,
      cacheDir: File?,
      crossinline block: (DexKitBridge) -> R,
    ): R = if (session != null) {
      session.withBridge(apkPath) { dex -> block(dex) }
    } else {
      SystemUiMaterialDexKit.open(apkPath, cacheDir).use { dex ->
        dex.setThreadNum(1)
        block(dex)
      }
    }

    /**
     * Fast ZIP central-directory fingerprint of `AndroidManifest.xml` and every `classes*.dex`
     * entry (no DEX decompression), keyed together with the APK's canonical path.
     */
    fun apkSourceFingerprint(path: String): String {
      val digest = MessageDigest.getInstance("SHA-256")
      digest.update(File(path).canonicalPath.toByteArray(Charsets.UTF_8))
      ZipFile(path).use { zip ->
        zip.entries().asSequence().filter {
          it.name == "AndroidManifest.xml" || DEX_ENTRY_PATTERN.matches(it.name)
        }.sortedBy { it.name }.forEach {
          digest.update("\n${it.name}:${it.size}:${it.crc}".toByteArray(Charsets.UTF_8))
        }
      }
      return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private val DEX_ENTRY_PATTERN = Regex("classes(?:[0-9]+)?\\.dex")
  }
}
