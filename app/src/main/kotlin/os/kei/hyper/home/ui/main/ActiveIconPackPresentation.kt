package os.kei.hyper.home.ui.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import os.kei.hyper.home.R
import os.kei.hyper.home.data.SystemIconFallback
import os.kei.hyper.home.iconpack.GeneratedPackProducer
import os.kei.hyper.home.iconpack.IconPackDescriptor
import os.kei.hyper.home.iconpack.IconPackSource
import os.kei.hyper.home.iconpack.KeiHomePackVersion
import os.kei.hyper.home.status.SystemIconThemeReport
import os.kei.hyper.home.ui.components.Os4BadgePalette
import top.yukonga.miuix.kmp.icon.MiuixIcons
import os.kei.hyper.home.ui.components.toCachedImageVector
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.GridView
import top.yukonga.miuix.kmp.icon.symbol.Iphone
import top.yukonga.miuix.kmp.icon.symbol.Phone
import top.yukonga.miuix.kmp.icon.symbol.Theme

@Immutable
internal data class ActiveIconPackSummary(
  val sourceSection: String? = null,
  val version: String? = null,
  val appliedAtMillis: Long? = null,
  val updateNeeded: Boolean = false,
  val sourceUpdated: Boolean = false,
  val pendingApply: Boolean = false,
)

@Composable
internal fun rememberActiveIconPackSummary(
  theme: SystemIconThemeReport?,
  packs: IconPacksUiState,
  fallback: SystemIconFallback,
  updateNeeded: Boolean,
  sourceUpdated: Boolean = false,
  perfectPackId: String? = null,
  expectedBaseSourceId: String? = null,
  expectedFingerprint: String? = null,
): ActiveIconPackSummary {
  val context = LocalContext.current
  val matchedPack = remember(theme?.localId, theme?.nativeHash, packs) {
    findActiveCatalogPack(theme, packs)
  }
  val catalogSection = remember(theme, packs, matchedPack, perfectPackId) {
    when ((matchedPack?.source as? IconPackSource.Imported)?.record?.generatedBy) {
      GeneratedPackProducer.PERFECT -> "perfect"
      GeneratedPackProducer.APPLE -> "apple"
      null -> statusIconPackDestination(theme, packs, perfectPackId)
    }
  }
  val fallbackSection by produceState<String?>(initialValue = null, theme, catalogSection) {
    value = if ((catalogSection != null && catalogSection != "imported") ||
      theme?.source != SystemIconThemeReport.Source.THEME || !theme.complete
    ) {
      null
    } else {
      loadStatusIconPackDestination(context, theme)
    }
  }
  val section = fallbackSection ?: catalogSection
  val version = remember(theme?.version, matchedPack) {
    val reported = theme?.version?.trim()?.takeUnless(KeiHomePackVersion::isPlaceholder)
    if (reported != null) return@remember reported
    val catalogVersion = when (val src = matchedPack?.source) {
      is IconPackSource.Installed -> src.versionName
      else -> matchedPack?.description?.version
    }
    catalogVersion?.trim()?.takeUnless(KeiHomePackVersion::isPlaceholder)
  }
  val pendingApply = remember(packs, theme?.localId, fallback, expectedBaseSourceId, expectedFingerprint) {
    pendingNativeApplication(packs, theme?.localId, fallback, expectedBaseSourceId, expectedFingerprint) != null
  }
  return ActiveIconPackSummary(
    sourceSection = section,
    version = version,
    appliedAtMillis = theme?.appliedAtMillis,
    updateNeeded = updateNeeded && !pendingApply,
    sourceUpdated = sourceUpdated && !pendingApply,
    pendingApply = pendingApply,
  )
}

private fun findActiveCatalogPack(
  theme: SystemIconThemeReport?,
  packs: IconPacksUiState,
): IconPackDescriptor? {
  if (theme == null || packs.packs.isEmpty()) return null
  val byReceipt = activeCatalogPackId(theme.localId, packs)?.let { id ->
    val assetId = if (id.startsWith("coloros:")) id.split(':', limit = 4).getOrNull(3) else id
    packs.packs.firstOrNull {
      it.pack.id == id ||
        it.pack.id == assetId ||
        (assetId != null && (it.pack.source as? os.kei.hyper.home.iconpack.IconPackSource.Builtin)
          ?.record?.legacyIds?.contains(assetId) == true)
    }?.pack
  }
  if (byReceipt != null) return byReceipt
  val hash = theme.nativeHash?.takeIf { it.isNotBlank() } ?: return null
  return packs.packs.singleOrNull { it.pack.matchesLoadedIcons(hash) }?.pack
}

@Composable
internal fun activePackSourceLabel(
  section: String?,
  source: SystemIconThemeReport.Source?,
): String? = when (section) {
  "perfect" -> stringResource(R.string.pack_source_kind_perfect)
  "apple" -> stringResource(R.string.pack_source_kind_apple)
  "coloros" -> stringResource(R.string.pack_source_kind_coloros)
  "builtin" -> stringResource(R.string.pack_source_kind_builtin)
  "installed" -> stringResource(R.string.pack_source_kind_installed)
  "imported" -> stringResource(R.string.pack_source_kind_imported)
  else -> when (source) {
    SystemIconThemeReport.Source.DEFAULT -> stringResource(R.string.pack_source_kind_default)
    SystemIconThemeReport.Source.THEME -> stringResource(R.string.pack_source_kind_theme)
    else -> null
  }
}

