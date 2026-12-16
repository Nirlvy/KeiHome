package os.kei.hyper.home.baselineprofile

import android.os.SystemClock
import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.util.regex.Pattern
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Generates KeiHome's Startup Profile and Baseline Profile using strictly read-only
 * navigation, scrolling, and sheet/subpage journeys so live device state stays intact.
 */
@RunWith(AndroidJUnit4::class)
@LargeTest
class BaselineProfileGenerator {

  @get:Rule
  val rule = BaselineProfileRule()

  private val packageName: String
    get() = InstrumentationRegistry.getArguments().getString("targetAppId")
      ?: "os.kei.hyper.home"

  @Test
  fun startup() {
    rule.collect(
      packageName = packageName,
      maxIterations = 3,
      stableIterations = 2,
      includeInStartupProfile = true,
    ) {
      pressHome()
      SystemClock.sleep(500)
      startActivityAndWait()
      ensureMainScreenReady()
      // HyperOS 4 sets dalvik.vm.ps-min-first-save-ms=8000; keep the process alive past 8s total before SIGUSR1.
      SystemClock.sleep(3_500)
    }
  }

  @Test
  fun userJourneys() {
    rule.collect(
      packageName = packageName,
      maxIterations = 3,
      stableIterations = 2,
      includeInStartupProfile = false,
    ) {
      pressHome()
      SystemClock.sleep(500)
      startActivityAndWait()
      ensureMainScreenReady()

      // Status tab: open Runtime detail sheet before scrolling it off-screen.
      val statusCard = device.findObject(
        By.pkg(packageName).text(Pattern.compile("Runtime|运行状态|動作状況")),
      )
      check(statusCard != null) { "Runtime status card not found on Status tab" }
      statusCard.click()
      device.waitForIdle()
      SystemClock.sleep(350)
      device.pressBack()
      device.waitForIdle()
      scrollVertical(down = true)
      scrollVertical(down = false)

      selectTab("Apps|应用|アプリ")
      SystemClock.sleep(500)
      scrollVertical(down = true, steps = 16)
      openFirstAppDetailSheet()
      scrollVertical(down = false, steps = 16)

      selectTab("Icon packs|图标包|アイコン")
      scrollVertical(down = true)
      scrollVertical(down = false)
      openAndReturn(Pattern.compile("Available icon packs|可用图标包|利用可能なパック"))

      selectTab("Home|桌面|ホーム")
      scrollVertical(down = true)
      scrollVertical(down = false)
      openAndReturn(
        Pattern.compile("Appearance|桌面外观|外観"),
        scrollPasses = 2,
      )
      val darkMode = Pattern.compile("Dark mode settings|深色模式设置|ダークモード設定")
      findOrScroll(darkMode).click()
      awaitSubpageBackButton("Dark mode settings")
      openAndReturn(Pattern.compile("Wallpaper|壁纸|壁紙"),
        Pattern.compile("Dim wallpaper in Dark mode|深色模式下调暗壁纸|ダークモードで壁紙を暗くする"))
      openAndReturn(Pattern.compile("Desktop icons and badges|桌面图标与角标|ホームアイコンとバッジ"),
        Pattern.compile("Dim desktop icons in dark mode|深色模式下调暗桌面图标|ダークモードでホームアイコンを暗くする"))
      openAndReturn(Pattern.compile("App launch|应用启动|アプリの起動"),
        Pattern.compile("Adapt splash backgrounds|启动遮罩夜间适配|起動画面の夜間対応"))
      device.pressBack()
      device.waitForIdle()
      SystemClock.sleep(400)
    }
  }

