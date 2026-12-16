package os.kei.hyper.home.status

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import os.kei.hyper.home.iconpack.*
import os.kei.hyper.home.xposed.LocalNativeIconValidator

class PublishedQuietLayersTest {
  @get:Rule val temp = TemporaryFolder()

  @Test fun changesOnlyAnExplicitQuietBase() {
    val variables = mapOf("layer0" to "0", "layer1" to "1", "layer_only_quiet0" to "true",
      "layer_only_fancy1" to "true", "fancy_work" to "true")
    fun promote(v: Map<String, String>): ByteArray? {
      val tags = v.entries.joinToString("") { """<Variable name="${it.key}" value="${it.value}"/>""" }
      return PublishedQuietLayers.promote("<Config><Variables>$tags</Variables></Config>".toByteArray(),
        setOf("0", "1"))
    }
    val result = NativeLayerConfig.parse(requireNotNull(promote(variables)), IconPackLimits())
    assertEquals(setOf("0", "1"), result.fancyOnly)
    assertTrue(result.quietOnly.isEmpty())
    assertNull(promote(variables - "layer_only_quiet0"))
    assertNull(promote(variables + ("use_quiet_when_anim_layer0" to "true")))
    assertNull(promote(variables + ("layer0" to "background")))
  }

  @Test fun onlyGeneratedPlateOptsOutOfMinuteUpdates() {
    val archive = temp.newFile("layers.zip")
    val base = "layer_animating_icons/example/"
    val png = java.util.Base64.getDecoder().decode(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")
    ZipOutputStream(archive.outputStream()).use { zip ->
      fun entry(name: String, data: ByteArray) {
        zip.putNextEntry(ZipEntry(base + name))
        zip.write(data)
        zip.closeEntry()
      }
      entry("config.xml", """<Config><Variables><Variable name="layer0" value="0"/>
        <Variable name="layer1" value="1"/><Variable name="layer_only_quiet0" value="true"/>
        </Variables></Config>""".toByteArray())
      entry("0/quiet/quietImage.png", png)
      entry("1/fancy/manifest.xml", """<Icon frameRate="0" useVariableUpdater="DateTime.Minute"/>""".toByteArray())
    }
    ZipFile(archive).use { zip ->
      SpoolIconEntries.open(temp.root).use { spool ->
        val overlay = HandoffArchiveOverlay(zip, spool)
        PublishedQuietLayers.prepare(overlay) {}
        assertEquals(setOf(base + "config.xml", base + "0/fancy/manifest.xml"), overlay.inMemory.keys)
        val plate = overlay.inMemory.getValue(base + "0/fancy/manifest.xml").decodeToString()
        assertTrue(plate.contains("""useVariableUpdater="none""""))
      }
    }
  }

  @Test fun publishedHyperKeepsQuietPngAndAnimatedForeground() {
    val path = System.getenv("KEIHOME_TEST_QUIET_HYPER")
    assumeTrue("Original pandora Hyper dark variant", !path.isNullOrBlank())
    val file = File(requireNotNull(path))
    val output = File(temp.root, "icons")
    ZipFile(file).use { zip ->
      SpoolIconEntries.open(temp.root).use { spool ->
        val overlay = HandoffArchiveOverlay(zip, spool)
        PublishedQuietLayers.prepare(overlay) {}
        RawIconArchive.write(file, output, replacements = overlay.inMemory,
          maxOutputBytes = 256L * 1024 * 1024, rawAliases = overlay.rawAliases, spooled = spool)
      }
      LocalNativeIconValidator.validate(output)
      ZipFile(output).use { out ->
        fun ZipFile.data(p: String) = getInputStream(requireNotNull(getEntry(p))).use { it.readBytes() }
        val paths = out.entries().asSequence().map { it.name }.toSet()
        val promoted = paths.filter { p ->
          p.endsWith("/config.xml") && !zip.data(p).contentEquals(out.data(p))
        }
        assertEquals(49, promoted.size)
        for (owner in listOf("com.miui.gallery.MainActivity", "com.android.mms.ui.MmsTabActivity",
          "com.miui.weather2.ActivityWeatherMain", "com.android.deskclock.DeskClockTabActivity",
          "com.android.camera.Camera", "com.android.vending.AssetBrowserActivity", "org.telegram.messenger.beta")) {
          assertTrue(owner, "layer_animating_icons/$owner/config.xml" in promoted)
        }
        val images = mutableSetOf<String>()
        for (name in promoted) {
          val root = name.removeSuffix("config.xml")
          val config = NativeLayerConfig.parse(out.data(root + "config.xml"), IconPackLimits(),
            availableLayers = NativeLayerConfig.availableLayerDirectories(root, paths))
          assertTrue(name, "0" in config.fancyOnly)
          val xml = out.data(root + "0/fancy/manifest.xml").decodeToString()
          assertTrue(name, xml.contains("""frameRate="0" useVariableUpdater="none""""))
          val image = xml.substringAfter("src=\"").substringBefore('"')
          images += image
          assertArrayEquals(zip.data(root + "0/quiet/quietImage.png"), out.data(root + "0/fancy/" + image))
        }
        assertEquals(setOf("quietImage.png", "bg.png", "keihome_plate.png"), images)
        val rewritten = promoted.toSet() + promoted.map { it.removeSuffix("config.xml") + "0/fancy/manifest.xml" }
        for (entry in zip.entries().asSequence().filter { !it.isDirectory }) {
          val p = entry.name
          if (p !in rewritten) {
            assertArrayEquals(p, zip.data(p), out.data(p))
          }
        }
      }
      System.getenv("KEIHOME_TEST_PLATE_OUTPUT")?.takeIf { it.isNotBlank() }?.let {
        output.copyTo(File(it))
      }
    }
  }
}
