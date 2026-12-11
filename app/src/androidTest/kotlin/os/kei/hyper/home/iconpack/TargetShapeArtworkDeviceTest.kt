package os.kei.hyper.home.iconpack

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TargetShapeArtworkDeviceTest {
  private val square = NativeAdaptiveIconMask.fromPathData("square", "M0 0H100V100H0Z")
  private val circle = NativeAdaptiveIconMask.fromPathData("circle",
    "M50 0 A50 50 0 1 1 50 100 A50 50 0 1 1 50 0Z")

  @Test fun adaptiveBackgroundIsRecoverableBeforeFinalMask() {
    val source = AdaptiveIconDrawable(ColorDrawable(Color.BLUE), ColorDrawable(Color.TRANSPARENT))
    val squared = TargetShapeArtwork.original(source, 96, square)
    val rounded = TargetShapeArtwork.original(source, 96, circle)
    try {
      assertEquals(Color.BLUE, squared.getPixel(1, 1))
      assertEquals(Color.BLUE, squared.getPixel(48, 48))
      assertEquals(Color.TRANSPARENT, rounded.getPixel(0, 0))
      assertEquals(Color.BLUE, rounded.getPixel(48, 48))
    } finally { squared.recycle(); rounded.recycle() }
  }

  @Test fun legacyTransparentGlyphGetsPlateInsideMaskOnly() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val source = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    Canvas(source).drawCircle(48f, 48f, 16f, Paint().apply { color = Color.BLUE })
    val drawable = BitmapDrawable(context.resources, source)
    val output = TargetShapeArtwork.original(drawable, 96, circle)
    try {
      assertEquals(Color.TRANSPARENT, output.getPixel(0, 0))
      assertEquals(TargetShapeArtwork.legacyPlate, output.getPixel(48, 10))
      assertEquals(Color.BLUE, output.getPixel(48, 48))
      assertEquals(Color.TRANSPARENT, source.getPixel(48, 10))
    } finally { output.recycle(); source.recycle() }
  }

  @Test fun colorOsExplicitShapeFillsLegacyGlyphButDefaultDoesNot() {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val source = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
    Canvas(source).drawCircle(48f, 48f, 16f, Paint().apply { color = Color.BLUE })
    val default = ColorOsFallbackRenderer(context).rasterize(BitmapDrawable(context.resources, source), false, 96)
    val explicit = ColorOsFallbackRenderer(context, forceLegacyGlyphPlate = true)
      .rasterize(BitmapDrawable(context.resources, source), false, 96)
    try {
      assertEquals(Color.TRANSPARENT, default.getPixel(0, 0))
      assertEquals(255, Color.alpha(explicit.getPixel(0, 0)))
      assertEquals(Color.BLUE, explicit.getPixel(48, 48))
    } finally { default.recycle(); explicit.recycle(); source.recycle() }
  }

  @Test fun oldArchivesAndOffDoNotChangePreservationSemantics() {
    val digest = "custom-" + "a".repeat(64)
    val new = IconGenerationManifest(schemaVersion = IconGenerationManifest.CURRENT_SCHEMA,
      completeSystemIconConfig = true, iconMaskIdentity = digest)
    assertTrue(IconGenerationManifest.decode(new.encode()).appliesMaskToOriginals)
    assertFalse(new.copy(schemaVersion = 34).appliesMaskToOriginals)
    assertFalse(new.copy(iconMaskIdentity = IconMaskPolicy.DEFAULT_IDENTITY).appliesMaskToOriginals)
  }
}
