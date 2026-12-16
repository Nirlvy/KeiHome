package os.kei.hyper.home

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.MotionEvent
import android.view.SurfaceControlViewHost
import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.window.InputTransferToken
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.concurrent.FutureTask
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test

/** Public framework player in an isolated host. No AppWidget binding or launcher edits. */
class RemoteComposeDeviceTest {
  private val instrumentation = InstrumentationRegistry.getInstrumentation()

  private fun onMain(block: () -> Unit) {
    val task = FutureTask { block() }
    instrumentation.runOnMainSync(task)
    task.get()
  }

  @Test fun resumeAfterHiddenInterval() {
    val args = InstrumentationRegistry.getArguments()
    val name = args.getString("remoteSample")
    assumeNotNull(name)
    requireNotNull(name)
    require(name.matches(Regex("[a-z0-9_]+\\.rc")))
    val command = instrumentation.uiAutomation.executeShellCommand("cat /data/local/tmp/$name")
    val data = ParcelFileDescriptor.AutoCloseInputStream(command).use { it.readNBytes(65537) }
    require(data.size in 13..65536)
    val digest = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(it) }
    require(digest == args.getString("remoteSha256"))
    val (width, height) = when (name) {
      "step_progress_arc.rc" -> 400 to 350
      "battery_radial_gauge.rc" -> 400 to 400
      "impulse_demo_confetti_demo.rc" -> 300 to 300
      else -> 500 to 500
    }
    val app = instrumentation.targetContext.createConfigurationContext(Configuration().apply { densityDpi = 160 })
    fun document(bytes: ByteArray) = RemoteViews(RemoteViews.DrawInstructions.Builder(listOf(bytes)).build())
    var views = document(data)
    if (args.getString("remoteWindow") == "true") {
      require(name == "experimental_sweep_clock1.rc")
      checkWindow(app, views, width, height)
      return
    }
    val output = File(app.cacheDir, "rc-$digest")
    check(output.mkdir()) { "Existing evidence at $output" }
    val host = FrameLayout(app)
    lateinit var player: View
    val frames = mutableListOf<Bitmap>()
    fun mount() {
      player = views.apply(app, host)
      check(player.javaClass.name.endsWith("RemoteComposePlayer")) { player.javaClass.name }
      Log.i(TAG, "$name player=${player.javaClass.name}")
      host.addView(player)
      host.measure(
        View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
      )
      host.layout(0, 0, width, height)
    }
    fun draw(label: String) {
      val frame = Bitmap.createBitmap(host.width, host.height, Bitmap.Config.ARGB_8888)
      frames.add(frame)
      val time = System.currentTimeMillis()
      host.draw(Canvas(frame))
      Log.i(TAG, "$name $label time=$time")
    }
    try {
      onMain {
        mount()
        draw("initial")
        if (name == "impulse_demo_confetti_demo.rc") {
          val time = SystemClock.uptimeMillis()
          for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val tap = MotionEvent.obtain(time, time, action, width / 2f, height / 2f, 0)
            try {
              Log.i(TAG, "player touch $action consumed=${host.dispatchTouchEvent(tap)}")
            } finally {
              tap.recycle()
            }
          }
        }
        player.visibility = View.INVISIBLE
        if (name == "step_progress_arc.rc") {
          // The pinned demo stores the current and goal step counts as adjacent big-endian floats.
          require(digest == "7a1d7f7e3152703bd9c4369cf1f7d9e6d1fb2be193105ca2458125b325b681ea")
          val input = ByteBuffer.wrap(data)
          check(input.getFloat(172) == 7250f && input.getFloat(176) == 10000f)
          for (count in listOf(8000f, 9500f)) {
            views = document(ByteBuffer.wrap(data.copyOf()).putFloat(172, count).array())
            views.reapply(app, player)
            check(player.visibility == View.INVISIBLE)
            Log.i(TAG, "$name hidden steps=$count")
          }
        }
      }
      val clock = name.contains("clock")
      SystemClock.sleep(if (clock) 1250 else 80)
      onMain {
        player.visibility = View.VISIBLE
        draw("resume")
        host.removeAllViews()
        mount()
        draw("fresh")
      }
      SystemClock.sleep(if (clock) 1150 else 80)
      onMain { draw("next") }
      frames.forEachIndexed { index, bitmap ->
        File(output, "$index.png").outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        Log.i(TAG, "$name $index nonTransparent=${pixels.count { it ushr 24 != 0 }} hash=${pixels.contentHashCode()}")
      }
      val blank = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
      assertFalse("blank on resume", frames[1].sameAs(blank))
      assertFalse("blank on remount", frames[3].sameAs(blank))
      blank.recycle()
      if (name == "step_progress_arc.rc") {
        assertFalse("old progress retained", frames[0].sameAs(frames[1]))
        assertTrue("resume differs from updated document", frames[1].sameAs(frames[2]))
      }
      if (clock) {
        assertFalse("clock stale on resume", frames[0].sameAs(frames[1]))
        assertFalse("clock stale after remount", frames[2].sameAs(frames[3]))
      }
    } finally {
      onMain { host.removeAllViews() }
      frames.forEach { it.recycle() }
    }
  }

  private class FrameCounter(context: Context) : FrameLayout(context), ViewTreeObserver.OnDrawListener {
    var invalidations = 0
    var draws = 0
    override fun onDescendantInvalidated(child: View, target: View) {
      invalidations++
      super.onDescendantInvalidated(child, target)
    }

    // A child's hardware display list can update without re-recording its parent.
    override fun onDraw() {
      draws++
    }

    override fun onAttachedToWindow() {
      super.onAttachedToWindow()
      viewTreeObserver.addOnDrawListener(this)
    }

    override fun onDetachedFromWindow() {
      viewTreeObserver.removeOnDrawListener(this)
      super.onDetachedFromWindow()
    }
  }

  // Attach to a real ViewRoot without placing a window on the user's desktop.
  private fun checkWindow(app: Context, views: RemoteViews, width: Int, height: Int) {
    val display = requireNotNull(app.getSystemService(DisplayManager::class.java)).getDisplay(Display.DEFAULT_DISPLAY)
    var window: SurfaceControlViewHost? = null
    lateinit var counter: FrameCounter
    fun sample(label: String, offset: Int = 0, visible: Boolean = true): Int {
      onMain {
        counter.translationX = offset.toFloat()
        counter.visibility = if (visible) View.VISIBLE else View.INVISIBLE
      }
      SystemClock.sleep(90) // Exclude the visibility transition.
      onMain {
        counter.draws = 0
        counter.invalidations = 0
      }
      val start = SystemClock.elapsedRealtime()
      SystemClock.sleep(300)
      var draws = 0
      onMain {
        check(counter.isAttachedToWindow)
        val rect = Rect()
        val clippedWidth = if (counter.isShown && counter.getGlobalVisibleRect(rect)) rect.width() else 0
        check(clippedWidth == if (visible) width - offset else 0) { "$label clippedWidth=$clippedWidth" }
        draws = counter.draws
        val elapsed = SystemClock.elapsedRealtime() - start
        Log.i(TAG, "$label width=$clippedWidth ms=$elapsed invalidations=${counter.invalidations} draws=$draws")
        check(elapsed < 1000) { "Interrupted observation, repeat the probe" }
      }
      return draws
    }
    try {
      onMain {
        val context = app.createDisplayContext(display)
        val root = FrameLayout(context)
        counter = FrameCounter(context)
        val player = views.apply(context, counter)
        check(player.javaClass.name.endsWith("RemoteComposePlayer"))
        counter.addView(player)
        root.addView(counter)
        window = SurfaceControlViewHost(context, display, null as InputTransferToken?)
        requireNotNull(window).setView(root, width, height)
      }
      val initial = sample("visible")
      val partial = sample("partial", offset = width / 2)
      sample("outside", offset = width)
      val hidden = sample("hidden", offset = width, visible = false)
      val resumed = sample("resumed")
      assertTrue("continuous sample did not animate", initial > 1 && partial > 1 && resumed > 1)
      assertTrue("unexpected traversal in hidden window", hidden == 0)
    } finally {
      onMain { window?.release() }
    }
  }

  private companion object {
    const val TAG = "KeiHomeRcTest"
  }
}
