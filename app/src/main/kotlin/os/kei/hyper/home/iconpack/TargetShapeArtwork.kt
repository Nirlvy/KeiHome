package os.kei.hyper.home.iconpack

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable

/** Explicit destination geometry: compose original layers before applying any outer mask. */
internal object TargetShapeArtwork {
  // A neutral fallback plate, not a tint of the source pixels.
  val legacyPlate: Int = 0xfffbfbfb.toInt()

  fun unmaskedAdaptive(drawable: AdaptiveIconDrawable, size: Int): Bitmap {
    require(size in 1..2048)
    val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    try {
      val canvas = Canvas(output)
      // Match Android's opaque underpaint; keep the original background above it.
      canvas.drawColor(Color.BLACK)
      val bounds = NativeLayerViewport.bounds(Rect(0, 0, size, size))
      drawable.background?.let { DrawableViewport.draw(canvas, it, bounds) }
      drawable.foreground?.let { DrawableViewport.draw(canvas, it, bounds) }
      return output
    } catch (failure: Throwable) {
      output.recycle()
      throw failure
    }
  }

  /** Only raw APK legacy glyphs receive a plate. Pack-authored transparent PNGs do not. */
  fun original(drawable: Drawable, size: Int, mask: NativeAdaptiveIconMask,
    check: () -> Unit = {}): Bitmap {
    check()
    val raw = if (drawable is AdaptiveIconDrawable) unmaskedAdaptive(drawable, size)
      else OriginalAppIcons.rasterize(drawable, size)
    try {
      check()
      if (drawable !is AdaptiveIconDrawable && size >= 5) {
        val pixels = IntArray(size * size)
        raw.getPixels(pixels, 0, size, 0, 0, size, size)
        val kind = ColorOsFlatArtworkGeometry.classify(pixels, size, size).kind
        if (kind == ColorOsFlatArtworkGeometry.FlatKind.TRANSPARENT_GLYPH &&
          pixels.any { Color.alpha(it) != 0 }) {
          // Underpaint preserves the original glyph colors and coverage.
          Canvas(raw).drawColor(legacyPlate, android.graphics.PorterDuff.Mode.DST_OVER)
        }
      }
      return IconMaskPolicy.clipIfExceeds(raw, mask, check)
    } catch (failure: Throwable) {
      raw.recycle()
      throw failure
    }
  }
}
