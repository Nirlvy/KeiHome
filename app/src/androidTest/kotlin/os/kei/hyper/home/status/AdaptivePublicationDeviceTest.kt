package os.kei.hyper.home.status

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Process
import android.os.SystemClock
import android.os.UserManager
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeNotNull
import org.junit.Test
import os.kei.hyper.home.data.*
import os.kei.hyper.home.iconpack.*

/** Never import the MTZ or edit the user's selection store. */
class AdaptivePublicationDeviceTest {
  @Test fun resourceKeyTracksTheQualifiersUsedToRenderAppIcons() {
    val original = Configuration(InstrumentationRegistry.getInstrumentation().targetContext.resources.configuration).apply {
      setLocale(Locale.US)
      uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
    }
    val key = adaptiveResourceKey(original)
    fun changed(edit: Configuration.() -> Unit) = adaptiveResourceKey(Configuration(original).apply(edit))
    assertEquals(key, changed {})
    assertNotEquals(key, changed { setLocale(Locale.JAPAN) })
    assertNotEquals(key, changed { densityDpi += 80 })
    assertNotEquals(key, changed {
      uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
    })
    assertEquals(key, adaptiveResourceKey(original))
  }

  @Test fun repeatedEditMatchesIndependentFullPublication() {
    val source = InstrumentationRegistry.getArguments().getString("adaptiveSource")
    assumeNotNull(source)
    val app = InstrumentationRegistry.getInstrumentation().targetContext
    val root = Files.createTempDirectory(app.cacheDir.toPath(), "adaptive-comparison").toFile()
    val prefName = root.name
    val isolated = object : ContextWrapper(app) {
      override fun getCacheDir() = root
      override fun getFilesDir() = root
      override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        super.getSharedPreferences(if (name == "custom_icons_v1") prefName else name, mode)
    }
    val original = CustomIconStore.selections(app)
    val originalPreserved = PreservedIcons.snapshot(app)
    val previews = IconPackPreviewRepository(app)
    try {
      runBlocking {
        val repository = IconPackRepository(app)
        val pack = repository.listImported().packs.single {
          (it.source as? IconPackSource.Imported)?.record?.nativeIconsSha256 == source
        }
        val prefs = AppPreferences.get(app).state.value
        val user = requireNotNull(app.getSystemService(UserManager::class.java))
          .getSerialNumberForUser(Process.myUserHandle())
        val other = InstrumentationRegistry.getArguments().getString("secondAdaptivePackage")
        val keep = InstrumentationRegistry.getArguments().getString("preservePackage")
        val preserved = keep?.let {
          require(PreservedIcons.isValidPackageName(it) && it != other && it != app.packageName)
          originalPreserved + it
        }
        val excluded = keep?.let { PreservedIconResources.fromInstalled(app, setOf(it), iconPackTargets(app)) {} }
        val renderer = IconPreviewRepository(app)
        suspend fun edit(percent: Int, pkg: String = app.packageName) {
          val target = InstalledIconCapability("Sample", pkg, user, true,
            IconCapabilityStatus.UNKNOWN, IconCapabilityStatus.UNKNOWN)
          val edit = AdaptiveEdit(AdaptiveShape.CIRCLE, percent)
          val preview = requireNotNull(renderer.edited(target, edit))
          CustomIconStore.editAdaptive(isolated, pkg, "Sample", "Preview",
            CustomIconStore.selections(isolated).singleOrNull { it.packageName == pkg }, edit,
            adaptiveEditResources(requireNotNull(preview.light), requireNotNull(preview.dark)))
        }
        suspend fun publish(hit: Boolean): Map<String, String> {
          val start = SystemClock.elapsedRealtime()
          val handoff = IconPackHandoffs.prepare(
            isolated, repository, previews, pack, iconPackTargets(app), prefs.iconPackAppearance,
            systemFallback = prefs.nativeSystemIconFallback,
            systemAppNameMatching = prefs.systemAppNameMatching,
            colorOsForOtherPacks = prefs.colorOsForOtherPacks,
            installedOnly = prefs.installedIconsOnly,
            iconMaskMode = prefs.iconMaskMode, recommendedMappings = prefs.recommendedIconMappings,
            monetUnadaptedIcons = prefs.monetUnadaptedIcons,
            monetFullBleedIconPadding = prefs.monetFullBleedIconPadding,
            darkIconDimming = prefs.darkIconDimmingConfig, dynamicIconIdleRate = prefs.dynamicIconIdleRate,
            preservedPackages = preserved,
          )
          val elapsed = SystemClock.elapsedRealtime() - start
          assertEquals("Adaptive archive reuse", hit, handoff.singleEditReused)
          val icons = File(root, "comparison.zip")
          ZipFile(handoff.file).use { mtz ->
            mtz.getInputStream(mtz.getEntry("icons")).use { input ->
              icons.outputStream().use { input.copyTo(it) }
            }
          }
          assertTrue(handoff.file.delete())
          val entries = ZipFile(icons).use { zip ->
            if (preserved != null) {
              val manifest = zip.getInputStream(zip.getEntry(IconGenerationManifest.PATH)).use {
                IconGenerationManifest.decode(it.readBytes())
              }
              assertEquals(preserved - CustomIconStore.selections(isolated).map { it.packageName }.toSet(),
                manifest.preservedIconPackages)
            }
            val digests = mutableMapOf<String, String>()
            val hash = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(65536)
            for (entry in zip.entries()) {
              assertFalse(entry.name, excluded?.containsPath(entry.name) == true)
              zip.getInputStream(entry).use { stream ->
                while (true) {
                  val count = stream.read(buffer)
                  if (count == -1) break
                  hash.update(buffer, 0, count)
                }
              }
              assertNull(digests.put(entry.name, hash.digest().toHexString()))
            }
            digests
          }
          android.util.Log.i("KeiHomeAdaptiveTest", "hit=$hit elapsedMs=$elapsed entries=${entries.size} " +
            "installedOnly=${prefs.installedIconsOnly} extras=${prefs.extraIconPackages.size} " +
            "dimming=${prefs.darkIconDimmingConfig} preserved=$keep")
          return entries
        }
        suspend fun compareFull(candidate: Map<String, String>) {
          assertTrue(File(root, "adaptive-base.zip").delete())
          val reference = publish(false)
          assertEquals(reference.keys, candidate.keys)
          for ((name, digest) in reference) assertEquals(name, digest, candidate[name])
        }
        edit(79)
        if (other != null) {
          require(other != app.packageName)
          edit(85, other)
        }
        val first = publish(false)
        edit(108)
        val second = publish(true)
        assertNotEquals(first["res/drawable-xxhdpi/${app.packageName}.png"],
          second["res/drawable-xxhdpi/${app.packageName}.png"])
        if (other == null) compareFull(second) else {
          edit(102, other)
          val third = publish(true)
          assertEquals(second["res/drawable-xxhdpi/${app.packageName}.png"],
            third["res/drawable-xxhdpi/${app.packageName}.png"])
          assertNotEquals(second["res/drawable-xxhdpi/$other.png"], third["res/drawable-xxhdpi/$other.png"])
          compareFull(third)
          edit(79)
          edit(85, other)
          val restored = publish(false)
          for ((name, digest) in first) assertEquals(name, digest, restored[name])
        }
      }
    } finally {
      previews.clear()
      app.deleteSharedPreferences(prefName)
      root.deleteRecursively()
      assertEquals(original, CustomIconStore.selections(app))
      assertEquals(originalPreserved, PreservedIcons.snapshot(app))
    }
  }
}
