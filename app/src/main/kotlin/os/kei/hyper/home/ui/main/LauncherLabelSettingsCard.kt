package os.kei.hyper.home.ui.main

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import os.kei.hyper.home.BuildConfig
import os.kei.hyper.home.R
import os.kei.hyper.home.data.LauncherLabelMode
import os.kei.hyper.home.status.LauncherRuntimeCapabilities
import os.kei.hyper.home.ui.components.Os4AnimatedVisibility
import os.kei.hyper.home.ui.components.os4ContentSize
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.DropdownItem
import os.kei.hyper.home.ui.components.OverlaySpinnerPreference

@Composable
internal fun LauncherLabelSettingsCard(model: HomeViewModel) {
  val state by model.launcherLabels.state.collectAsStateWithLifecycle()
  val framework by model.framework.collectAsStateWithLifecycle()
  val runtime by model.homeScreenRuntime.collectAsStateWithLifecycle()
  val refreshes by model.refreshResults.collectAsStateWithLifecycle()
  val inScope = framework.launcherLabelsInScope()
  val scopeChecking = framework.desktopScopeChecking()
  val now = android.os.SystemClock.elapsedRealtime()
  val version = BuildConfig.VERSION_CODE.toLong()
  val supported = desktopCapability(runtime, now, version, LauncherRuntimeCapabilities.LABELS)
  val status = rememberDesktopOperationStatus(
    if (framework.readFailed) DesktopFeatureStatus.READ_FAILED
    else desktopLabelStatus(state, runtime, inScope, now, version, scopeChecking),
    (state.pending ?: state.saved) to (state.pendingOptions ?: state.options), refreshes[5])
  Card(Modifier.fillMaxWidth().os4ContentSize(), insideMargin = PaddingValues(0.dp)) {
    OverlaySpinnerPreference(title = stringResource(R.string.launcher_labels_title),
      summary = stringResource(R.string.launcher_labels_summary),
      items = listOf(R.string.launcher_labels_native, R.string.launcher_labels_marquee, R.string.launcher_labels_two_lines)
        .map { DropdownItem(text = stringResource(it)) },
      selectedIndex = (state.pending ?: state.saved ?: LauncherLabelMode.NATIVE).ordinal,
      enabled = desktopControlEnabled(inScope, state.saving, state.unavailable, state.saved != null, supported, scopeChecking),
      onSelectedIndexChange = { model.launcherLabels.save(LauncherLabelMode.entries[it]) })
    if (desktopCapability(runtime, now, version, LauncherRuntimeCapabilities.APPEARANCE) == true) {
      val options = state.pendingOptions ?: state.options
      val enabled = desktopControlEnabled(inScope, state.saving, state.unavailable, state.saved != null, supported, scopeChecking)
      val system = DropdownItem(text = stringResource(R.string.launcher_labels_native))
      val colors = listOf(system, DropdownItem(text = stringResource(R.string.appearance_light)),
        DropdownItem(text = stringResource(R.string.appearance_dark)))
      fun save(shift: Int, mask: Int, selected: Int) {
        model.launcherLabels.saveAppearance((options and (mask shl shift).inv()) or (selected shl shift))
      }
      OverlaySpinnerPreference(title = stringResource(R.string.appearance_title_color),
        summary = stringResource(R.string.appearance_title_help), items = colors,
        selectedIndex = options and 3, enabled = enabled, onSelectedIndexChange = { save(0, 3, it) })
      if (desktopCapability(runtime, now, version, LauncherRuntimeCapabilities.INDEPENDENT_TITLES) == true) {
        val shadows = listOf(system, DropdownItem(text = stringResource(R.string.appearance_no_shadow)))
        OverlaySpinnerPreference(title = stringResource(R.string.appearance_app_shadow),
          summary = stringResource(R.string.appearance_shadow_help), items = shadows,
          selectedIndex = options shr 6 and 1, enabled = enabled, onSelectedIndexChange = { save(6, 1, it) })
        OverlaySpinnerPreference(title = stringResource(R.string.appearance_folder_color),
          summary = stringResource(R.string.appearance_title_help), items = colors,
          selectedIndex = options shr 4 and 3, enabled = enabled, onSelectedIndexChange = { save(4, 3, it) })
        OverlaySpinnerPreference(title = stringResource(R.string.appearance_folder_shadow),
          summary = stringResource(R.string.appearance_shadow_help), items = shadows,
          selectedIndex = options shr 7 and 1, enabled = enabled, onSelectedIndexChange = { save(7, 1, it) })
      }
      OverlaySpinnerPreference(title = stringResource(R.string.appearance_adaptive),
        summary = stringResource(R.string.appearance_adaptive_help),
        items = listOf(system, DropdownItem(text = stringResource(R.string.appearance_default_mask))),
        selectedIndex = options shr 2 and 1, enabled = enabled,
        onSelectedIndexChange = { save(2, 1, it) })
      OverlaySpinnerPreference(title = stringResource(R.string.appearance_big),
        summary = stringResource(R.string.appearance_big_help),
        items = listOf(system, DropdownItem(text = stringResource(R.string.appearance_keep_shape))),
        selectedIndex = options shr 3 and 1, enabled = enabled,
        onSelectedIndexChange = { save(3, 1, it) })
    }
    DesktopSettingProgress(status, tag = "desktop.feature.labels.progress")
    Os4AnimatedVisibility(visible = state.failed && inScope, label = "launcher-labels-retry") {
      BasicComponent(title = stringResource(R.string.launcher_labels_retry),
        enabled = !scopeChecking && !state.saving &&
          ((state.pending == null && state.pendingOptions == null) || supported != false),
        onClick = {
          val retryMode = state.pending
          val retryOptions = state.pendingOptions
          if (retryMode == null && retryOptions == null) {
            model.readLauncherLabelSettings()
          } else {
            retryMode?.let(model.launcherLabels::save)
            retryOptions?.let(model.launcherLabels::saveAppearance)
          }
        })
    }
  }
}
