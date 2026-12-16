package os.kei.hyper.home.iconpack

import os.kei.hyper.home.data.DarkIconDimmingConfig
import os.kei.hyper.home.data.IconPackAppearance
import os.kei.hyper.home.data.SystemIconFallback
import os.kei.hyper.home.data.effectiveFor

/**
 * Single authoritative resolution of whether Monet palette generation is enabled for [pack].
 *
 * Shared across CompletionProbeCoordinator and NativePackImportCoordinator so ColorOS Inspiration
 * and regular ColorOS components never diverge between update detection and export.
 */
internal fun resolvePackIncludePalette(
  pack: IconPackDescriptor,
  activeLocalId: String?,
  colorOsComponents: Map<String, Boolean>,
): Boolean {
  val isColorOs = pack.colorOsProfile != null || pack.id.startsWith("coloros:", ignoreCase = true)
  if (!isColorOs) return true
  return activeLocalId?.let { colorOsComponents[it] } == true ||
    pack.id.startsWith("coloros:inspiration:", ignoreCase = true)
}

/**
 * Single source of truth for effective icon-pack export settings.
 *
 * Consumed by [os.kei.hyper.home.status.IconPackHandoffs.prepare],
 * [os.kei.hyper.home.ui.main.CompletionProbeCoordinator], and
 * [os.kei.hyper.home.ui.main.assessIconPackUpdate] so export behavior, build fingerprints,
 * and update-needed detection cannot drift apart.
 */
internal data class EffectivePackBuildPolicy(
  val isNative: Boolean,
  val resolvedAppearance: IconPackAppearance,
  val sourceAppearance: IconPackAppearance,
  val includePalette: Boolean,
  val effectiveFallback: SystemIconFallback?,
  val effectiveDimming: DarkIconDimmingConfig,
  val effectiveStaticAppearance: Boolean,
  val effectiveNameMatching: Boolean,
  val effectiveColorOsForOtherPacks: Boolean,
  val effectivePreserved: Set<String>,
  val effectiveExtraIcons: Set<String>,
) {
  companion object {
    fun resolve(
      pack: IconPackDescriptor,
      rawAppearance: IconPackAppearance,
      includePalette: Boolean,
      fallback: SystemIconFallback?,
      darkIconDimming: DarkIconDimmingConfig,
      staticAppearanceIcons: Boolean,
      systemAppNameMatching: Boolean,
      colorOsForOtherPacks: Boolean,
      preservedPackages: Set<String>,
      customizedPackages: Set<String>,
      extraIconPackages: Set<String>,
    ): EffectivePackBuildPolicy {
      val isNative = pack.format == IconPackFormat.MIUI_MTZ || pack.format == IconPackFormat.MIUI_ICONS
      val resolvedAppearance = resolvedPackAppearance(pack.id, rawAppearance)
      val sourceAppearance = if (isNative) IconPackAppearance.SYSTEM else resolvedAppearance.normalized()
      val effectiveFallback = fallback.effectiveFor(pack)
      val effectiveDimming = effectiveDarkIconDimming(pack, resolvedAppearance, darkIconDimming, includePalette)
      val effectiveStaticAppearance = effectiveStaticAppearanceEnabled(
        pack = pack,
        appearance = resolvedAppearance,
        staticAppearanceIcons = staticAppearanceIcons,
        effectiveDimming = effectiveDimming,
      )
      val effectivePreserved = preservedPackages - customizedPackages
      val eligibleExtra = extraIconPackages - effectivePreserved - customizedPackages
      val effectiveExtraIcons = if (!isNative && sourceAppearance == IconPackAppearance.LIGHT) {
        emptySet()
      } else {
        eligibleExtra
      }
      return EffectivePackBuildPolicy(
        isNative = isNative,
        resolvedAppearance = resolvedAppearance,
        sourceAppearance = sourceAppearance,
        includePalette = includePalette,
        effectiveFallback = effectiveFallback,
        effectiveDimming = effectiveDimming,
        effectiveStaticAppearance = effectiveStaticAppearance,
        effectiveNameMatching = systemAppNameMatching && !isNative,
        effectiveColorOsForOtherPacks = colorOsForOtherPacks && pack.colorOsProfile == null,
        effectivePreserved = effectivePreserved,
        effectiveExtraIcons = effectiveExtraIcons,
      )
    }
  }
}
