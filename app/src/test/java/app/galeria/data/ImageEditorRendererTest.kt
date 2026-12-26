package app.galeria.data

import android.graphics.Bitmap
import android.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageEditorRendererTest {
    @Test
    fun pixelatesOnlyTheSelectedMosaicRegion() {
        val source = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888).apply {
            for (x in 0 until 8) for (y in 0 until 8) setPixel(x, y, if (x < 4) Color.RED else Color.BLUE)
        }
        val mosaic = MosaicRegion(CropSpec(0.25f, 0f, 0.75f, 1f), blockFraction = 1f)

        val edited = ImageEditorRenderer.render(source, ImageEditState(mosaics = listOf(mosaic)))

        assertEquals(Color.RED, edited.getPixel(0, 0))
        assertEquals(127, Color.red(edited.getPixel(4, 0)))
        assertEquals(127, Color.blue(edited.getPixel(4, 0)))
        assertEquals(0, Color.green(edited.getPixel(4, 0)))
    }

    @Test
    fun rendersATextOverlay() {
        val source = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val overlay = TextOverlay("H", 0.1f, 0.8f, Color.RED, 0.7f)

        val edited = ImageEditorRenderer.render(source, ImageEditState(texts = listOf(overlay)))

        assertTrue((0 until edited.width).any { x ->
            (0 until edited.height).any { y ->
                val color = edited.getPixel(x, y)
                Color.red(color) == 255 && Color.green(color) == 0 && Color.blue(color) == 0
            }
        })
    }

    @Test
    fun drawsAFreehandStrokeOverTheImage() {
        val source = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        val stroke = DrawingStroke(
            points = listOf(NormalizedPoint(0f, 0f), NormalizedPoint(1f, 1f)),
            color = Color.RED,
            widthFraction = 0.1f,
        )

        val edited = ImageEditorRenderer.render(source, ImageEditState(drawings = listOf(stroke)))

        assertEquals(Color.RED, edited.getPixel(10, 10))
    }

    @Test
    fun keepsOriginalColorsWhenFilterIntensityIsZero() {
        val source = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.rgb(10, 100, 200))

        val result = ImageEditorRenderer.render(source, ImageEditState(filter = ImageFilter.MONO, filterIntensity = 0f))

        assertEquals(Color.rgb(10, 100, 200), result.getPixel(0, 0))
    }

    @Test
    fun removesColorWhenSaturationIsZero() {
        val source = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.rgb(10, 100, 200))

        val result = ImageEditorRenderer.render(source, ImageEditState(saturation = 0f))
        val pixel = result.getPixel(0, 0)

        assertEquals(Color.red(pixel), Color.green(pixel))
        assertEquals(Color.green(pixel), Color.blue(pixel))
    }

    @Test
    fun increasesRedOverBlueWithPositiveWarmth() {
        val source = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.rgb(100, 100, 100))

        val result = ImageEditorRenderer.render(source, ImageEditState(warmth = 100f))
        val pixel = result.getPixel(0, 0)

        assertTrue(Color.red(pixel) > Color.blue(pixel))
    }

    @Test
    fun cropsTheSelectedNormalizedRegion() {
        val source = Bitmap.createBitmap(4, 2, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.RED)
            for (x in 2..3) for (y in 0..1) setPixel(x, y, Color.BLUE)
        }

        val cropped = ImageEditorRenderer.render(
            source,
            ImageEditState(crop = CropSpec(0.5f, 0f, 1f, 1f)),
        )

        assertEquals(2, cropped.width)
        assertEquals(2, cropped.height)
        assertEquals(Color.BLUE, cropped.getPixel(0, 0))
    }

    @Test
    fun drawsABorderWithoutChangingTheImageSize() {
        val source = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }

        val edited = ImageEditorRenderer.render(
            source,
            ImageEditState(border = BorderSpec(widthFraction = 0.1f, color = Color.RED)),
        )

        assertEquals(20, edited.width)
        assertEquals(20, edited.height)
        assertEquals(Color.RED, edited.getPixel(0, 0))
        assertEquals(Color.RED, edited.getPixel(19, 19))
        assertEquals(Color.BLUE, edited.getPixel(10, 10))
    }

    @Test
    fun rendersALunarNightComposition() {
        val source = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }

        val edited = ImageEditorRenderer.render(
            source,
            ImageEditState(watermark = WatermarkSpec("Noche lunar", lunar = true)),
        )

        assertEquals(Color.WHITE, edited.getPixel(18, 352))
        assertEquals(Color.BLUE, edited.getPixel(45, 346))
    }

    @Test
    fun rendersACustomWatermark() {
        val source = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }

        val edited = ImageEditorRenderer.render(source, ImageEditState(watermark = WatermarkSpec("Galeria")))

        assertEquals(400, edited.width)
        assertEquals(400, edited.height)
        assertTrue((0 until edited.width).any { x ->
            (0 until edited.height).any { y -> edited.getPixel(x, y) == Color.WHITE }
        })
    }

    @Test
    fun rotatesFlipsAndAppliesMonochrome() {
        val source = Bitmap.createBitmap(2, 1, Bitmap.Config.ARGB_8888).apply {
            setPixel(0, 0, Color.RED)
            setPixel(1, 0, Color.BLUE)
        }

        val rotated = ImageEditorRenderer.render(source, ImageEditState(rotationDegrees = 90))
        assertEquals(1, rotated.width)
        assertEquals(2, rotated.height)

        val flipped = ImageEditorRenderer.render(source, ImageEditState(flipHorizontal = true))
        assertEquals(Color.BLUE, flipped.getPixel(0, 0))
        assertEquals(Color.RED, flipped.getPixel(1, 0))

        val mono = ImageEditorRenderer.render(source, ImageEditState(filter = ImageFilter.MONO))
        val color = mono.getPixel(0, 0)
        assertEquals(Color.red(color), Color.green(color))
        assertEquals(Color.green(color), Color.blue(color))
        assertTrue(Color.red(color) > 0)
    }

    @Test
    fun mosaicBlocksKeepTheirRelativeSizeAtHigherResolution() {
        val state = ImageEditState(mosaics = listOf(MosaicRegion(CropSpec(0f, 0f, 1f, 1f))))

        val small = ImageEditorRenderer.render(horizontalRamp(1024, 64), state)
        val large = ImageEditorRenderer.render(horizontalRamp(4096, 256), state)

        assertEquals(1f / 64f, firstBlockWidth(small) / small.width.toFloat(), 0.001f)
        assertEquals(1f / 64f, firstBlockWidth(large) / large.width.toFloat(), 0.001f)
    }

    @Test
    fun watermarkShadowKeepsItsRelativeSizeAtHigherResolution() {
        val state = ImageEditState(watermark = WatermarkSpec("Galeria"))

        val small = shadowShare(ImageEditorRenderer.render(whiteBitmap(1024, 768), state))
        val large = shadowShare(ImageEditorRenderer.render(whiteBitmap(4096, 3072), state))

        assertTrue("The watermark must cast a shadow", small > 0.0)
        // Blur density varies a little with resolution. A shadow fixed in pixels gives about 0.26.
        assertEquals(1.0, large / small, 0.25)
    }

    @Test
    fun fullEditKeepsRelativeGeometryAtHigherResolution() {
        val state = ImageEditState(
            rotationDegrees = 90,
            flipHorizontal = true,
            filter = ImageFilter.SEPIA,
            crop = CropSpec(0.125f, 0.25f, 0.875f, 0.75f),
            drawings = listOf(DrawingStroke(listOf(NormalizedPoint(0.2f, 0.2f), NormalizedPoint(0.8f, 0.4f)), Color.RED)),
            texts = listOf(TextOverlay("Hola", 0.1f, 0.6f, Color.GREEN)),
            mosaics = listOf(MosaicRegion(CropSpec(0.5f, 0.5f, 0.9f, 0.9f), blockFraction = 0.1f)),
            border = BorderSpec(0.03f, Color.WHITE),
            watermark = WatermarkSpec("Luna", lunar = true),
        )

        val small = ImageEditorRenderer.render(horizontalRamp(512, 384), state)
        val large = ImageEditorRenderer.render(horizontalRamp(2048, 1536), state)

        assertEquals(small.width * 4, large.width)
        assertEquals(small.height * 4, large.height)
        // Halving twice averages every pixel. A single bilinear step would skip some.
        val half = Bitmap.createScaledBitmap(large, small.width * 2, small.height * 2, true)
        val reduced = Bitmap.createScaledBitmap(half, small.width, small.height, true)
        val expected = pixels(small)
        val actual = pixels(reduced)
        val different = expected.indices.count { index ->
            maxOf(
                kotlin.math.abs(Color.red(expected[index]) - Color.red(actual[index])),
                kotlin.math.abs(Color.green(expected[index]) - Color.green(actual[index])),
                kotlin.math.abs(Color.blue(expected[index]) - Color.blue(actual[index])),
            ) > 64
        }
        assertTrue("$different of ${expected.size} pixels moved", different < expected.size * 0.01)
    }

    // Regression guards: these stages were already proportional before the full-resolution export.
    @Test
    fun textKeepsItsRelativeGeometryAtHigherResolution() =
        assertSameRelativeGeometry(ImageEditState(texts = listOf(TextOverlay("Hola", 0.08f, 0.85f, Color.WHITE, 0.12f))))

    @Test
    fun strokeKeepsItsRelativeGeometryAtHigherResolution() {
        val points = listOf(NormalizedPoint(0.2f, 0.3f), NormalizedPoint(0.5f, 0.7f), NormalizedPoint(0.8f, 0.4f))
        assertSameRelativeGeometry(ImageEditState(drawings = listOf(DrawingStroke(points, Color.WHITE))))
    }

    @Test
    fun borderKeepsItsRelativeGeometryAtHigherResolution() =
        assertSameRelativeGeometry(ImageEditState(border = BorderSpec(0.125f, Color.WHITE)))

    @Test
    fun watermarkKeepsItsRelativeGeometryAtHigherResolution() =
        assertSameRelativeGeometry(ImageEditState(watermark = WatermarkSpec("Luna", lunar = true)))

    // Regression guard: render never recycled anything before the export started freeing its stages.
    @Test
    fun neverRecyclesTheCallersBitmap() {
        val source = horizontalRamp(64, 32)

        listOf(
            ImageEditState(),
            ImageEditState(rotationDegrees = 90),
            ImageEditState(crop = CropSpec(0f, 0f, 1f, 1f)),
            ImageEditState(rotationDegrees = 90, crop = CropSpec(0f, 0f, 0.5f, 0.5f)),
        ).forEach { state ->
            val output = ImageEditorRenderer.render(source, state)
            assertTrue(!source.isRecycled && !output.isRecycled)
        }
    }

    /** Compares where white marks land on a black image, and how much of it they cover. */
    private fun assertSameRelativeGeometry(state: ImageEditState) {
        val small = markGeometry(ImageEditorRenderer.render(blackBitmap(800, 600), state))
        val large = markGeometry(ImageEditorRenderer.render(blackBitmap(3200, 2400), state))

        assertTrue("The edit must leave a mark", small.coverage > 0.0)
        assertEquals("coverage", 1.0, large.coverage / small.coverage, 0.02)
        // One and a half pixels of the small image.
        assertEquals("left", small.left, large.left, 1.5 / 800)
        assertEquals("right", small.right, large.right, 1.5 / 800)
        assertEquals("top", small.top, large.top, 1.5 / 600)
        assertEquals("bottom", small.bottom, large.bottom, 1.5 / 600)
    }

    private class MarkGeometry(
        val coverage: Double,
        val left: Double,
        val right: Double,
        val top: Double,
        val bottom: Double,
    )

    private fun markGeometry(bitmap: Bitmap): MarkGeometry {
        val levels = pixels(bitmap).map { Color.red(it) }
        val marked = levels.indices.filter { levels[it] > 127 }
        val columns = marked.map { it % bitmap.width }
        val rows = marked.map { it / bitmap.width }
        return MarkGeometry(
            coverage = levels.sumOf { it.toLong() } / 255.0 / levels.size,
            left = columns.min() / bitmap.width.toDouble(),
            right = (columns.max() + 1) / bitmap.width.toDouble(),
            top = rows.min() / bitmap.height.toDouble(),
            bottom = (rows.max() + 1) / bitmap.height.toDouble(),
        )
    }

    private fun blackBitmap(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }

    private fun horizontalRamp(width: Int, height: Int): Bitmap {
        val row = IntArray(width) { x -> (x * 255 / (width - 1)).let { Color.rgb(it, it, it) } }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            for (y in 0 until height) setPixels(row, 0, width, 0, y, width, 1)
        }
    }

    private fun whiteBitmap(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }

    private fun pixels(bitmap: Bitmap): IntArray =
        IntArray(bitmap.width * bitmap.height).also {
            bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        }

    private fun firstBlockWidth(bitmap: Bitmap): Int {
        val first = bitmap.getPixel(0, 0)
        return (0 until bitmap.width).first { bitmap.getPixel(it, 0) != first }
    }

    private fun shadowShare(bitmap: Bitmap): Double =
        pixels(bitmap).sumOf { 255 - Color.red(it) } / 255.0 / (bitmap.width.toDouble() * bitmap.height)
}
