package app.galeria.data

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CropGeometryTest {
    private val angles = listOf(-45f, -30f, -7.3f, 0f, 0.1f, 12f, 45f)

    @Test
    fun aStraightenedCropHasNoEmptyCorners() {
        for (degrees in angles) {
            val crop = CropGeometry(W, H, degrees)
            listOf(null, CropSpec(0f, 0f, 0.3f, 0.3f), CropSpec(0.6f, 0.1f, 1f, 0.9f), CropSpec(0f, 0.45f, 1f, 0.55f)).forEach {
                assertInside(crop.fit(crop.frame(it)), degrees)
            }
        }
    }

    @Test
    fun theAngleKeepsTheProportionsAndGoesBackToTheWholePhoto() {
        val fitted = CropGeometry(W, H, 20f).run { fit(whole) }
        assertEquals(W / H, fitted.width / fitted.height, 0.001f)
        assertTrue(fitted.width < W)

        val state = ImageEditState(straighten = 20f)
        assertEquals(CropFrame(W / 2, H / 2, W, H), EditGeometry(4000, 3000, state.copy(straighten = 0f)).frame)
    }

    @Test
    fun everyRatioGivesItsProportions() {
        mapOf(
            CropRatio.ORIGINAL to 4 / 3f,
            CropRatio.SQUARE to 1f,
            CropRatio.THREE_FOUR to 3 / 4f,
            CropRatio.FOUR_THREE to 4 / 3f,
            CropRatio.NINE_SIXTEEN to 9 / 16f,
            CropRatio.SIXTEEN_NINE to 16 / 9f,
        ).forEach { (ratio, expected) ->
            val photo = EditGeometry(4000, 3000, ImageEditState())
            val crop = photo.crop.spec(photo.crop.largest(requireNotNull(photo.ratioOf(ratio))))
            val result = EditGeometry(4000, 3000, ImageEditState(crop = crop, cropRatio = ratio))
            assertEquals(ratio.name, expected, result.outputWidth / result.outputHeight.toFloat(), 0.001f)
            assertTrue(result.outputWidth == 4000 || result.outputHeight == 3000)
        }
        assertNull(EditGeometry(4000, 3000, ImageEditState()).ratioOf(CropRatio.FREE))
    }

    @Test
    fun aRatioChosenOnARoundedPreviewIsExactOnThePhoto() {
        val preview = EditGeometry(1413, 1060, ImageEditState())
        fun size(ratio: CropRatio): Pair<Int, Int> {
            val crop = preview.crop.spec(preview.crop.largest(requireNotNull(preview.ratioOf(ratio))))
            return EditGeometry(4000, 3000, ImageEditState(crop = crop, cropRatio = ratio)).run { outputWidth to outputHeight }
        }
        assertEquals(3000 to 3000, size(CropRatio.SQUARE))
        assertEquals(2250 to 3000, size(CropRatio.THREE_FOUR))
        assertEquals(4000 to 2250, size(CropRatio.SIXTEEN_NINE))
        assertEquals(4000 to 3000, size(CropRatio.FOUR_THREE))
    }

    @Test
    fun aHandleMovesItsEdgesAndLeavesTheOthers() {
        val crop = CropGeometry(W, H, 0f)
        for (handle in CropHandle.entries) {
            val frame = crop.resize(crop.whole, handle, -handle.x * 400f, -handle.y * 300f, null)
            val spec = requireNotNull(crop.spec(frame))
            assertEquals(if (handle.x < 0) 0.1f else 0f, spec.left, 0.0001f)
            assertEquals(if (handle.x > 0) 0.9f else 1f, spec.right, 0.0001f)
            assertEquals(if (handle.y < 0) 0.1f else 0f, spec.top, 0.0001f)
            assertEquals(if (handle.y > 0) 0.9f else 1f, spec.bottom, 0.0001f)
        }
    }

    @Test
    fun anEdgeAtItsLimitDoesNotHoldTheOther() {
        val crop = CropGeometry(W, H, 0f)
        val frame = crop.resize(crop.frame(CropSpec(0f, 0f, 0.9f, 0.5f)), CropHandle.BOTTOM_RIGHT, 5000f, 300f, null)
        val spec = requireNotNull(crop.spec(frame))
        assertEquals(1f, spec.right, 0.0001f)
        assertEquals(0.6f, spec.bottom, 0.0001f)
    }

    @Test
    fun noDragLeavesThePhotoOrBreaksTheRatio() {
        val drags = listOf(-9000f, -700f, 0f, 350f, 9000f)
        for (degrees in angles) for (handle in CropHandle.entries) for (dx in drags) for (dy in drags) {
            val crop = CropGeometry(W, H, degrees)
            val start = crop.fit(crop.frame(CropSpec(0.2f, 0.3f, 0.7f, 0.6f)))
            assertInside(crop.resize(start, handle, dx, dy, null), degrees)
            assertInside(crop.move(start, dx, dy), degrees)
            val square = crop.fit(crop.frame(CropSpec(0.3f, 0.3f, 0.6f, 0.7f)))
            val resized = crop.resize(square, handle, dx, dy, 1f)
            assertInside(resized, degrees)
            assertEquals(resized.width, resized.height, 0.5f)
        }
    }

    @Test
    fun turningAndMirroringTheCropKeepsWhatItShows() {
        val start = ImageEditState(
            crop = CropSpec(0.1f, 0.2f, 0.4f, 0.8f),
            straighten = 9f,
            cropRatio = CropRatio.THREE_FOUR,
        )
        val turned = start.rotateCounterClockwise()
        // The top right corner of the result goes to the top left.
        assertSamePoint(start, 1f, 0f, turned, 0f, 0f)
        assertSamePoint(start, 0.3f, 0.6f, turned, 0.6f, 0.7f)
        assertEquals(CropRatio.FOUR_THREE, turned.cropRatio)
        assertSamePoint(start, 0.2f, 0.3f, start.toggleFlip(), 0.8f, 0.3f)
        assertSamePoint(start, 0.2f, 0.3f, start.toggleVerticalFlip(), 0.2f, 0.7f)
        val mirrored = start.toggleFlip()
        assertSamePoint(mirrored, 1f, 0f, mirrored.rotateCounterClockwise(), 0f, 0f)
        assertEquals(ImageEditState(), ImageEditState().toggleFlip().toggleFlip())
        assertTrue(!ImageEditState().toggleVerticalFlip().toggleVerticalFlip().hasChanges)
    }

    @Test
    fun theCropIsTheSameOnThePreviewAndOnThePhoto() {
        val state = ImageEditState(90, true, straighten = 14f, crop = CropSpec(0.2f, 0.1f, 0.9f, 0.6f))
        val small = EditGeometry(2048, 1536, state)
        val large = EditGeometry(8000, 6000, state)
        for (x in listOf(0f, 0.5f, 1f)) for (y in listOf(0f, 0.5f, 1f)) {
            assertEquals(small.toPhoto(x, y).x, large.toPhoto(x, y).x, 0.001f)
            assertEquals(small.toPhoto(x, y).y, large.toPhoto(x, y).y, 0.001f)
        }
    }

    @Test
    fun aMosaicCoversWhatWasMarkedOnAStraightenedPhoto() {
        val geometry = EditGeometry(4000, 3000, ImageEditState(straighten = 15f, crop = CropSpec(0.2f, 0.2f, 0.8f, 0.8f)))
        val region = requireNotNull(geometry.mosaic(NormalizedPoint(0.6f, 0.7f), NormalizedPoint(0.3f, 0.4f))).region
        for (x in listOf(0.3f, 0.45f, 0.6f)) for (y in listOf(0.4f, 0.55f, 0.7f)) {
            val point = geometry.toPhoto(x, y)
            assertTrue(point.x in region.left..region.right && point.y in region.top..region.bottom)
        }
        assertNull(geometry.mosaic(NormalizedPoint(0.5f, 0.5f), NormalizedPoint(0.505f, 0.9f)))
    }

    /** Everything that turns and crops the photo. */
    private val views = listOf(0, 90, 180, 270).flatMap { turn ->
        listOf(false, true).flatMap { flip ->
            listOf(0f, 20f).map { ImageEditState(turn, flip, straighten = it, crop = CropSpec(0.3f, 0.3f, 0.7f, 0.6f)) }
        }
    }

    @Test
    fun aPointAndAnAngleComeBackFromThePhoto() {
        for (view in views) {
            val geometry = EditGeometry(4000, 3000, view)
            val photo = geometry.toPhoto(0.3f, 0.8f)
            val result = geometry.toOutput(photo.x, photo.y)
            assertEquals("$view", 0.3f, result.x / geometry.outputWidth, 0.001f)
            assertEquals("$view", 0.8f, result.y / geometry.outputHeight, 0.001f)
            for (degrees in listOf(-170f, -30f, 0f, 75f)) {
                assertEquals("$view", degrees, geometry.toOutputAngle(geometry.toPhotoAngle(degrees)), 0.01f)
                // The same as the line between two points of the photo, which a mirror also turns around.
                val radians = Math.toRadians(geometry.toPhotoAngle(degrees).toDouble())
                val from = geometry.toOutput(0.5f, 0.5f)
                val to = geometry.toOutput(0.5f + cos(radians).toFloat() * 0.1f, 0.5f + sin(radians).toFloat() * 0.1f * 4f / 3f)
                val seen = Math.toDegrees(kotlin.math.atan2((to.y - from.y).toDouble(), (to.x - from.x).toDouble())).toFloat()
                assertEquals("$view $degrees", 0f, normalizedDegrees(2f * (seen - degrees)), 0.2f)
            }
        }
    }

    @Test
    fun aShapeIsUprightOnTheResultThatItWasDrawnOn() {
        for (view in views) {
            val geometry = EditGeometry(4000, 3000, view)
            val drag = listOf(NormalizedPoint(0.2f, 0.3f), NormalizedPoint(0.7f, 0.9f))
            val stroke = requireNotNull(geometry.stroke(drag, 0, 0.02f, StrokeShape.RECTANGLE))
            val (a, b, c, d) = stroke.points.map { geometry.toOutput(it.x, it.y) }
            assertEquals("$view", a.y, b.y, 0.5f)
            assertEquals("$view", b.x, c.x, 0.5f)
            assertEquals("$view", c.y, d.y, 0.5f)
            assertEquals("$view", d.x, a.x, 0.5f)
            assertEquals(0.02f * geometry.outputHeight.coerceAtMost(geometry.outputWidth), stroke.widthFraction * 3000, 0.01f)
        }
        val tap = listOf(NormalizedPoint(0.5f, 0.5f))
        assertNull(EditGeometry(4000, 3000, ImageEditState()).stroke(tap, 0, 0.02f, StrokeShape.LINE))
        assertEquals(1, EditGeometry(4000, 3000, ImageEditState()).stroke(tap, 0)?.points?.size)
    }

    @Test
    fun aStrokeKeepsItsCornersAndNotThePointsOfAStraightLine() {
        val geometry = EditGeometry(4000, 3000, ImageEditState())
        val corner = List(100) { NormalizedPoint(it / 200f, 0.2f) } + List(100) { NormalizedPoint(0.5f, 0.2f + it / 200f) }
        val points = requireNotNull(geometry.stroke(corner, 0)).points
        assertTrue("${points.size}", points.size in 3..4)
        assertTrue(points.any { abs(it.x - 0.5f) < 0.01f && abs(it.y - 0.2f) < 0.01f })

        val circle = List(300) { NormalizedPoint(0.5f + 0.3f * cos(it / 48f), 0.5f + 0.3f * sin(it / 48f)) }
        assertTrue(requireNotNull(geometry.stroke(circle, 0)).points.size in 20..150)
    }

    private fun assertSamePoint(a: ImageEditState, ax: Float, ay: Float, b: ImageEditState, bx: Float, by: Float) {
        val first = EditGeometry(4000, 3000, a).toPhoto(ax, ay)
        val second = EditGeometry(4000, 3000, b).toPhoto(bx, by)
        assertEquals(first.x, second.x, 0.001f)
        assertEquals(first.y, second.y, 0.001f)
    }

    private fun assertInside(frame: CropFrame, degrees: Float) {
        val radians = Math.toRadians(degrees.toDouble())
        for (x in listOf(-0.5, 0.5)) for (y in listOf(-0.5, 0.5)) {
            val dx = frame.width * x
            val dy = frame.height * y
            val photoX = frame.centerX + dx * cos(radians) + dy * sin(radians)
            val photoY = frame.centerY - dx * sin(radians) + dy * cos(radians)
            assertTrue("$frame at $degrees", photoX in -0.5..W + 0.5 && photoY in -0.5..H + 0.5)
        }
        assertTrue("$frame at $degrees", abs(frame.width) > 1f && abs(frame.height) > 1f)
    }

    private companion object {
        const val W = 4000f
        const val H = 3000f
    }
}
