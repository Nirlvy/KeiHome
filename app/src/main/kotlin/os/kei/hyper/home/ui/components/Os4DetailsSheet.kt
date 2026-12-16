package os.kei.hyper.home.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.dialog
import androidx.compose.ui.semantics.dismiss
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import os.kei.hyper.home.ui.theme.LocalKeiHomeDarkTheme
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.layout.BottomSheetDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalOs4GlassSurface = staticCompositionLocalOf { false }
internal val LocalOs4SheetHeaderPadding = staticCompositionLocalOf { PaddingValues(0.dp) }

@Composable
internal fun os4SheetBottomSafeInsets(): WindowInsets =
  WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Bottom)

@Composable
internal fun os4SheetScrollPadding(extraBottom: Dp = 16.dp): PaddingValues {
  val top = LocalOs4SheetHeaderPadding.current.calculateTopPadding()
  val bottom = os4SheetBottomSafeInsets().asPaddingValues().calculateBottomPadding() + extraBottom
  return PaddingValues(top = top, bottom = bottom)
}

@Composable
internal fun os4SheetHeaderTabHorizontalPadding(sheetHorizontalMargin: Dp = 24.dp): Dp =
  (sheetHorizontalMargin - os4ViewTabsShadowPadding(LocalDensity.current)).coerceAtLeast(0.dp)

/** Keep this composed while hidden so the native drag/back exit can finish. */
@Composable
internal fun Os4DetailsSheet(
  show: Boolean,
  onDismissRequest: () -> Unit,
  modifier: Modifier = Modifier,
  title: String? = null,
  summary: String? = null,
  scrollContent: Boolean = true,
  onDismissFinished: (() -> Unit)? = null,
  insideMargin: DpSize = BottomSheetDefaults.insideMargin,
  startAction: (@Composable () -> Unit)? = null,
  endAction: (@Composable () -> Unit)? = null,
  headerBottomContent: @Composable () -> Unit = {},
  scrollOffset: (() -> Float)? = null,
  footer: (@Composable () -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val maxHeight = LocalWindowInfo.current.containerDpSize.height * 0.8f
  val backdrop = LocalKeiHomeBackdrop.current
  val dark = LocalKeiHomeDarkTheme.current
  val locals = currentCompositionLocalContext
  val bodyScroll = rememberScrollState()
  val effectiveScrollOffset = scrollOffset ?: if (scrollContent) ({ bodyScroll.value.toFloat() }) else null
  val headerScrolled by remember(effectiveScrollOffset) {
    derivedStateOf { effectiveScrollOffset?.let { it() > 1f } }
  }
  fun wrapHeaderAction(action: (@Composable () -> Unit)?): (@Composable () -> Unit)? = action?.let {
    {
      CompositionLocalProvider(LocalGlassToolbar provides true, LocalKeiHomeDarkTheme provides dark) {
        it()
      }
    }
  }
  // Keep the overlay header for both wrapper-owned scrolling and nested content lists.
  GlassBottomSheet(show = show, onDismissRequest = onDismissRequest, backdrop = backdrop,
    progressiveBlur = true,
    title = title, insideMargin = insideMargin, modifier = modifier.semantics {
      dialog()
      title?.let { paneTitle = it }
      dismiss { onDismissRequest(); true }
    },
    onDismissFinished = onDismissFinished,
    startAction = wrapHeaderAction(startAction),
    endAction = wrapHeaderAction(endAction),
    headerBottomContent = {
      CompositionLocalProvider(
        LocalKeiHomeDarkTheme provides dark,
        LocalKeiHomeBackdrop provides backdrop,
        LocalGlassTopBarScrolled provides headerScrolled,
        content = headerBottomContent,
      )
    },
    scrollOffset = effectiveScrollOffset) { headerPadding ->
    val bottomSafeInsets = os4SheetBottomSafeInsets()
    CompositionLocalProvider(locals) {
      CompositionLocalProvider(
        LocalOs4GlassSurface provides true,
        LocalOs4SheetHeaderPadding provides headerPadding,
      ) {
        when {
          scrollContent && footer == null -> {
            // Apply bottom safe insets INSIDE the scroll viewport so content flows seamlessly
            // behind the system gesture pill while resting cleanly above it at the end of scroll.
            Column(
              Modifier.fillMaxWidth().heightIn(max = maxHeight)
                .verticalScroll(bodyScroll)
                .padding(headerPadding)
                .windowInsetsPadding(bottomSafeInsets)
                .padding(bottom = 16.dp),
            ) {
              Column(Modifier.fillMaxWidth().os4ContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                summary?.let {
                  Text(it, style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary)
                }
                content()
              }
            }
          }
          scrollContent -> {
            Column(Modifier.fillMaxWidth().heightIn(max = maxHeight)) {
              Column(
                Modifier.fillMaxWidth().weight(1f, fill = false)
                  .verticalScroll(bodyScroll)
                  .padding(headerPadding)
                  .padding(bottom = 12.dp),
              ) {
                Column(Modifier.fillMaxWidth().os4ContentSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  summary?.let {
                    Text(it, style = MiuixTheme.textStyles.body2,
                      color = MiuixTheme.colorScheme.onSurfaceSecondary)
                  }
                  content()
                }
              }
              Box(
                Modifier.fillMaxWidth()
                  .windowInsetsPadding(bottomSafeInsets)
                  .padding(top = 4.dp, bottom = 16.dp),
              ) {
                footer?.invoke()
              }
            }
          }
          footer != null -> {
            Column(Modifier.fillMaxWidth().heightIn(max = maxHeight)) {
              Column(
                Modifier.fillMaxWidth().weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                summary?.let {
                  Text(it, style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceSecondary)
                }
                content()
              }
              Box(
                Modifier.fillMaxWidth()
                  .windowInsetsPadding(bottomSafeInsets)
                  .padding(top = 8.dp, bottom = 16.dp),
              ) {
                footer.invoke()
              }
            }
          }
          else -> {
            // Callers managing their own LazyColumn/verticalScroll consume LocalOs4SheetHeaderPadding
            // and os4SheetBottomSafeInsets() inside their scroll viewport so both ends stay immersive.
            Column(
              Modifier.fillMaxWidth().heightIn(max = maxHeight),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              summary?.let {
                Text(it, style = MiuixTheme.textStyles.body2,
                  color = MiuixTheme.colorScheme.onSurfaceSecondary)
              }
              content()
            }
          }
        }
      }
    }
  }
}
