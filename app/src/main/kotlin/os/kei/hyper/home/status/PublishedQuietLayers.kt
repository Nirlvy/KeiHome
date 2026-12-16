package os.kei.hyper.home.status

import os.kei.hyper.home.iconpack.BoundedPackXml
import os.kei.hyper.home.iconpack.IconPackException
import os.kei.hyper.home.iconpack.IconPackLimits
import os.kei.hyper.home.iconpack.NativeDayNightIcon
import os.kei.hyper.home.iconpack.NativeLayerConfig

/** Home can resolve an empty quiet image while ThemePackage asynchronously reopens.
 * Load the identical static plate with the other layers from the MAML archive instead. */
internal object PublishedQuietLayers {
  private const val MAX_PNG = 4 * 1024 * 1024
  private val limits = IconPackLimits(maxXmlBytes = 64 * 1024, maxMappings = 256)
  private val path = Regex("(?:nightmode/)?layer_animating_icons/[^/]+/config[.]xml")

  fun prepare(overlay: HandoffArchiveOverlay, check: () -> Unit) {
    val configs = overlay.paths().filter(path::matches)
    for (config in configs) {
      check()
      val base = config.removeSuffix("config.xml")
      val quiet = base + "0/quiet/quietImage.png"
      if (!overlay.contains(quiet)) continue
      val bytes = overlay.read(config, limits.maxXmlBytes, check) ?: continue
      val replacement = try {
        promote(bytes, (0 until NativeLayerConfig.MAX_LAYERS).mapNotNull {
          if (overlay.contains("$base$it/fancy/manifest.xml") ||
            overlay.contains("$base$it/quiet/quietImage.png")) it.toString() else null
        }.toSet())
      } catch (_: IconPackException) { null } ?: continue
      val fancy = base + "0/fancy/"
      val manifest = fancy + "manifest.xml"
      val existing = overlay.contains(manifest)
      val image = if (existing) {
        val original = overlay.read(manifest, limits.maxXmlBytes, check) ?: continue
        try { simplePlate(original) } catch (_: IconPackException) { null } ?: continue
      } else null
      val source = overlay.read(quiet, MAX_PNG, check) ?: continue
      val size = try { NativeDayNightIcon.pngSize(source) } catch (_: IllegalArgumentException) { continue }
      // Reuse an identical plate without copying another PNG. Never enable arbitrary
      // dormant MAML, or substitute a different authored background for quiet art.
      val file = if (image != null && source.contentEquals(overlay.read(fancy + image, MAX_PNG, check))) {
        image
      } else {
        val dest = fancy + "keihome_plate.png"
        if (overlay.contains(dest) || !overlay.putAlias(dest, quiet, MAX_PNG, check)) continue
        "keihome_plate.png"
      }
      overlay.putInMemory(manifest, plate(size, file))
      overlay.putInMemory(config, replacement)
    }
  }

  internal fun promote(bytes: ByteArray, directories: Set<String>): ByteArray? {
    val layers = NativeLayerConfig.parse(bytes, limits, availableLayers = directories)
    if (layers.layers.first() != "0" || "0" !in layers.quietOnly) return null
    val values = linkedMapOf<String, String>()
    BoundedPackXml.read(bytes, limits, start = { _, attrs, depth ->
      if (depth == 3) values[attrs.getValue("name")] = attrs.getValue("value")
    })
    layers.layers.forEachIndexed { index, name -> values.putIfAbsent("layer$index", name) }
    if ("use_quiet_when_anim_layer0" in values || "use_fancy_when_static_layer0" in values) return null
    values["layer_only_quiet0"] = "false"
    values["layer_only_fancy0"] = "true"
    return buildString {
      append("<Config><Variables>")
      for ((name, value) in values) {
        append("""<Variable name="$name" value="$value" type="string"/>""")
      }
      append("</Variables></Config>")
    }.toByteArray()
  }

  private fun simplePlate(xml: ByteArray): String? {
    var image: String? = null
    var images = 0
    var simple = true
    BoundedPackXml.read(xml, limits, start = { tag, attrs, depth ->
      if (depth == 2) image = attrs["src"]
      simple = simple && when (depth) {
        1 -> tag == "Icon" && attrs["frameRate"] == "0" &&
          attrs.keys.all { it in setOf("version", "width", "height", "screenWidth", "frameRate") }
        2 -> tag == "Image" && ++images == 1 &&
          attrs["src"] in setOf("quietImage.png", "bg.png") &&
          attrs.keys.all { it in setOf("src", "x", "y", "align", "alignV") }
        else -> false
      }
    })
    return image.takeIf { simple && images == 1 }
  }

  // Home subscribes a zero-rate Icon to minute changes unless explicitly disabled.
  // Only this generated single PNG is constant. Leave every foreground untouched.
  private fun plate(size: Int, file: String) = """<Icon version="1" width="$size" height="$size" frameRate="0" useVariableUpdater="none"><Image src="$file" x="0" y="0" w="$size" h="$size"/></Icon>""".toByteArray()
}
