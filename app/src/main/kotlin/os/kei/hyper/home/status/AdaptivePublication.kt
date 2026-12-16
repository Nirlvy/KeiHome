package os.kei.hyper.home.status

import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import os.kei.hyper.home.iconpack.*

/**
 * Reuse only a previously validated local handoff, never an archive read from the live theme.
 * At most one saved edit may change. Each must keep its own aliases. A miss runs the full publisher.
 */
internal class AdaptivePublication(
  private val directory: File,
  sourceKey: String,
  private val edits: List<Edit>,
  private val limits: IconPackLimits,
  private val preserved: PreservedIconResources? = null,
) {
  class Edit(val selection: CustomIconSelection, val replacements: Map<String, ByteArray>) {
    val pkg = selection.packageName
    val names = replacements.keys.mapNotNullTo(linkedSetOf(), NativeArchivePaths::owner)
  }

  private val base = File(directory, "adaptive-base.zip")
  private val receipt = File(directory, "adaptive-base.sha256")
  private val names = edits.flatMapTo(hashSetOf()) { it.names }
  private val digests = edits.associate { it.pkg to it.selection.digest }
  private val independent = edits.isNotEmpty() && digests.size == edits.size &&
    names.size == edits.sumOf { it.names.size } &&
    (preserved == null || names.none { preserved.containsName(it) || preserved.containsName(it.substringAfter('#')) }) &&
    edits.all { edit ->
      edit.pkg in edit.names && AdaptiveEdit.from(edit.selection) != null &&
        edit.replacements.keys.all { NativeArchivePaths.owner(it) != null }
    }
  // A flat union would allow an activity alias to change owners without invalidating the base.
  private val fingerprint = fingerprint(sourceKey, preserved?.aliasIdentity().orEmpty(), edits.sortedBy { it.pkg }.joinToString("\n") {
    it.pkg + ":" + it.names.sorted().joinToString(",")
  })

  private fun ZipFile.read(path: String, limit: Int): ByteArray {
    val entry = requireNotNull(getEntry(path))
    require(entry.size in 1..limit.toLong())
    return getInputStream(entry).use { it.readNBytes(limit + 1) }.also { require(it.size.toLong() == entry.size) }
  }

  fun patch(output: File, check: () -> Unit): Boolean = synchronized(lock) {
    if (!independent) return false
    if (output.absoluteFile == base.absoluteFile || output.exists() && output.length() != 0L) return false
    if (!base.isFile || !receipt.isFile || receipt.length() !in 1..256 ||
      base.length() !in 1..limits.maxInputBytes) return false
    try {
      val fields = receipt.readText().lines()
      if (fields.size != 2 || fields.first() != fingerprint || sha256(base, check) != fields.last()) return false
      val changed = ZipFile(base).use { archive ->
        val generation = IconGenerationManifest.decode(archive.read(IconGenerationManifest.PATH, IconGenerationManifest.MAX_BYTES))
        val provenance = requireNotNull(MappingProvenance.decode(archive.read(MappingProvenance.PATH, MappingProvenance.MAX_BYTES)))
        if (generation.schemaVersion != IconGenerationManifest.CURRENT_SCHEMA || generation.colorOsPackages.isNotEmpty() ||
          generation.preservedIconPackages != preserved?.packages.orEmpty() ||
          provenance.invalidCustomDigests || provenance.shapedNames != names || provenance.customApplied != names || provenance.customDigests.keys != digests.keys ||
          generation.customIconIdentity != CustomIconSnapshot.identityFor(provenance.customDigests) ||
          provenance.dynamicPorted.isNotEmpty()) return false
        val delta = edits.filter { provenance.customDigests[it.pkg] != it.selection.digest }
        if (delta.size > 1) return false
        val edit = delta.singleOrNull()
        val old = hashSetOf<String>()
        if (edit != null || preserved != null) {
          for (entry in archive.entries()) {
            check()
            val owner = NativeArchivePaths.owner(entry.name) ?: continue
            // A foreign alias can require a freshly rendered shield. Defer to the full writer.
            if (preserved?.containsName(owner) == true) return false
            if (edit != null && owner in edit.names) old += entry.name
          }
        }
        if (edit == null) return@use emptyMap<String, ByteArray>()
        if (!independentOwners(edit.pkg, edit.names, provenance)) return false
        if (old != edit.replacements.keys) return false
        edit.replacements + mapOf(
          IconGenerationManifest.PATH to generation.copy(customIconIdentity = CustomIconSnapshot.identityFor(digests)).encode(),
          MappingProvenance.PATH to MappingProvenance.encode(provenance.copy(customDigests = digests)),
        )
      }
      RawIconArchive.write(base, output, replacements = changed, check = check,
        maxOutputBytes = limits.maxInputBytes, limits = limits)
      true
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (_: Exception) {
      if (output.isFile) output.delete()
      false
    }
  }

  /** Retain at most one cache entry. Any interruption leaves a miss, never an unchecked base. */
  fun remember(file: File, digest: String, check: () -> Unit): Unit = synchronized(lock) {
    if (!independent || file.length() !in 1..MAX_CACHE_BYTES || !digest.matches(Regex("[a-f0-9]{64}"))) return
    try {
      ZipFile(file).use { zip ->
        for (edit in edits) for ((path, bytes) in edit.replacements) {
          check()
          if (!zip.read(path, bytes.size).contentEquals(bytes)) return
        }
      }
      if (receipt.exists() && !receipt.delete()) return
      if (!file.renameTo(base)) return
      receipt.writeText("$fingerprint\n$digest")
    } catch (cancelled: CancellationException) {
      throw cancelled
    } catch (_: Exception) {
      // The staged MTZ is already valid. Cache storage is optional.
    }
  }

  companion object {
    private val lock = Any()
    private const val MAX_CACHE_BYTES = 128L * 1024 * 1024

    // Shielding copies a package root to qualified aliases (and vice versa). Reject
    // any such dependency on our edit, but keep other packages' provenance intact.
    internal fun independentOwners(pkg: String, names: Set<String>, snapshot: MappingProvenance.Snapshot): Boolean {
      fun overlaps(owner: String) = owner in names || owner.substringBefore('#') == pkg ||
        owner.substringAfter('#') in names
      return pkg in names && snapshot.shieldedOriginal.none(::overlaps) &&
        snapshot.shieldedAuthored.none(::overlaps) && snapshot.extraApplied.none(::overlaps) &&
        snapshot.mappedRules.keys.none(::overlaps)
    }

    fun fingerprint(vararg values: String): String {
      val hash = MessageDigest.getInstance("SHA-256")
      for (s in values) {
        val bytes = s.toByteArray()
        hash.update(bytes.size.toString().toByteArray())
        hash.update(':'.code.toByte())
        hash.update(bytes)
      }
      return hash.digest().joinToString("") { "%02x".format(it) }
    }
  }
}

// Configuration.toString() includes the OEM theme-change counter, the global
// sequence and window state. Applying the previous icons changes those values.
// Bind to resource qualifiers instead. The APK inventory and source bytes are
// verified separately, and this path never uses active-theme icon overlays.
internal fun adaptiveResourceKey(config: android.content.res.Configuration): String = with(config) {
  listOf(
    locales.toLanguageTags(), layoutDirection, mcc, mnc, densityDpi, fontScale.toRawBits(),
    fontWeightAdjustment, screenLayout, uiMode, colorMode, orientation, smallestScreenWidthDp,
    screenWidthDp, screenHeightDp, touchscreen, keyboard, keyboardHidden, hardKeyboardHidden,
    navigation, navigationHidden, grammaticalGender,
  ).joinToString("|")
}
