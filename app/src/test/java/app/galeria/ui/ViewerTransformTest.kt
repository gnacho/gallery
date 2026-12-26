package app.galeria.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewerTransformTest {
    private val viewport = Size(1000f, 800f)

    /** Where a point of the untransformed page ends up on screen, as graphicsLayer draws it. */
    private fun ViewerTransform.onScreen(point: Offset, viewport: Size): Offset = Offset(
        viewport.width / 2 + (point.x - viewport.width / 2) * scale + offsetX,
        viewport.height / 2 + (point.y - viewport.height / 2) * scale + offsetY,
    )

    @Test
    fun zoomKeepsFocusPointFixed() {
        val focus = Offset(700f, 300f)
        val once = ViewerTransform().zoomBy(2f, focus, viewport, viewport)
        assertEquals(2f, once.scale, 0f)
        assertEquals(focus.x, once.onScreen(focus, viewport).x, 0.01f)
        assertEquals(focus.y, once.onScreen(focus, viewport).y, 0.01f)

        // Second zoom about another point, from an already shifted image: (400, 500) on screen
        // shows page point (550, 400).
        val other = Offset(400f, 500f)
        val twice = once.zoomBy(1.5f, other, viewport, viewport)
        assertEquals(3f, twice.scale, 0.001f)
        assertEquals(other.x, twice.onScreen(Offset(550f, 400f), viewport).x, 0.01f)
        assertEquals(other.y, twice.onScreen(Offset(550f, 400f), viewport).y, 0.01f)
    }

    @Test
    fun zoomStaysBetweenOneAndSix() {
        val maximum = ViewerTransform().zoomBy(50f, Offset(900f, 700f), viewport, viewport)
        assertEquals(6f, maximum.scale, 0f)
        assertTrue(maximum.isZoomed)

        val minimum = maximum.zoomBy(0.001f, Offset(100f, 100f), viewport, viewport)
        assertEquals(ViewerTransform(), minimum)
        assertFalse(minimum.isZoomed)
    }

    @Test
    fun zoomAtLimitDoesNotDrift() {
        val maximum = ViewerTransform().zoomBy(6f, Offset(600f, 300f), viewport, viewport)
        assertEquals(maximum, maximum.zoomBy(1.4f, Offset(100f, 700f), viewport, viewport))
    }

    @Test
    fun panStopsAtImageEdge() {
        val zoomed = ViewerTransform().zoomBy(3f, Offset(500f, 400f), viewport, viewport)
        val inside = zoomed.panBy(Offset(120f, -80f), viewport, viewport)
        assertEquals(ViewerTransform(3f, 120f, -80f), inside)
        assertEquals(ViewerTransform(3f, 1000f, 800f), zoomed.panBy(Offset(9000f, 9000f), viewport, viewport))
        assertEquals(ViewerTransform(3f, -1000f, -800f), zoomed.panBy(Offset(-9000f, -9000f), viewport, viewport))
    }

    @Test
    fun letterboxedAxisStaysCentredUntilItFillsViewport() {
        val content = Size(1000f, 200f)
        val far = Offset(9000f, 9000f)
        val centre = Offset(500f, 400f)
        val short = ViewerTransform().zoomBy(3f, centre, viewport, content).panBy(far, viewport, content)
        assertEquals(ViewerTransform(3f, 1000f, 0f), short)
        val tall = ViewerTransform().zoomBy(5f, centre, viewport, content).panBy(far, viewport, content)
        assertEquals(ViewerTransform(5f, 2000f, 100f), tall)
    }

    @Test
    fun toggleZoomCentresOnTapAndReturns() {
        val tap = Offset(300f, 500f)
        val zoomed = ViewerTransform().toggleZoom(tap, viewport, viewport)
        assertEquals(2.5f, zoomed.scale, 0f)
        assertEquals(tap.x, zoomed.onScreen(tap, viewport).x, 0.01f)
        assertEquals(tap.y, zoomed.onScreen(tap, viewport).y, 0.01f)
        assertEquals(ViewerTransform(), zoomed.toggleZoom(Offset(10f, 10f), viewport, viewport))
        assertEquals(ViewerTransform(), ViewerTransform(1.2f).toggleZoom(tap, viewport, viewport))
    }

    @Test
    fun imperceptibleZoomSnapsBackToOne() {
        assertEquals(ViewerTransform(), ViewerTransform(1.005f, 2f, 1f).snapped())
        assertEquals(ViewerTransform(), ViewerTransform(1.04f).snapped())
        assertEquals(ViewerTransform(1.06f, 2f, 1f), ViewerTransform(1.06f, 2f, 1f).snapped())
    }

    @Test
    fun clampAfterViewportChangeRestoresBounds() {
        val atEdge = ViewerTransform(2f, 500f, 400f)
        val rotated = Size(800f, 1000f)
        assertEquals(ViewerTransform(2f, 400f, 0f), atEdge.clampedTo(rotated, Size(800f, 400f)))
    }

    @Test
    fun fittedSizeKeepsAspectRatio() {
        assertEquals(Size(1000f, 500f), fittedSize(Size(4000f, 2000f), viewport))
        assertEquals(Size(400f, 800f), fittedSize(Size(2000f, 4000f), viewport))
        assertEquals(Size(800f, 800f), fittedSize(Size(10f, 10f), viewport))
    }
}
