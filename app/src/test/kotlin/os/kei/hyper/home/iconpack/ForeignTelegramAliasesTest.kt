package os.kei.hyper.home.iconpack

import java.nio.ByteBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForeignTelegramAliasesTest {
  private val launcher = "org.telegram.ui.LaunchActivity"
  private val target = IconPackComponent("example.telegram", launcher)
  private val exact = "${target.packageName}#$launcher"
  private val foreignPath = "layer_animating_icons/$launcher/config.xml"

  @Test fun suppliesBothModesForTheExactForeignComponent() {
    val light = png(1)
    val dark = png(2)
    val result = ForeignTelegramAliases.build(sequenceOf(foreignPath),
      listOf(target, target, IconPackComponent("org.telegram.messenger", launcher)), check = {},
      read = { error("Foreign artwork must never be copied") }) { component, night ->
      assertEquals(target, component)
      if (night) dark else light
    }
    assertEquals(setOf(exact, target.packageName), result.shieldedOriginalNames)
    val additions = result.resources
    assertTrue(additions.keys.all { CustomIconResources.owner(it) in setOf(exact, target.packageName) })
    assertArrayEquals(light, additions.getValue("res/drawable-xxhdpi/$exact.png"))
    assertArrayEquals(dark, additions.getValue("nightmode/res/drawable-xxhdpi/$exact.png"))
    assertTrue(additions.keys.none { it.removePrefix("nightmode/").startsWith("layer_animating_icons/") })
    assertArrayEquals(light, additions.getValue("fancy_icons/${target.packageName}/day.png"))
    assertArrayEquals(dark, additions.getValue("fancy_icons/${target.packageName}/night.png"))
  }

  @Test fun preservesAnAuthoredPackageClosureAndAnExistingExactMapping() {
    val packageRoot = "layer_animating_icons/${target.packageName}"
    val program = "<Icon src=\"$packageRoot/icon.png\"/>".toByteArray()
    val paths = sequenceOf(foreignPath, "$packageRoot/config.xml")
    val additions = ForeignTelegramAliases.build(paths, listOf(target), check = {}, read = { path ->
      assertEquals("$packageRoot/config.xml", path)
      program
    }) { _, _ -> error("Use authored artwork") }.resources
    assertEquals(setOf("layer_animating_icons/$exact/config.xml"), additions.keys)
    assertEquals("<Icon src=\"layer_animating_icons/$exact/icon.png\"/>", additions.values.single().decodeToString())
    assertTrue(ForeignTelegramAliases.build(paths + "res/drawable/$exact.png", listOf(target), check = {},
      read = { error("Keep exact artwork") }) { _, _ -> error("Keep exact artwork") }.resources.isEmpty())
  }

  @Test fun convertedArchivesReceiveTheClosedSelectorSupportedByLocalValidation() {
    val image = png(1)
    val additions = ForeignTelegramAliases.build(emptySequence(), listOf(target), check = {},
      read = { error("No authored resources") }) { _, _ -> image }.resources
    assertEquals(setOf(
      "res/drawable-xxhdpi/$exact.png",
      "nightmode/res/drawable-xxhdpi/$exact.png",
      "res/drawable-xxhdpi/${target.packageName}.png",
      "nightmode/res/drawable-xxhdpi/${target.packageName}.png",
      "fancy_icons/${target.packageName}/manifest.xml",
      "fancy_icons/${target.packageName}/day.png",
    ), additions.keys)
  }

  @Test fun shieldsMultiActivityForeignForkAndRecordsProvenance() {
    val first = IconPackComponent("xyz.nextalone.nnngram", "org.telegram.messenger.DefaultIcon")
    val second = IconPackComponent("xyz.nextalone.nnngram", "org.telegram.messenger.AquaIcon")
    val image = png(3)
    val result = ForeignTelegramAliases.build(
      paths = sequenceOf("fancy_icons/org.telegram.messenger.DefaultIcon/manifest.xml"),
      targets = listOf(first, second),
      check = {},
      read = { error("Foreign artwork must never be copied") },
      original = { _, _ -> image },
    )
    val firstExact = "${first.packageName}#org.telegram.messenger.DefaultIcon"
    assertTrue("Multi-activity fork needs an exact MAML descriptor",
      "fancy_icons/$firstExact/manifest.xml" in result.resources)
    assertTrue(firstExact in result.shieldedOriginalNames)
    assertTrue(result.shieldedAuthoredNames.isEmpty())
  }

  @Test fun shieldsOfficialBetaAndDoesNotOverwriteAuthoredLayeredIcons() {
    val beta = IconPackComponent("org.telegram.messenger.beta", "org.telegram.messenger.DefaultIcon")
    val betaFlat = png(4)
    val betaResult = ForeignTelegramAliases.build(
      paths = sequenceOf(
        "fancy_icons/org.telegram.messenger.DefaultIcon/manifest.xml",
        "res/drawable-xxhdpi/org.telegram.messenger.beta.png",
      ),
      targets = listOf(beta),
      check = {},
      read = { betaFlat },
      original = { _, _ -> error("Authored beta artwork must be used") },
    )
    assertTrue("fancy_icons/org.telegram.messenger.beta/manifest.xml" in betaResult.resources)
    assertTrue("org.telegram.messenger.beta" in betaResult.shieldedAuthoredNames)
    assertTrue(betaResult.shieldedOriginalNames.isEmpty())

    // Layered static 0.png/1.png must not be overwritten with APK original.
    val layered = ForeignTelegramAliases.build(
      paths = sequenceOf(
        "fancy_icons/org.telegram.messenger.DefaultIcon/manifest.xml",
        "res/drawable-xxhdpi/xyz.nextalone.nnngram/0.png",
        "res/drawable-xxhdpi/xyz.nextalone.nnngram/1.png",
      ),
      targets = listOf(IconPackComponent("xyz.nextalone.nnngram", "org.telegram.messenger.DefaultIcon")),
      check = {},
      read = { png(5) },
      original = { _, _ -> error("Authored layered static icon must not fall back to APK original") },
    )
    assertTrue("res/drawable-xxhdpi/xyz.nextalone.nnngram#org.telegram.messenger.DefaultIcon/0.png" in layered.resources)
    assertTrue(layered.shieldedOriginalNames.isEmpty())
  }

  @Test fun prefersXxhdpiAndKeepsExactProgramFlatBytesInSync() {
    val first = IconPackComponent("com.fork.multi", "org.telegram.messenger.DefaultIcon")
    val second = IconPackComponent("com.fork.multi", "com.fork.multi.AltActivity")
    val exact = "${first.packageName}#org.telegram.messenger.DefaultIcon"
    val xxxhdpi = png(7)
    val xxhdpi = png(8)
    val nightBadSize = ByteBuffer.allocate(33)
      .putLong(0x89504e470d0a1a0aUL.toLong()).putInt(13).putInt(0x49484452)
      .putInt(32).putInt(32).put(9).array()
    val files = mapOf(
      "res/drawable-xxxhdpi/$exact.png" to xxxhdpi,
      "res/drawable-xxhdpi/$exact.png" to xxhdpi,
      "nightmode/res/drawable-xxhdpi/$exact.png" to nightBadSize,
    )
    val result = ForeignTelegramAliases.build(
      paths = (sequenceOf("fancy_icons/org.telegram.messenger.DefaultIcon/manifest.xml") + files.keys.asSequence()),
      targets = listOf(first, second),
      check = {},
      read = { files.getValue(it) },
      original = { _, _ -> error("Authored flat PNG must be used") },
    )
    assertArrayEquals(xxhdpi, result.resources.getValue("fancy_icons/$exact/day.png"))
    assertArrayEquals(xxhdpi, result.resources.getValue("res/drawable-xxhdpi/$exact.png"))
    assertArrayEquals(xxhdpi, result.resources.getValue("nightmode/res/drawable-xxhdpi/$exact.png"))
  }

  private fun png(marker: Byte): ByteArray = ByteBuffer.allocate(33)
    .putLong(0x89504e470d0a1a0aUL.toLong()).putInt(13).putInt(0x49484452)
    .putInt(64).putInt(64).put(marker).array()
}
