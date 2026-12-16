package os.kei.hyper.home.xposed

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemUiDexKitSessionTest {
  private class FakeBridge(
    val path: String,
    private val failOnClose: Boolean = false,
  ) : Closeable {
    var closed = false
      private set

    override fun close() {
      closed = true
      if (failOnClose) throw IOException("close failure for $path")
    }
  }

  @Test
  fun opensZeroBridgesWhenAllProfilesHitCache() {
    val opened = mutableListOf<FakeBridge>()
    ScopedBridgeSession { path -> FakeBridge(path).also(opened::add) }.use { session ->
      assertEquals(0, session.openedCount)
    }
    assertTrue(opened.isEmpty())
  }

  @Test
  fun sharesOneBridgePerCanonicalApkAcrossMultipleProfiles() {
    val dir = Files.createTempDirectory("keihome-dex-session-").toFile()
    try {
      val hostApk = File(dir, "MiuiSystemUI.apk").apply { writeText("host") }
      val pluginApk = File(dir, "MiuiSystemUIPlugin.apk").apply { writeText("plugin") }
      val nonCanonicalHost = File(dir, "./MiuiSystemUI.apk").path
      val opened = mutableListOf<FakeBridge>()

      ScopedBridgeSession { path -> FakeBridge(path).also(opened::add) }.use { session ->
        val b1 = session.withBridge(hostApk.path) { it }
        val b2 = session.withBridge(nonCanonicalHost) { it }
        val b3 = session.withBridge(hostApk.path) { it }
        val b4 = session.withBridge(pluginApk.path) { it }
        val b5 = session.withBridge(pluginApk.path) { it }

        assertSame(b1, b2)
        assertSame(b1, b3)
        assertSame(b4, b5)
        assertNotEquals(b1, b4)
        assertEquals(2, session.openedCount)
      }

      assertEquals(2, opened.size)
      assertTrue(opened.all { it.closed })
    } finally {
      dir.deleteRecursively()
    }
  }

  @Test
  fun profileFailureDoesNotBreakSiblingProfilesSharingTheBridge() {
    val opened = mutableListOf<FakeBridge>()
    ScopedBridgeSession { path -> FakeBridge(path).also(opened::add) }.use { session ->
      assertThrows(IllegalStateException::class.java) {
        session.withBridge("/tmp/shared.apk") { error("optional profile missed") }
      }
      val siblingResult = session.withBridge("/tmp/shared.apk") { "ok:${it.path}" }
      assertEquals("ok:/tmp/shared.apk", siblingResult)
      assertEquals(1, session.openedCount)
    }
    assertTrue(opened.single().closed)
  }

  @Test
  fun closeClosesAllBridgesEvenWhenOneCloseThrowsAndRejectsLaterUse() {
    val opened = mutableListOf<FakeBridge>()
    val session = ScopedBridgeSession { path ->
      FakeBridge(path, failOnClose = path.endsWith("a.apk")).also(opened::add)
    }
    session.withBridge("/tmp/a.apk") { }
    session.withBridge("/tmp/b.apk") { }

    assertThrows(IOException::class.java) { session.close() }
    assertTrue(opened.all { it.closed })
    assertThrows(IllegalStateException::class.java) {
      session.withBridge("/tmp/a.apk") { }
    }
  }

  @Test
  fun apkSourceFingerprintDetectsDexContentChangeWithoutChangingLength() {
    val dir = Files.createTempDirectory("keihome-apk-fp-").toFile()
    try {
      val apk = File(dir, "sample.apk")
      writeZip(apk, "AndroidManifest.xml" to "manifest-v1".toByteArray(), "classes.dex" to "dex-AAAA".toByteArray())
      val first = SystemUiDexKitSession.apkSourceFingerprint(apk.path)

      writeZip(apk, "AndroidManifest.xml" to "manifest-v1".toByteArray(), "classes.dex" to "dex-BBBB".toByteArray())
      val second = SystemUiDexKitSession.apkSourceFingerprint(apk.path)

      assertNotEquals(first, second)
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
