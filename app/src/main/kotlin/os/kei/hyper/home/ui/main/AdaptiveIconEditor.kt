package os.kei.hyper.home.ui.main

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import os.kei.hyper.home.R
import os.kei.hyper.home.data.AppIconPreviews
import os.kei.hyper.home.iconpack.AdaptiveEdit
import os.kei.hyper.home.iconpack.AdaptiveShape
import os.kei.hyper.home.iconpack.CustomIconSelection
import os.kei.hyper.home.ui.components.Os4AnimatedVisibility
import os.kei.hyper.home.ui.components.Os4DialogAction
import os.kei.hyper.home.ui.components.Os4DialogActions
import os.kei.hyper.home.ui.components.Os4DialogButton
import os.kei.hyper.home.ui.components.Os4DisclosureContent
import os.kei.hyper.home.ui.components.Os4DisclosureHeader
import os.kei.hyper.home.ui.components.Os4FilterChip
import os.kei.hyper.home.ui.components.Os4ShimmerPlaceholder
import os.kei.hyper.home.ui.theme.LocalKeiHomeDarkTheme
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.preference.SliderPreference
import top.yukonga.miuix.kmp.squircle.squircleBackground
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AdaptiveIconEditor(
  model: HomeViewModel,
  row: IconBrowserRow,
  selection: CustomIconSelection?,
  preserve: Boolean,
) {
  if (!row.apkApp.personalProfile || !row.apkApp.hasLauncher) return
  val saved = AdaptiveEdit.from(selection)
  val titleLabel = stringResource(R.string.adaptive_edit_open)
  if (preserve || selection != null && saved == null || row.dynamic && saved == null) {
    BasicComponent(
      title = titleLabel,
      summary = stringResource(R.string.adaptive_edit_protected),
      enabled = false,
      insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
      modifier = Modifier.fillMaxWidth(),
    )
    return
  }

  val state by model.customIcons.state.collectAsStateWithLifecycle()
  val scope = rememberCoroutineScope()
  var expanded by rememberSaveable(row.key) { mutableStateOf(false) }
  var feedback by rememberSaveable(row.key) { mutableIntStateOf(0) }
  val current by model.browserSource.collectAsStateWithLifecycle()
  val confirmed = selection != null && current.confirmsEdit(selection, row.apkApp.componentName)
  val removed = selection == null && current.hasAppliedShapedEdit(row)
  val packs by model.iconPacks.collectAsStateWithLifecycle()
  val enabled = state.ready && !state.busy && !packs.preparing && !packs.importing && packs.nativeImporting == null

  val headerSummary = when {
    saved != null -> stringResource(R.string.adaptive_origin_value, stringResource(saved.shape.labelRes()), saved.percent)
    else -> stringResource(R.string.adaptive_edit_notice)
  }

  Os4DisclosureHeader(
    title = titleLabel,
    summary = headerSummary,
    expanded = expanded,
    actionLabel = stringResource(
      if (expanded) R.string.release_notes_ui_collapse else R.string.release_notes_ui_expand,
      titleLabel,
    ),
    stateLabel = stringResource(if (expanded) R.string.dashboard_expanded else R.string.dashboard_collapsed),
    onToggle = {
      expanded = !expanded
      if (expanded) feedback = 0
    },
    modifier = Modifier.fillMaxWidth().testTag("apps.detail.adaptive.toggle"),
  )

  val showFeedback = feedback != 0 && (!confirmed || feedback == R.string.adaptive_edit_failed)
  Os4AnimatedVisibility(visible = showFeedback, label = "adaptive-edit-feedback") {
    Text(
      text = stringResource(feedback),
      style = MiuixTheme.textStyles.footnote1,
      color = if (feedback == R.string.adaptive_edit_failed) MiuixTheme.colorScheme.error else MiuixTheme.colorScheme.primary,
      modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = if (!expanded) 10.dp else 4.dp),
    )
  }

  val needsPublish = !expanded && !confirmed && (saved != null || removed || feedback == R.string.adaptive_edit_pending)
  Os4AnimatedVisibility(visible = needsPublish, label = "adaptive-edit-publish") {
    val runtime by model.runtime.collectAsStateWithLifecycle()
    val active = model.currentFallbackSource(runtime.report?.iconTheme, packs)
    if (active != null) {
      Os4DialogButton(
        text = stringResource(R.string.adaptive_edit_publish),
        role = GlassDialogButtonRole.Primary,
        enabled = enabled,
        modifier = Modifier
          .fillMaxWidth()
          .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
          .testTag("icon.edit.publish"),
        onClick = {
          if (model.currentFallbackSource()?.id == active.id) {
            if (selection != null && saved != null) {
              model.publishEditedIcon(
                AppliedEditRefresh(selection, row.apkApp.userId, current?.revision, row.apkApp.componentName),
              )
            } else {
              model.updateCurrentSystemFallback()
            }
          }
        },
      )
    }
  }

  Os4DisclosureContent(expanded = expanded) {
    var shape by rememberSaveable(selection?.token) { mutableStateOf(saved?.shape ?: AdaptiveShape.SYSTEM) }
    var scale by rememberSaveable(selection?.token) { mutableIntStateOf(saved?.percent ?: 100) }
    val edit = AdaptiveEdit(shape, scale)
    val rendered by produceState<Pair<AdaptiveEdit, AppIconPreviews?>?>(null, row.apkApp, edit) {
      delay(65)
      value = edit to model.previews.edited(row.apkApp, edit)
    }
    val result = rendered?.takeIf { it.first == edit }
    val preview = result?.second
    val title = stringResource(R.string.adaptive_origin)

    HorizontalDivider(color = MiuixTheme.colorScheme.dividerLine)
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 14.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        AdaptivePreviewWell(
          bitmap = rendered?.second?.light,
          label = stringResource(R.string.preview_glass_light),
          darkStage = false,
          modifier = Modifier.weight(1f),
        )
        AdaptivePreviewWell(
          bitmap = rendered?.second?.dark,
          label = stringResource(R.string.preview_glass_dark),
          darkStage = true,
          modifier = Modifier.weight(1f),
        )
      }

      if (result != null && preview == null) {
        Text(
          text = stringResource(R.string.adaptive_edit_failed),
          style = MiuixTheme.textStyles.footnote1,
          color = MiuixTheme.colorScheme.error,
        )
      }

      Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AdaptiveShape.entries.forEach { item ->
          Os4FilterChip(
            label = stringResource(item.labelRes()),
            selected = shape == item,
            onClick = { if (!state.busy) shape = item },
            modifier = Modifier.weight(1f).testTag("icon.edit.$item"),
          )
        }
      }

      SliderPreference(
        value = scale.toFloat(),
        onValueChange = { if (!state.busy) scale = it.roundToInt().coerceIn(65, 120) },
        title = stringResource(R.string.adaptive_edit_scale, scale),
        valueRange = 65f..120f,
        keyPoints = listOf(100f),
        showKeyPoints = true,
        magnetThreshold = .02f,
        enabled = !state.busy,
        insideMargin = PaddingValues(0.dp),
        modifier = Modifier.fillMaxWidth().testTag("icon.edit.scale"),
      )

      fun commit(remove: Boolean) {
        scope.launch {
          val ok = model.customIcons.editAdaptive(
            row.apkApp,
            selection,
            title,
            if (remove) null else edit,
            preview,
          )
          feedback = if (ok) R.string.adaptive_edit_pending else R.string.adaptive_edit_failed
          if (ok) expanded = false
        }
      }

      Os4DialogActions(
        listOf(
          Os4DialogAction(
            text = stringResource(R.string.adaptive_edit_cancel),
            enabled = !state.busy,
            onClick = { expanded = false },
          ),
          Os4DialogAction(
            text = stringResource(R.string.adaptive_edit_save),
            enabled = enabled && preview != null && saved != edit,
            role = GlassDialogButtonRole.Primary,
            onClick = { commit(false) },
            tag = "icon.edit.save",
          ),
        ),
      )

      if (saved != null) {
        Os4DialogButton(
          text = stringResource(R.string.adaptive_edit_remove),
          role = GlassDialogButtonRole.Destructive,
          enabled = enabled,
          modifier = Modifier.fillMaxWidth().testTag("icon.edit.remove"),
          onClick = { commit(true) },
        )
      }
    }
  }
}

