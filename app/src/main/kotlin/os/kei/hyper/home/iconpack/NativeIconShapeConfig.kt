package os.kei.hyper.home.iconpack

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/** Fill absent framework contracts; authored values, including explicit false, win. */
internal object NativeIconShapeConfig {
  const val PATH = "transform_config.xml"
  const val MAX_BYTES = 16 * 1024
  private const val LAYERS = "SupportLayerIcon"
  private const val MASK = "ConfigIconMask"
  private const val DYNAMIC = "UseDynamicIcon"
  private val legacyAsset = Regex(
    "(?:nightmode/)?(?:res/drawable(?:-[A-Za-z0-9]+)*/)?icon_(?:mask|pattern|border|background)(?:\\.9)?\\.png")

  fun isLegacyStyleAsset(name: String): Boolean = name.contains("icon_") && legacyAsset.matches(name)

  // Some MTZ builders include fallback style PNGs alongside native adaptive pairs.
  // Require a real pair and an unambiguous full-mask program before ignoring those PNGs.
  private val background = Regex("(?:nightmode/)?res/drawable(?:-[A-Za-z0-9]+)*/[^/]+/0[.]png")

  fun usesLegacyStyle(paths: Set<String>, config: ByteArray?): Boolean =
    usesLegacyStyle(config, { paths.asSequence() }, paths::contains)

  private inline fun usesLegacyStyle(
    config: ByteArray?,
    names: () -> Sequence<String>,
    contains: (String) -> Boolean,
  ): Boolean {
    if (!names().any(::isLegacyStyleAsset)) return false
    if (fullMask(config, simpleOnly = true) == null) return true
    return names().none { background.matches(it) && contains(it.dropLast(5) + "1.png") }
  }

  data class Source(val bytes: ByteArray?, val legacy: Boolean)

  fun source(zip: ZipFile): Source {
    // Only an absent entry may trigger automatic completion. Keep unreadable XML distinct.
    val bytes = zip.getEntry(PATH)?.let { entry ->
      if (entry.isDirectory || entry.size !in 1..MAX_BYTES.toLong()) byteArrayOf()
      else zip.getInputStream(entry).use { it.readNBytes(MAX_BYTES + 1) }
        .takeIf { it.size.toLong() == entry.size } ?: byteArrayOf()
    }
    val legacy = usesLegacyStyle(bytes,
      { zip.entries().asSequence().filterNot { it.isDirectory }.map { it.name } },
      { zip.getEntry(it)?.isDirectory == false })
    return Source(bytes, legacy)
  }