  @Test
  fun settingsAndPerformanceJourneys() {
    rule.collect(
      packageName = packageName,
      maxIterations = 3,
      stableIterations = 2,
      includeInStartupProfile = false,
    ) {
      pressHome()
      SystemClock.sleep(500)
      startActivityAndWait()
      ensureMainScreenReady()

      // Keep Settings (including About -> Notices / Environment) early in the process lifetime so
      // every screen falls well inside ART's post-startup profile-sampling window.
      selectTab("Settings|设置|設定")
      scrollVertical(down = true)
      scrollVertical(down = false)
      openAndReturn(Pattern.compile("Theme settings|主题设置|テーマ設定"))
      openAndReturn(Pattern.compile("Release notes|更新日志|更新履歴"))
      openAboutEnvironmentAndNotices()

      selectTab("Home|桌面|ホーム")
      openPerformanceJourneys()
      openAndReturn(Pattern.compile("Immersive gesture bar|沉浸式手势导航栏|没入型ジェスチャーバー"))
    }
  }

  private fun MacrobenchmarkScope.ensureMainScreenReady() {
    check(device.wait(Until.hasObject(By.pkg(packageName).depth(0)), 10_000)) {
      "Timed out waiting for $packageName window"
    }
    check(device.currentPackageName == packageName) {
      "Expected foreground package $packageName, got ${device.currentPackageName}"
    }
    device.waitForIdle()
    val hasBottomTab = findTab("Apps|应用|アプリ") != null ||
      device.wait(Until.hasObject(By.pkg(packageName).text(Pattern.compile("Settings|设置|設定"))), 5_000)
    check(hasBottomTab) {
      "MainScreen navigation is not visible; complete onboarding and dismiss any upgrade changelog sheet before collecting Baseline Profiles."
    }
  }

  private fun MacrobenchmarkScope.findTab(pattern: String): UiObject2? {
    val candidates = device.findObjects(By.pkg(packageName).text(Pattern.compile(pattern)))
    if (candidates.isEmpty()) return null
    val bottomBarTop = (device.displayHeight * 0.78f).toInt()
    val railRight = (device.displayWidth * 0.25f).toInt()
    return candidates.firstOrNull { it.visibleBounds.centerY() >= bottomBarTop }
      ?: candidates.firstOrNull { it.visibleBounds.centerX() <= railRight }
      ?: candidates.lastOrNull()
  }

  private fun MacrobenchmarkScope.selectTab(pattern: String) {
    check(device.currentPackageName == packageName) {
      "Expected foreground package $packageName before switching tab $pattern, got ${device.currentPackageName}"
    }
    device.wait(Until.hasObject(By.pkg(packageName).text(Pattern.compile(pattern))), 5_000)
    val tab = findTab(pattern)
    check(tab != null) { "Navigation tab matching '$pattern' not found" }
    tab.click()
    device.waitForIdle()
    // Let MainNavigation HorizontalPager animateScrollToPage settle before swiping/tapping.
    SystemClock.sleep(500)
    check(device.currentPackageName == packageName) {
      "Left $packageName after clicking tab '$pattern'"
    }
  }

  private fun MacrobenchmarkScope.openFirstAppDetailSheet() {
    val monetPillPattern = Pattern.compile("^Monet[^0-9]*$")
    check(device.wait(Until.hasObject(By.pkg(packageName).text(monetPillPattern)), 6_000)) {
      "Expected at least one AppCapabilityCard Monet pill on Apps tab"
    }
    val minY = (device.displayHeight * 0.28f).toInt()
    val maxY = (device.displayHeight * 0.74f).toInt()
    val cardPill = device.findObjects(By.pkg(packageName).text(monetPillPattern))
      .firstOrNull { it.visibleBounds.centerY() in minY..maxY }
    check(cardPill != null) { "No AppCapabilityCard Monet pill found in safe viewport [$minY..$maxY]" }
    cardPill.click()
    val comparePattern = Pattern.compile("Compare|对比|比較")
    check(device.wait(Until.hasObject(By.pkg(packageName).text(comparePattern)), 4_000)) {
      "Expected AppIconDetailSheet to open with Compare preview tab"
    }
    device.waitForIdle()
    SystemClock.sleep(350)
    scrollVertical(down = true, steps = 20)
    device.pressBack()
    device.waitForIdle()
    SystemClock.sleep(450)
  }

