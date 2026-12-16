package os.kei.hyper.home.iconpack

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Animatable
import android.graphics.drawable.Drawable
import java.io.ByteArrayOutputStream

internal enum class AdaptiveShape { SYSTEM, HYPER, CIRCLE }

internal data class AdaptiveEdit(val shape: AdaptiveShape, val percent: Int) {
  init { require(percent in 65..120) }
  val key get() = "${shape.name}:$percent"

  companion object {
    const val SOURCE = "keihome:adaptive-edit-v1"

    fun from(selection: CustomIconSelection?): AdaptiveEdit? {
      if (selection?.sourceId != SOURCE) return null
      val fields = selection.sourceEntry.split(':')
      if (fields.size != 2) return null
      val shape = AdaptiveShape.entries.find { it.name == fields.first() } ?: return null
      val percent = fields.last().toIntOrNull()?.takeIf { it in 65..120 } ?: return null
      return AdaptiveEdit(shape, percent)
    }
  }
}

internal fun AdaptiveShape.mask(): NativeAdaptiveIconMask = when (this) {
  AdaptiveShape.SYSTEM -> OriginalIconShape.mask
  AdaptiveShape.HYPER -> NativeAdaptiveIconMask.fromPathData("hyper", NativeAdaptiveIconMask.HYPER_OS4_PATH_DATA)
  AdaptiveShape.CIRCLE -> NativeAdaptiveIconMask.fromPathData("circle", "M50,0 A50,50 0 1,1 50,100 A50,50 0 1,1 50,0 Z")
}

/** Always take both layers from the untouched APK. Keep Android's adaptive inset and scale only the glyph. */
internal fun AdaptiveEdit.render(drawable: Drawable, size: Int): Bitmap? {
  val icon = drawable as? AdaptiveIconDrawable ?: return null
  val base = icon.background ?: return null
  val glyph = icon.foreground ?: return null
  if (base is Animatable || glyph is Animatable) return null
  icon.setBounds(0, 0, size, size)
  val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
  try {
    val canvas = Canvas(bitmap)
    base.draw(canvas)
    canvas.scale(percent / 100f, percent / 100f, size / 2f, size / 2f)
    glyph.draw(canvas)
    return IconMaskPolicy.clip(bitmap, shape.mask()).also { if (it !== bitmap) bitmap.recycle() }
  } catch (failure: Exception) {
    bitmap.recycle()
    throw failure
  }
}

internal fun adaptiveEditResources(light: Bitmap, dark: Bitmap): Map<String, ByteArray> {
  fun png(bitmap: Bitmap) = ByteArrayOutputStream().use {
    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
    it.toByteArray()
  }
  return NativeDayNightIcon.artworkEntries("custom.icon", png(light), png(dark))
}
