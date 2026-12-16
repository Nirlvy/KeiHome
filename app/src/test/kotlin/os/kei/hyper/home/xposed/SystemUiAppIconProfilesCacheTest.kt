package os.kei.hyper.home.xposed

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemUiAppIconProfilesCacheTest {
  private class Fixture {
    @Suppress("unused")
    val pkg: String = "a"

    @Suppress("unused")
    val uid: Int = 1

    @Suppress("unused")
    val icon: Any = Any()

    @Suppress("unused")
    fun bitmap(): Int = 1

    @Suppress("unused")
    fun consumer(): Unit = Unit

    @Suppress("unused")
    fun notifyBind(): Unit = Unit

    @Suppress("unused")
    fun islandFactory(): String = ""

    companion object {
      @Suppress("unused")
      val cacheField: Any = Any()
    }
  }

  @Test
  fun persistsAndRestoresHostAndPluginProfilesIndependentlyAcrossOta() {
    val dir = Files.createTempDirectory("keihome-appicon-cache-").toFile()
    try {
      val hostApk = File(dir, "MiuiSystemUI.apk")
      val pluginApk = File(dir, "MiuiSystemUIPlugin.apk")
      val cacheDir = File(dir, "code_cache").apply { mkdirs() }
      writeZip(hostApk, "AndroidManifest.xml" to "h1".toByteArray(), "classes.dex" to "hd1".toByteArray())
      writeZip(pluginApk, "AndroidManifest.xml" to "p1".toByteArray(), "classes.dex" to "pd1".toByteArray())

      val bitmap = Fixture::class.java.getDeclaredMethod("bitmap")
      val consumer = Fixture::class.java.getDeclaredMethod("consumer")
      val notifyBind = Fixture::class.java.getDeclaredMethod("notifyBind")
      val islandFactory = Fixture::class.java.getDeclaredMethod("islandFactory")
      val pkg = Fixture::class.java.getDeclaredField("pkg")
      val uid = Fixture::class.java.getDeclaredField("uid")
      val icon = Fixture::class.java.getDeclaredField("icon")
      val cacheField = Fixture::class.java.getDeclaredField("cacheField")

      // Cold miss: record all four sections and flush.
      val cold = SystemUiAppIconProfilesCache.Session(cacheDir, hostApk.path)
      assertNull(cold.cachedCore())
      assertFalse(cold.isFoldedVerified())
      assertNull(cold.cachedNotification())
      assertNull(cold.cachedIsland(pluginApk.path))
      cold.recordCore(bitmap, consumer)
      cold.recordFoldedVerified()
      cold.recordNotification(notifyBind, null, listOf(notifyBind), pkg, uid, icon)
      cold.recordIsland(pluginApk.path, islandFactory, cacheField)
      cold.flushIfDirty()

      val cacheFile = File(cacheDir, SystemUiAppIconProfilesCache.FILE_NAME)
      assertTrue(cacheFile.isFile)
      val mtimeAfterCold = cacheFile.lastModified()

      // Warm hit: all four restore cleanly with zero rewrite.
      val warm = SystemUiAppIconProfilesCache.Session(cacheDir, hostApk.path)
      assertNotNull(warm.cachedCore())
      assertTrue(warm.isFoldedVerified())
      assertNotNull(warm.cachedNotification())
      assertNotNull(warm.cachedIsland(pluginApk.path))
      warm.flushIfDirty()
      assertEquals(mtimeAfterCold, cacheFile.lastModified())

      // Plugin-only OTA: host sections still hit cache; only island misses.
      writeZip(pluginApk, "AndroidManifest.xml" to "p1".toByteArray(), "classes.dex" to "pd2".toByteArray())
      val pluginOta = SystemUiAppIconProfilesCache.Session(cacheDir, hostApk.path)
      assertNotNull(pluginOta.cachedCore())
      assertTrue(pluginOta.isFoldedVerified())
      assertNotNull(pluginOta.cachedNotification())
      assertNull(pluginOta.cachedIsland(pluginApk.path))
      pluginOta.recordIsland(pluginApk.path, islandFactory, cacheField)
      pluginOta.flushIfDirty()

      val afterPluginOta = SystemUiAppIconProfilesCache.Session(cacheDir, hostApk.path)
      assertNotNull(afterPluginOta.cachedCore())
      assertNotNull(afterPluginOta.cachedIsland(pluginApk.path))

      // Host-only OTA: plugin island still hits cache; host sections miss.
      writeZip(hostApk, "AndroidManifest.xml" to "h1".toByteArray(), "classes.dex" to "hd2".toByteArray())
      val hostOta = SystemUiAppIconProfilesCache.Session(cacheDir, hostApk.path)
      assertNull(hostOta.cachedCore())
      assertFalse(hostOta.isFoldedVerified())
      assertNull(hostOta.cachedNotification())
      assertNotNull(hostOta.cachedIsland(pluginApk.path))
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test
  fun malformedOrOversizedCacheFallsBackCleanly() {
    val dir = Files.createTempDirectory("keihome-appicon-bad-").toFile()
    try {
      val hostApk = File(dir, "MiuiSystemUI.apk")
      writeZip(hostApk, "classes.dex" to "hd1".toByteArray())
      val cacheDir = File(dir, "code_cache").apply { mkdirs() }
      val cacheFile = File(cacheDir, SystemUiAppIconProfilesCache.FILE_NAME)

      cacheFile.writeText("{not-json")
      assertNull(SystemUiAppIconProfilesCache.Session(cacheDir, hostApk.path).cachedCore())

      cacheFile.writeBytes(ByteArray(SystemUiAppIconProfilesCache.MAX_BYTES + 1) { 'x'.code.toByte() })
      assertNull(SystemUiAppIconProfilesCache.Session(cacheDir, hostApk.path).cachedCore())
    } finally {
      dir.deleteRecursively()
    }
  }

  private fun writeZip(target: File, vararg entries: Pair<String, ByteArray>) {
    ZipOutputStream(target.outputStream()).use { zip ->
      for ((name, data) in entries) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(data)
        zip.closeEntry()
      }
    }
  }
}