@Composable
internal fun activePackSourceTint(
  section: String?,
  source: SystemIconThemeReport.Source?,
): Color = when (section) {
  "perfect" -> Os4BadgePalette.Pink
  "apple" -> Os4BadgePalette.Blue
  "coloros" -> Os4BadgePalette.Indigo
  "builtin" -> Os4BadgePalette.Teal
  "installed" -> Os4BadgePalette.Purple
  "imported" -> Os4BadgePalette.Gold
  else -> when (source) {
    SystemIconThemeReport.Source.DEFAULT -> Os4BadgePalette.Teal
    else -> Os4BadgePalette.Pink
  }
}

internal fun activePackSourceIcon(
  section: String?,
  source: SystemIconThemeReport.Source?,
): ImageVector = when (section) {
  "perfect" -> MiuixIcons.Symbol.Theme.toCachedImageVector()
  "apple" -> MiuixIcons.Symbol.Iphone.toCachedImageVector()
  "coloros", "builtin" -> MiuixIcons.Symbol.Phone.toCachedImageVector()
  "installed" -> MiuixIcons.Symbol.GridView.toCachedImageVector()
  "imported" -> MiuixIcons.Symbol.Folder.toCachedImageVector()
  else -> when (source) {
    SystemIconThemeReport.Source.DEFAULT -> MiuixIcons.Symbol.Phone.toCachedImageVector()
    else -> MiuixIcons.Symbol.Theme.toCachedImageVector()
  }
}

@Composable
internal fun formatIconPackUpdateReason(
  assessment: IconPackUpdateAssessment,
  maxReasons: Int = 2,
): String? {
  if (!assessment.updateNeeded) return null
  val parts = assessment.reasons.take(maxReasons.coerceAtLeast(1)).map { reason ->
    when (reason) {
      IconPackUpdateReason.InstalledSourceUpdated -> stringResource(R.string.pack_source_updated_short)
      IconPackUpdateReason.SourceIdentityChanged -> stringResource(R.string.pack_update_reason_source_changed)
      is IconPackUpdateReason.PerfectFallbackUpdated ->
        stringResource(R.string.pack_update_reason_perfect_updated, reason.style)
      is IconPackUpdateReason.NewCoverageAvailable ->
        stringResource(R.string.pack_update_reason_new_coverage, reason.count)
      is IconPackUpdateReason.SettingsChanged -> {
        val separator = stringResource(R.string.pack_update_reason_settings_separator)
        val labels = reason.settings.map { iconPackUpdateSettingLabel(it) }
        if (labels.size <= 2) {
          stringResource(R.string.pack_update_reason_settings_changed, labels.joinToString(separator))
        } else {
          stringResource(
            R.string.pack_update_reason_settings_more,
            labels.take(2).joinToString(separator),
            labels.size,
          )
        }
      }
      is IconPackUpdateReason.ActiveLauncherChanged ->
        stringResource(R.string.pack_update_reason_launcher_changed, reason.packages.size)
      is IconPackUpdateReason.NativeAdaptationChanged ->
        stringResource(R.string.pack_update_reason_native_changed, reason.packages.size)
      is IconPackUpdateReason.ForeignShieldMissing ->
        stringResource(R.string.pack_update_reason_foreign_shield, reason.packages.size)
      is IconPackUpdateReason.FormatUpgrade -> stringResource(R.string.pack_update_reason_format_upgrade)
    }
  }
  return parts.joinToString(" · ").takeIf { it.isNotEmpty() }
}

@Composable
private fun iconPackUpdateSettingLabel(setting: IconPackUpdateSetting): String = stringResource(
  when (setting) {
    IconPackUpdateSetting.APPEARANCE -> R.string.pack_update_setting_appearance
    IconPackUpdateSetting.SYSTEM_FALLBACK -> R.string.pack_update_setting_system_fallback
    IconPackUpdateSetting.COLOR_OS_FALLBACK -> R.string.pack_update_setting_coloros_fallback
    IconPackUpdateSetting.NAME_MATCHING -> R.string.pack_update_setting_name_matching
    IconPackUpdateSetting.INSTALLED_ONLY -> R.string.pack_update_setting_installed_only
    IconPackUpdateSetting.ICON_MASK -> R.string.pack_update_setting_icon_mask
    IconPackUpdateSetting.PRESERVED_ICONS -> R.string.pack_update_setting_preserved_icons
    IconPackUpdateSetting.CUSTOM_ICONS -> R.string.pack_update_setting_custom_icons
    IconPackUpdateSetting.EXTRA_ICONS -> R.string.pack_update_setting_extra_icons
    IconPackUpdateSetting.EXTRA_ICON_STYLE -> R.string.pack_update_setting_extra_icon_style
    IconPackUpdateSetting.RECOMMENDED_MAPPINGS -> R.string.pack_update_setting_recommended_mappings
    IconPackUpdateSetting.DARK_ICON_DIMMING -> R.string.pack_update_setting_dark_dimming
    IconPackUpdateSetting.MONET_FALLBACK -> R.string.pack_update_setting_monet_fallback
    IconPackUpdateSetting.MONET_PADDING -> R.string.pack_update_setting_monet_padding
    IconPackUpdateSetting.DYNAMIC_IDLE_RATE -> R.string.pack_update_setting_dynamic_idle_rate
    IconPackUpdateSetting.STATIC_APPEARANCE -> R.string.pack_update_setting_static_appearance
  },
)
