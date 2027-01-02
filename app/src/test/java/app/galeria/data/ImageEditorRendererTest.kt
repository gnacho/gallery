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
    fun aQuarterTurnAndACropCopyThePixelsAsTheyAre() {
        val source = noise(40, 30)
        val edited = ImageEditorRenderer.render(source, ImageEditState(90, crop = CropSpec(0.2f, 0.1f, 0.8f, 0.9f)))

        assertEquals(18, edited.width)
        assertEquals(32, edited.height)
        for (x in 0 until edited.width) for (y in 0 until edited.height) {
            assertEquals(source.getPixel(y + 4, 29 - (x + 6)), edited.getPixel(x, y))
        }
    }

    @Test
    fun straighteningLeavesNoEmptyOrDarkPixels() {
        val source = whiteBitmap(301, 200)
        for (degrees in listOf(-45f, -3f, 0.1f, 20f, 45f)) {
            val edited = ImageEditorRenderer.render(source, ImageEditState(straighten = degrees))
            assertTrue("$degrees", pixels(edited).all { it == Color.WHITE })
        }
    }

    @Test
    fun aPositiveAngleTurnsThePhotoClockwise() {
        val source = blackBitmap(200, 200).apply { for (x in 0 until 200) for (y in 98..101) setPixel(x, y, Color.WHITE) }
        val edited = ImageEditorRenderer.render(source, ImageEditState(straighten = 10f))
        val x = edited.width - 10
        val line = (0 until edited.height).first { Color.red(edited.getPixel(x, it)) > 127 }
        assertTrue("$line of ${edited.height}", line > edited.height / 2 + 5)
    }

    @Test
    fun aMosaicStaysOnWhatItHidesAfterACropAndATurn() {
        val source = noise(200, 200)
        val mosaic = MosaicRegion(CropSpec(0.5f, 0.5f, 0.7f, 0.7f), blockFraction = 0.1f)
        val whole = ImageEditorRenderer.render(source, ImageEditState(mosaics = listOf(mosaic)))
        assertEquals(whole.getPixel(101, 101), whole.getPixel(118, 118))

        val edited = ImageEditorRenderer.render(
            source,
            ImageEditState(rotationDegrees = 180, crop = CropSpec(0.2f, 0.2f, 0.6f, 0.6f), mosaics = listOf(mosaic)),
        )
        // The pixel (110, 110) of the photo.
        assertEquals(whole.getPixel(110, 110), edited.getPixel(49, 49))
    }

    @Test
    fun highlightsAndShadowsChangeTheirTonesAndKeepTheOrder() {
        fun level(before: Int, state: ImageEditState) = Color.red(
            ImageEditorRenderer.render(
                Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(before, before, before)) },
                state,
            ).getPixel(0, 0),
        )
        assertTrue(level(60, ImageEditState(shadows = 100f)) > 90)
        assertTrue(level(60, ImageEditState(shadows = -100f)) < 40)
        assertEquals(230f, level(230, ImageEditState(shadows = 100f)).toFloat(), 4f)
        assertTrue(level(190, ImageEditState(highlights = -100f)) < 160)
        assertTrue(level(190, ImageEditState(highlights = 100f)) > 205)
        assertEquals(25f, level(25, ImageEditState(highlights = -100f)).toFloat(), 4f)
        for (highlights in listOf(-100f, 0f, 100f)) for (shadows in listOf(-100f, 0f, 100f)) {
            val levels = PixelAdjuster.toneGains(highlights, shadows).mapIndexed { level, gain -> level * gain }
            assertTrue("$highlights $shadows", levels.zipWithNext().all { (a, b) -> b >= a })
            assertEquals(255f, levels.last(), 0.01f)
        }
    }

    @Test
    fun tintGoesFromGreenToMagenta() {
        val source = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(120, 120, 120)) }
        val magenta = ImageEditorRenderer.render(source, ImageEditState(tint = 100f)).getPixel(0, 0)
        val green = ImageEditorRenderer.render(source, ImageEditState(tint = -100f)).getPixel(0, 0)
        assertTrue(Color.green(magenta) < Color.red(magenta) && Color.red(magenta) == Color.blue(magenta))
        assertTrue(Color.green(green) > Color.red(green))
    }

    @Test
    fun blackAndWhiteIsGradualAndNeutralOverOtherColors() {
        val source = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 100, 50)) }
        fun spread(amount: Float): Int {
            val color = ImageEditorRenderer.render(source, ImageEditState(blackAndWhite = amount, warmth = 30f)).getPixel(0, 0)
            return Color.red(color) - Color.blue(color)
        }
        assertEquals(0, spread(100f))
        assertTrue(spread(50f) in 1 until spread(0f))
    }

    @Test
    fun sharpnessRaisesAnEdgeAndLeavesPlainAreas() {
        val source = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888).apply {
            for (x in 0 until 20) for (y in 0 until 20) setPixel(x, y, if (x < 10) Color.rgb(100, 100, 100) else Color.rgb(150, 150, 150))
        }
        val edited = ImageEditorRenderer.render(source, ImageEditState(sharpness = 100f))
        assertTrue(Color.red(edited.getPixel(9, 10)) < 90)
        assertTrue(Color.red(edited.getPixel(10, 10)) > 160)
        for (y in listOf(0, 10, 19)) {
            assertEquals(Color.rgb(100, 100, 100), edited.getPixel(0, y))
            assertEquals(Color.rgb(150, 150, 150), edited.getPixel(19, y))
        }
    }

    @Test
    fun adjustmentsLookTheSameOnThePreviewAndOnThePhoto() {
        val state = ImageEditState(
            straighten = 6f,
            brightness = 10f,
            contrast = 1.2f,
            highlights = -60f,
            shadows = 70f,
            saturation = 1.3f,
            warmth = 20f,
            tint = -15f,
            sharpness = 80f,
            blackAndWhite = 20f,
            crop = CropSpec(0.1f, 0.2f, 0.9f, 0.9f),
        )
        val small = ImageEditorRenderer.render(horizontalRamp(2048, 256), state)
        val large = ImageEditorRenderer.render(horizontalRamp(4096, 512), state)
        for (x in listOf(0.1f, 0.3f, 0.5f, 0.7f, 0.9f)) for (y in listOf(0.2f, 0.8f)) {
            val a = small.getPixel((x * small.width).toInt(), (y * small.height).toInt())
            val b = large.getPixel((x * large.width).toInt(), (y * large.height).toInt())
            assertEquals(Color.red(a).toFloat(), Color.red(b).toFloat(), 2f)
            assertEquals(Color.green(a).toFloat(), Color.green(b).toFloat(), 2f)
            assertEquals(Color.blue(a).toFloat(), Color.blue(b).toFloat(), 2f)
        }
    }

    @Test
    fun autoOnlyCorrectsAPhotoThatNeedsIt() {
        val balanced = AutoAdjust.of(horizontalRamp(256, 4))
        assertEquals(1f, balanced.contrast, 0.01f)
        assertEquals(0f, balanced.brightness, 2f)
        assertEquals(AutoAdjust.NONE, AutoAdjust.of(whiteBitmap(20, 20)))

        val dull = AutoAdjust.of(IntArray(256) { if (it in 20..110) 10 else 0 })
        assertTrue(dull.contrast > 1.3f && dull.brightness > 0f)
        assertEquals(dull, AutoAdjust.of(IntArray(256) { if (it in 20..110) 10 else 0 }))
        assertTrue(dull.isIn(dull.applyTo(ImageEditState(warmth = 5f))))
        assertTrue(AutoAdjust.NONE.isIn(ImageEditState()))
    }

    @Test
    fun everyShapeIsDrawnWhereItWasDragged() {
        fun drawn(shape: StrokeShape): Bitmap {
            val geometry = EditGeometry(200, 100, ImageEditState())
            val stroke = geometry.stroke(listOf(NormalizedPoint(0.2f, 0.2f), NormalizedPoint(0.8f, 0.8f)), Color.WHITE, 0.04f, shape)
            return ImageEditorRenderer.render(blackBitmap(200, 100), ImageEditState(drawings = listOfNotNull(stroke)))
        }
        fun Bitmap.marked(x: Int, y: Int) = Color.red(getPixel(x, y)) > 200
        for (shape in listOf(StrokeShape.LINE, StrokeShape.ARROW)) {
            assertTrue("$shape", drawn(shape).marked(100, 50) && !drawn(shape).marked(160, 20))
        }
        assertTrue(shareOfWhite(drawn(StrokeShape.ARROW)) > shareOfWhite(drawn(StrokeShape.LINE)) * 1.05)
        drawn(StrokeShape.RECTANGLE).run { assertTrue(marked(40, 20) && marked(160, 20) && marked(100, 80) && !marked(100, 50)) }
        drawn(StrokeShape.CIRCLE).run { assertTrue(marked(100, 20) && marked(40, 50) && !marked(41, 21) && !marked(100, 50)) }
    }

    @Test
    fun theEraserOnlyTakesAwayTheStrokesBeforeIt() {
        val line = { x: Float, color: Int -> DrawingStroke(listOf(NormalizedPoint(x, 0f), NormalizedPoint(x, 1f)), color, 0.1f) }
        val across = DrawingStroke(listOf(NormalizedPoint(0f, 0.5f), NormalizedPoint(1f, 0.5f)), 0, 0.2f, eraser = true)
        // Taller than a band of the layer.
        val source = Bitmap.createBitmap(100, 1200, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val edited = ImageEditorRenderer.render(
            source,
            ImageEditState(drawings = listOf(line(0.25f, Color.RED), across, line(0.75f, Color.GREEN))),
        )
        assertEquals(Color.BLUE, edited.getPixel(25, 600))
        assertEquals(Color.GREEN, edited.getPixel(75, 600))
        for (y in listOf(10, 511, 512, 1190)) assertEquals(Color.RED, edited.getPixel(25, y))
    }

    @Test
    fun blurKeepsTheAreaSharpAndHidesTheRest() {
        val source = noise(300, 200)
        for (linear in listOf(false, true)) {
            val edited = ImageEditorRenderer.render(source, ImageEditState(blur = BlurSpec(linear, radiusFraction = 0.2f)))
            assertEquals(source.getPixel(150, 100), edited.getPixel(150, 100))
            assertTrue("$linear", contrast(edited, 0, 0) < contrast(source, 0, 0) / 4)
            // The band goes from side to side and the circle does not.
            assertEquals(linear, source.getPixel(5, 100) == edited.getPixel(5, 100))
        }
        val upright = ImageEditorRenderer.render(
            source,
            ImageEditState(blur = BlurSpec(linear = true, radiusFraction = 0.2f, rotation = 90f)),
        )
        assertEquals(source.getPixel(150, 5), upright.getPixel(150, 5))
    }

    @Test
    fun aBlurStaysOnWhatItHidesAfterACropAndATurn() {
        val source = noise(200, 200)
        val blur = BlurSpec(linear = false, x = 0.2f, y = 0.2f, radiusFraction = 0.1f)
        val whole = ImageEditorRenderer.render(source, ImageEditState(blur = blur))
        val edited = ImageEditorRenderer.render(source, ImageEditState(180, crop = CropSpec(0.2f, 0.2f, 0.6f, 0.6f), blur = blur))
        for (at in listOf(85, 110, 150)) assertEquals(whole.getPixel(at, at), edited.getPixel(159 - at, 159 - at))
    }

    /** Otherwise the blur would bring back the colors that the blocks average away. */
    @Test
    fun aMosaicIsStillHiddenUnderABlur() {
        val source = blackBitmap(400, 400).apply { for (x in 200 until 400) for (y in 0 until 400) setPixel(x, y, Color.WHITE) }
        val edited = ImageEditorRenderer.render(
            source,
            ImageEditState(
                mosaics = listOf(MosaicRegion(CropSpec(0f, 0f, 1f, 1f), blockFraction = 1f)),
                blur = BlurSpec(linear = false, x = 0f, y = 0f, radiusFraction = 0.05f, intensity = 0f),
            ),
        )
        assertEquals(Color.red(edited.getPixel(100, 300)).toFloat(), Color.red(edited.getPixel(300, 300)).toFloat(), 2f)
    }

    @Test
    fun blurLooksTheSameOnThePreviewAndOnThePhoto() {
        val state = ImageEditState(blur = BlurSpec(linear = false, x = 0.3f, y = 0.4f, radiusFraction = 0.2f, intensity = 1f))
        fun checks(width: Int, height: Int) = blackBitmap(width, height).apply {
            val side = width / 16
            for (x in 0 until width) for (y in 0 until height) if ((x / side + y / side) % 2 == 0) setPixel(x, y, Color.WHITE)
        }
        val small = ImageEditorRenderer.render(checks(1024, 768), state)
        val large = ImageEditorRenderer.render(checks(3072, 2304), state)
        for (x in 1..15) for (y in 1..11) {
            val a = small.getPixel(x * 64 + 32, y * 64 + 32)
            val b = large.getPixel(x * 192 + 96, y * 192 + 96)
            assertEquals("$x $y", Color.red(a).toFloat(), Color.red(b).toFloat(), 4f)
        }
    }

    @Test
    fun aTextCanStillBeReadAfterMirroringThePhoto() {
        val text = TextOverlay("L", 0.5f, 0.5f, Color.WHITE, 0.8f)
        val state = ImageEditState(texts = listOf(text))
        val expected = ImageEditorRenderer.render(blackBitmap(200, 200), state)
        for (mirrored in listOf(state.toggleFlip(), state.toggleVerticalFlip())) {
            val edited = ImageEditorRenderer.render(blackBitmap(200, 200), mirrored)
            val different = pixels(expected).zip(pixels(edited)).count { (a, b) -> kotlin.math.abs(Color.red(a) - Color.red(b)) > 64 }
            assertTrue("$different", different < 200)
        }
        val sticker = state.copy(texts = listOf(text.copy(sticker = true)))
        val edited = pixels(ImageEditorRenderer.render(blackBitmap(200, 200), sticker.toggleFlip()))
        assertTrue(pixels(expected).zip(edited.asIterable()).count { (a, b) -> kotlin.math.abs(Color.red(a) - Color.red(b)) > 64 } > 1000)
    }

    @Test
    fun everyFrameLeavesTheMiddleAlone() {
        val share = FrameStyle.entries.associateWith { style ->
            val edited = ImageEditorRenderer.render(blackBitmap(200, 100), ImageEditState(border = BorderSpec(0.1f, Color.WHITE, style)))
            assertEquals(style.name, Color.BLACK, edited.getPixel(100, 50))
            shareOfWhite(edited)
        }
        assertEquals(FrameStyle.entries.size, share.values.toSet().size)
        assertTrue(share.values.all { it > 0.02 })
    }

    private fun shareOfWhite(bitmap: Bitmap): Double = pixels(bitmap).average { Color.red(it) / 255.0 }

    private fun IntArray.average(value: (Int) -> Double) = sumOf(value) / size

    /** How much the next pixels differ in a square of 20. */
    private fun contrast(bitmap: Bitmap, left: Int, top: Int): Int = (top until top + 20).sumOf { y ->
        (left until left + 20).sumOf { x -> kotlin.math.abs(Color.red(bitmap.getPixel(x, y)) - Color.red(bitmap.getPixel(x + 1, y))) }
    }

    private fun noise(width: Int, height: Int): Bitmap {
        val random = java.util.Random(7)
        val colors = IntArray(width * height) { Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) }
        return Bitmap.createBitmap(colors, width, height, Bitmap.Config.ARGB_8888)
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
    fun shapesAndTheEraserKeepTheirRelativeGeometryAtHigherResolution() {
        val corners = listOf(0.2f to 0.3f, 0.8f to 0.3f, 0.8f to 0.7f, 0.2f to 0.7f).map { (x, y) -> NormalizedPoint(x, y) }
        val eraser = DrawingStroke(listOf(NormalizedPoint(0.5f, 0.1f), NormalizedPoint(0.5f, 0.9f)), 0, 0.05f, eraser = true)
        for (shape in StrokeShape.entries) {
            val stroke = DrawingStroke(corners.take(shape.points ?: 4), Color.WHITE, 0.03f, shape)
            assertSameRelativeGeometry(ImageEditState(drawings = listOf(stroke, eraser)))
        }
    }

    @Test
    fun framesKeepTheirRelativeGeometryAtHigherResolution() = FrameStyle.entries.forEach {
        assertSameRelativeGeometry(ImageEditState(border = BorderSpec(0.05f, Color.WHITE, it)))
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
