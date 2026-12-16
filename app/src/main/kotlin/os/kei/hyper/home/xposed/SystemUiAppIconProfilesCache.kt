package os.kei.hyper.home.xposed

import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Field
import java.lang.reflect.Method
import org.json.JSONArray
import org.json.JSONObject
import org.luckypray.dexkit.util.DexSignUtil

/**
 * Atomic descriptor cache for SystemUI's lightweight app-icon profiles (`core`, `folded`,
 * `notification` on `com.android.systemui`, and `island` on `miui.systemui.plugin`).
 *
 * Each APK's entries are keyed independently by its ZIP central-directory `AndroidManifest.xml` +
 * `classes*.dex` CRC fingerprint so an OTA of one APK never invalidates the other, and warm boots
 * plus API 102 hot reloads skip DexKit and `libdexkit.so` completely (`bridges=0, jniLoads=0`).
 * Every restored descriptor is re-reflected with `initialize = false` in the live host loader and
 * validated against its exact runtime contract.
 */
internal object SystemUiAppIconProfilesCache {
  internal const val SCHEMA = 1
  internal const val MAX_BYTES = 64 * 1024
  internal const val FILE_NAME = "keihome-systemui-app-icon-profiles.json"

  data class CoreDescriptors(val bitmap: String, val consumer: String)

  data class NotificationDescriptors(
    val method: String,
    val custom: String?,
    val callers: List<String>,
    val pkg: String,
    val uid: String,
    val icon: String,
  )

  data class IslandDescriptors(val factory: String, val cacheField: String)

  data class Snapshot(
    val hostSource: String? = null,
    val pluginSource: String? = null,
    val core: CoreDescriptors? = null,
    val foldedVerified: Boolean = false,
    val notification: NotificationDescriptors? = null,
    val island: IslandDescriptors? = null,
  )

  class Session(
    private val directory: File?,
    private val hostApkPath: String?,
  ) {
    private val file: File? = directory?.let { File(it, FILE_NAME) }
    private val cached: Snapshot = file?.let { readSnapshot(it) } ?: Snapshot()
    private val hostSource: String? = hostApkPath?.let {
      runCatching { SystemUiDexKitSession.apkSourceFingerprint(it) }.getOrNull()
    }
    private val hostMatches: Boolean = hostSource != null && cached.hostSource == hostSource

    private var pluginSource: String? = null
    private var pluginMatches: Boolean? = null

    private var nextCore: CoreDescriptors? = if (hostMatches) cached.core else null
    private var nextFolded: Boolean = hostMatches && cached.foldedVerified
    private var nextNotification: NotificationDescriptors? = if (hostMatches) cached.notification else null
    private var nextIsland: IslandDescriptors? = cached.island
    private var nextPluginSource: String? = cached.pluginSource
    private var dirty: Boolean = false

    fun cachedCore(): CoreDescriptors? = if (hostMatches) cached.core else null

    fun isFoldedVerified(): Boolean = hostMatches && cached.foldedVerified

    fun cachedNotification(): NotificationDescriptors? = if (hostMatches) cached.notification else null

    fun cachedIsland(pluginApkPath: String): IslandDescriptors? =
      if (checkPluginMatches(pluginApkPath)) cached.island else null

    fun recordCore(bitmap: Method, consumer: Method) {
      if (hostSource == null) return
      val value = CoreDescriptors(DexSignUtil.getDescriptor(bitmap), DexSignUtil.getDescriptor(consumer))
      if (!hostMatches || cached.core != value) dirty = true
      nextCore = value
    }

    fun recordFoldedVerified() {
      if (hostSource == null) return
      if (!hostMatches || !cached.foldedVerified) dirty = true
      nextFolded = true
    }

    fun recordNotification(
      method: Method,
      custom: Method?,
      callers: List<Method>,
      pkg: Field,
      uid: Field,
      icon: Field,
    ) {
      if (hostSource == null) return
      val value = NotificationDescriptors(
        method = DexSignUtil.getDescriptor(method),
        custom = custom?.let(DexSignUtil::getDescriptor),
        callers = callers.map(DexSignUtil::getDescriptor),
        pkg = DexSignUtil.getDescriptor(pkg),
        uid = DexSignUtil.getDescriptor(uid),
        icon = DexSignUtil.getDescriptor(icon),
      )
      if (!hostMatches || cached.notification != value) dirty = true
      nextNotification = value
    }

    fun recordIsland(pluginApkPath: String, factory: Method, cacheField: Field) {
      val matches = checkPluginMatches(pluginApkPath)
      val source = pluginSource ?: return
      val value = IslandDescriptors(DexSignUtil.getDescriptor(factory), DexSignUtil.getDescriptor(cacheField))
      if (!matches || cached.island != value) dirty = true
      nextPluginSource = source
      nextIsland = value
    }

    fun flushIfDirty() {
      if (!dirty) return
      val target = file ?: return
      val resolvedHostSource = hostSource ?: cached.hostSource
      val resolvedPluginSource = pluginSource ?: nextPluginSource
      val snapshot = Snapshot(
        hostSource = resolvedHostSource,
        pluginSource = resolvedPluginSource,
        core = nextCore,
        foldedVerified = nextFolded,
        notification = nextNotification,
        island = if (pluginSource != null && pluginMatches == false && nextIsland === cached.island) null else nextIsland,
      )
      try {
        writeSnapshot(target, snapshot)
        dirty = false
      } catch (failure: Throwable) {
        recoverableSystemUiFailure(failure)
      }
    }

    private fun checkPluginMatches(pluginApkPath: String): Boolean {
      pluginMatches?.let { return it }
      val source = runCatching { SystemUiDexKitSession.apkSourceFingerprint(pluginApkPath) }.getOrNull()
      pluginSource = source
      val matches = source != null && cached.pluginSource == source
      pluginMatches = matches
      if (!matches) {
        nextPluginSource = source
        nextIsland = null
      }
      return matches
    }
  }