  /** Fix known upstream `UseDynamicIcon="fales"` typo without adding missing contracts. */
  fun normalizeMisspelledDynamic(original: ByteArray?): ByteArray? {
    if (original == null) return null
    return try {
      var misspelledFalse = false
      BoundedPackXml.read(original, IconPackLimits(maxXmlBytes = MAX_BYTES, maxMappings = 256),
        start = { name, attrs, depth ->
          if (depth == 1) require(name == "IconTransform")
          if (depth == 2 && name == "Config" && attrs["name"] == DYNAMIC && attrs["value"] == "fales") {
            misspelledFalse = true
          }
        })
      if (!misspelledFalse) return original
      val document = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
      }.newDocumentBuilder().parse(ByteArrayInputStream(original))
      val root = document.documentElement
      require(root.nodeName == "IconTransform" && root.namespaceURI.isNullOrEmpty())
      val configs = root.getElementsByTagName("Config")
      for (i in 0 until configs.length) {
        val element = configs.item(i) as org.w3c.dom.Element
        if (element.getAttribute("name") == DYNAMIC && element.getAttribute("value") == "fales") {
          element.setAttribute("value", "false")
        }
      }
      ByteArrayOutputStream().also { out ->
        TransformerFactory.newInstance().newTransformer().apply {
          setOutputProperty(OutputKeys.ENCODING, "UTF-8")
          setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no")
        }.transform(DOMSource(document), StreamResult(out))
      }.toByteArray().also { require(it.size <= MAX_BYTES) }
    } catch (_: Exception) {
      original
    }
  }

  fun complete(original: ByteArray?, systemMask: String, customMask: String? = null): ByteArray? {
    require(systemMask.length in 1..4096)
    customMask?.let { generated(it) }
    if (original == null) return generated(customMask ?: systemMask)
    return try {
      val names = linkedSetOf<String>()
      var authoredTransform = false
      var misspelledFalse = false
      BoundedPackXml.read(original, IconPackLimits(maxXmlBytes = MAX_BYTES, maxMappings = 256),
        start = { name, attrs, depth ->
          if (depth == 1) {
            require(name == "IconTransform")
            if (attrs.isNotEmpty()) authoredTransform = true
          }
          if (depth == 2 && name == "Config") {
            if (attrs["name"] == DYNAMIC && attrs["value"] == "fales") misspelledFalse = true
            attrs["name"]?.let { require(names.add(it)) { "Ambiguous icon configuration" } }
            if (attrs.keys != setOf("name", "value") || attrs["name"] !in setOf(LAYERS, DYNAMIC, MASK)) {
              authoredTransform = true
            }
          } else if (depth > 1) {
            authoredTransform = true
          }
        })
      // Full-mask mode bypasses the legacy matrix/filter compositor, so never opt an
      // authored transform program into that path merely because its mask is absent.
      if (authoredTransform) return original
      if (LAYERS in names && MASK in names && DYNAMIC in names && customMask == null &&
        !misspelledFalse) return original
      val document = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
      }.newDocumentBuilder().parse(ByteArrayInputStream(original))
      val root = document.documentElement
      require(root.nodeName == "IconTransform" && root.namespaceURI.isNullOrEmpty())
      if (misspelledFalse) {
        val configs = root.getElementsByTagName("Config")
        for (i in 0 until configs.length) {
          val element = configs.item(i) as org.w3c.dom.Element
          if (element.getAttribute("name") == DYNAMIC && element.getAttribute("value") == "fales")
            element.setAttribute("value", "false")
        }
      }
      if (customMask != null && MASK in names) {
        val configs = root.getElementsByTagName("Config")
        for (i in 0 until configs.length) {
          val element = configs.item(i) as org.w3c.dom.Element
          if (element.getAttribute("name") == MASK) element.setAttribute("value", customMask)
        }
      }
      for ((name, value) in listOf(LAYERS to "true", DYNAMIC to "true", MASK to (customMask ?: systemMask))) {
        if (name !in names) root.appendChild(document.createElement("Config").apply {
          setAttribute("name", name); setAttribute("value", value)
        })
      }
      ByteArrayOutputStream().also { out ->
        TransformerFactory.newInstance().newTransformer().apply {
          setOutputProperty(OutputKeys.ENCODING, "UTF-8")
          setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no")
        }.transform(DOMSource(document), StreamResult(out))
      }.toByteArray().also { require(it.size <= MAX_BYTES) }
    } catch (_: Exception) {
      // Unknown, oversized or malformed authored programs stay byte-for-byte intact.
      original
    }
  }

  /** Only full-mask mode can be reproduced by the shared bitmap preview compositor. */
  fun fullMask(bytes: ByteArray?): String? = fullMask(bytes, simpleOnly = false)

  private fun fullMask(bytes: ByteArray?, simpleOnly: Boolean): String? = try {
    if (bytes == null) null else {
      val values = linkedMapOf<String, String>()
      BoundedPackXml.read(bytes, IconPackLimits(maxXmlBytes = MAX_BYTES, maxMappings = 256),
        start = { name, attrs, depth ->
          if (depth == 1) require(name == "IconTransform" && (!simpleOnly || attrs.isEmpty()))
          else if (simpleOnly) {
            require(depth == 2 && name == "Config" && attrs.keys == setOf("name", "value"))
            require(attrs["name"] in setOf(LAYERS, MASK, DYNAMIC))
          }
          if (name == "Config" && (simpleOnly || attrs["name"] in setOf(LAYERS, MASK))) {
            require(depth == 2 && values.put(requireNotNull(attrs["name"]),
              requireNotNull(attrs["value"])) == null)
          }
        })
      values[MASK]?.takeIf { values[LAYERS] == "true" && it.isNotBlank() }
    }
  } catch (_: Exception) { null }

  fun generated(mask: String): ByteArray {
    require(mask.length in 1..4096 && mask.all {
      it.isDigit() || it in "MmZzLlHhVvCcSsQqTtAaEe.,+- \t\r\n"
    })
    return ("<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
      "<IconTransform><Config name=\"$LAYERS\" value=\"true\"/>" +
      "<Config name=\"$DYNAMIC\" value=\"true\"/>" +
      "<Config name=\"$MASK\" value=\"$mask\"/></IconTransform>").toByteArray(Charsets.UTF_8)
  }

  /** Converted imports may carry only this fixed stock contract, never arbitrary XML. */
  fun validateGenerated(bytes: ByteArray) {
    val values = linkedMapOf<String, String>()
    BoundedPackXml.read(bytes, IconPackLimits(maxXmlBytes = MAX_BYTES, maxMappings = 4),
      start = { name, attrs, depth ->
        if (depth == 1) require(name == "IconTransform" && attrs.isEmpty())
        else {
          require(depth == 2 && name == "Config" && attrs.keys == setOf("name", "value"))
          require(values.put(requireNotNull(attrs["name"]), requireNotNull(attrs["value"])) == null)
        }
      })
    require(values.keys == setOf(LAYERS, DYNAMIC, MASK) && values[LAYERS] == "true" && values[DYNAMIC] == "true")
    require(generated(requireNotNull(values[MASK])).contentEquals(bytes))
  }
}
