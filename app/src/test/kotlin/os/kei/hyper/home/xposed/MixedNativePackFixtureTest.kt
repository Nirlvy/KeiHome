package os.kei.hyper.home.xposed

import java.io.File
import java.util.zip.ZipFile
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import os.kei.hyper.home.iconpack.IconMaskPolicy
import os.kei.hyper.home.iconpack.IconPackArchive
import os.kei.hyper.home.iconpack.IconPackArtwork
import os.kei.hyper.home.iconpack.IconPackFormat
import os.kei.hyper.home.iconpack.IconPackStore
import os.kei.hyper.home.iconpack.IconPackValidationCache
import os.kei.hyper.home.iconpack.NativeIconShapeConfig

class MixedNativePackFixtureTest {
  @get:Rule val temp = TemporaryFolder()

  @Test fun importsOriginalMtzAndNestedModule() {
    val path = System.getenv("KEIHOME_MIXED_LAYER_MTZ")
    assumeTrue("PerfectIconsPacker 20261210-204122 fixture required", !path.isNullOrBlank())
    val mtz = File(requireNotNull(path))
    val store = IconPackStore(temp.newFolder())
    val nested = requireNotNull(mtz.inputStream().use { store.import(it, mtz.name).record.iconsFile })
    for ((file, format) in listOf(mtz to IconPackFormat.MIUI_MTZ, nested to IconPackFormat.MIUI_ICONS)) {
      val index = IconPackArchive().inspect(file, File(temp.root, "inner"))
      assertEquals(format, index.format)
      assertEquals(2480, index.entries.size)
      assertEquals(2479, index.entries.count { (it.light as? IconPackArtwork.Archive)?.nativeLayers == true })
      val pack = file.inputStream().use { store.import(it, file.name).record }
      val receipts = temp.newFolder()
      val cold = IconPackValidationCache(receipts).inspect(pack, 37)
      val warm = IconPackValidationCache(receipts).inspect(pack, 37)
      assertTrue(warm.reusedValidation)
      assertTrue(requireNotNull(cold.index.nativeRenderRevision).split(":").contains("mixed-layer-mask-1"))
      assertEquals(cold.index.nativeRenderRevision, warm.index.nativeRenderRevision)
      val icons = pack.iconsFile ?: pack.originalFile
      LocalNativeIconValidator.validate(icons)
      ZipFile(icons).use { zip ->
        val shape = NativeIconShapeConfig.source(zip)
        assertFalse(shape.legacy)
        val names = zip.entries().asSequence().map { it.name }.toSet()
        assertFalse(NativeIconShapeConfig.usesLegacyStyle(names, shape.bytes))
        val mask = requireNotNull(NativeIconShapeConfig.fullMask(shape.bytes))
        assertTrue(mask.startsWith("M 0 42.7"))
        assertSame(shape.bytes, IconMaskPolicy.original().complete(shape.bytes))
        assertArrayEquals(shape.bytes, IconMaskPolicy(true).complete(shape.bytes))
      }
    }
  }
}