  internal fun readSnapshot(file: File): Snapshot? = try {
    if (!file.isFile) null else {
      val length = file.length()
      check(length in 1..MAX_BYTES.toLong()) { "App-icon profile cache out of bounds: $length" }
      val bytes = file.inputStream().use { input -> input.readNBytes(MAX_BYTES + 1) }
      check(bytes.size in 1..MAX_BYTES) { "App-icon profile cache exceeded size cap" }
      decode(JSONObject(String(bytes, Charsets.UTF_8)))
    }
  } catch (failure: Throwable) {
    recoverableSystemUiFailure(failure)
    null
  }

  internal fun writeSnapshot(target: File, snapshot: Snapshot) {
    val bytes = encode(snapshot).toString().toByteArray(Charsets.UTF_8)
    check(bytes.size <= MAX_BYTES) { "App-icon profile cache exceeds $MAX_BYTES bytes" }
    val parent = requireNotNull(target.parentFile)
    if (!parent.isDirectory) parent.mkdirs()
    val tmp = File.createTempFile("keihome-app-icons-", ".tmp", parent)
    try {
      FileOutputStream(tmp).use { output ->
        output.write(bytes)
        output.fd.sync()
      }
      if (!tmp.renameTo(target)) {
        if (target.exists() && target.delete() && tmp.renameTo(target)) return
        error("Could not commit app-icon profile cache: ${target.name}")
      }
    } catch (failure: Throwable) {
      tmp.delete()
      throw failure
    }
  }

  internal fun encode(snapshot: Snapshot): JSONObject = JSONObject().apply {
    put("schema", SCHEMA)
    snapshot.hostSource?.let { put("hostSource", it) }
    snapshot.pluginSource?.let { put("pluginSource", it) }
    snapshot.core?.let { core ->
      put("core", JSONObject().put("bitmap", core.bitmap).put("consumer", core.consumer))
    }
    if (snapshot.foldedVerified) put("foldedVerified", true)
    snapshot.notification?.let { n ->
      put("notification", JSONObject().apply {
        put("method", n.method)
        put("custom", n.custom ?: JSONObject.NULL)
        put("callers", JSONArray(n.callers))
        put("pkg", n.pkg)
        put("uid", n.uid)
        put("icon", n.icon)
      })
    }
    snapshot.island?.let { i ->
      put("island", JSONObject().put("factory", i.factory).put("cacheField", i.cacheField))
    }
  }

  internal fun decode(json: JSONObject): Snapshot {
    check(json.getInt("schema") == SCHEMA) { "Unsupported app-icon profile cache schema" }
    val core = json.optJSONObject("core")?.let { c ->
      CoreDescriptors(c.getString("bitmap"), c.getString("consumer"))
    }
    val notification = json.optJSONObject("notification")?.let { n ->
      val callerArray = n.getJSONArray("callers")
      check(callerArray.length() <= 16) { "Cached notification caller list exceeds budget" }
      NotificationDescriptors(
        method = n.getString("method"),
        custom = n.stringOrNull("custom"),
        callers = (0 until callerArray.length()).map { callerArray.getString(it) },
        pkg = n.getString("pkg"),
        uid = n.getString("uid"),
        icon = n.getString("icon"),
      )
    }
    val island = json.optJSONObject("island")?.let { i ->
      IslandDescriptors(i.getString("factory"), i.getString("cacheField"))
    }
    return Snapshot(
      hostSource = json.stringOrNull("hostSource"),
      pluginSource = json.stringOrNull("pluginSource"),
      core = core,
      foldedVerified = json.optBoolean("foldedVerified", false),
      notification = notification,
      island = island,
    )
  }

  private fun JSONObject.stringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) getString(key) else null
}