  private fun MacrobenchmarkScope.openPerformanceJourneys() {
    val performance = Pattern.compile("Home screen performance|桌面性能|ホーム画面のパフォーマンス")
    findOrScroll(performance).click()
    awaitSubpageBackButton("Home screen performance")
    openAndReturn(Pattern.compile("Background tasks|后台处理|バックグラウンド処理"))
    openAndReturn(Pattern.compile("Refresh on demand|按需刷新|表示時に更新"))
    openAndReturn(Pattern.compile("Simpler transitions|简化过渡|切り替え効果の簡略化"))
    val diagnostics = Pattern.compile(
      "Launcher bottlenecks & toggle guide|桌面瓶颈与开关对照|ホーム画面の課題とスイッチ対応表",
    )
    findOrScroll(diagnostics).click()
    device.waitForIdle()
    SystemClock.sleep(400)
    scrollVertical(down = true)
    device.pressBack()
    device.waitForIdle()
    SystemClock.sleep(400)
    device.pressBack()
    device.waitForIdle()
    SystemClock.sleep(450)
    check(device.currentPackageName == packageName) {
      "Left $packageName after returning from Home screen performance"
    }
  }

  private fun MacrobenchmarkScope.findOrScroll(target: Pattern): UiObject2 {
    device.findObject(By.pkg(packageName).text(target))?.let { return it }
    repeat(2) {
      scrollVertical(down = true)
      device.findObject(By.pkg(packageName).text(target))?.let { return it }
    }
    repeat(2) {
      scrollVertical(down = false)
      device.findObject(By.pkg(packageName).text(target))?.let { return it }
    }
    error("Expected target matching '${target.pattern()}' not found")
  }

  private fun MacrobenchmarkScope.awaitSubpageBackButton(label: String) {
    val opened = device.wait(
      Until.hasObject(By.pkg(packageName).desc(Pattern.compile("Back|返回|戻る"))),
      3_000,
    )
    check(opened) { "Expected subpage '$label' to open with a TopAppBar Back button" }
    device.waitForIdle()
    SystemClock.sleep(350)
  }

  private fun MacrobenchmarkScope.openAndReturn(
    target: Pattern,
    content: Pattern? = null,
    scrollPasses: Int = 1,
  ) {
    check(device.currentPackageName == packageName) {
      "Expected foreground package $packageName before opening '${target.pattern()}'"
    }
    val entry = findOrScroll(target)
    entry.click()
    awaitSubpageBackButton(target.pattern())
    if (content != null) {
      check(device.wait(Until.hasObject(By.pkg(packageName).text(content)), 3_000)) {
        "Missing settings content for '${target.pattern()}'"
      }
    }
    repeat(scrollPasses) { scrollVertical(down = true) }
    repeat(scrollPasses) { scrollVertical(down = false) }
    device.pressBack()
    device.waitForIdle()
    SystemClock.sleep(500)
    check(device.currentPackageName == packageName) {
      "Left $packageName after returning from '${target.pattern()}'"
    }
  }

  private fun MacrobenchmarkScope.openAboutEnvironmentAndNotices() {
    check(device.currentPackageName == packageName) {
      "Expected foreground package $packageName before opening About"
    }
    val aboutEntry = findOrScroll(Pattern.compile("About|关于|このアプリについて"))
    aboutEntry.click()
    awaitSubpageBackButton("About")
    scrollVertical(down = true)
    openAndReturn(Pattern.compile("Open-source notices|开源组件声明|オープンソース表記"))
    openAndReturn(
      Pattern.compile("Environment & versions|运行环境与版本|動作環境とバージョン"),
      scrollPasses = 2,
    )
    device.pressBack()
    device.waitForIdle()
    SystemClock.sleep(500)
    check(device.currentPackageName == packageName) {
      "Left $packageName after returning from About -> Notices / Environment"
    }
  }

  private fun MacrobenchmarkScope.scrollVertical(down: Boolean, steps: Int = 24) {
    if (device.currentPackageName != packageName) return
    val x = device.displayWidth / 2
    val startY = (device.displayHeight * if (down) 0.72f else 0.34f).toInt()
    val endY = (device.displayHeight * if (down) 0.34f else 0.72f).toInt()
    device.swipe(x, startY, x, endY, steps)
    device.waitForIdle()
    SystemClock.sleep(200)
  }
}