@Composable
private fun AdaptivePreviewWell(
  bitmap: Bitmap?,
  label: String,
  darkStage: Boolean,
  modifier: Modifier = Modifier,
) {
  val appDark = LocalKeiHomeDarkTheme.current
  val stageBg = when {
    darkStage -> Color(0xFF1E2129)
    appDark -> Color(0xFF343842)
    else -> Color(0xFFECEFF6)
  }
  val stageBorder = when {
    darkStage || appDark -> Color.White.copy(alpha = 0.08f)
    else -> Color(0xFF1F2430).copy(alpha = 0.10f)
  }
  val stageTextColor = when {
    darkStage || appDark -> Color(0xFFDCE0EA)
    else -> Color(0xFF3C404B)
  }
  Column(
    modifier = modifier
      .squircleBackground(stageBg, 16.dp)
      .squircleBorder(0.5.dp, stageBorder, 16.dp)
      .padding(horizontal = 10.dp, vertical = 12.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    if (bitmap == null) {
      Os4ShimmerPlaceholder(Modifier.size(64.dp), cornerRadius = 16.dp)
    } else {
      Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = label,
        modifier = Modifier.size(64.dp),
      )
    }
    Text(
      text = label,
      style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.Medium),
      color = stageTextColor,
      maxLines = 1,
    )
  }
}

internal fun AdaptiveShape.labelRes(): Int = when (this) {
  AdaptiveShape.SYSTEM -> R.string.adaptive_edit_system
  AdaptiveShape.HYPER -> R.string.adaptive_edit_hyper
  AdaptiveShape.CIRCLE -> R.string.adaptive_edit_circle
}
