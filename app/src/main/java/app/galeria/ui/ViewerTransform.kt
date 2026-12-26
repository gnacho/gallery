package app.galeria.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

private const val MIN_SCALE = 1f
private const val MAX_SCALE = 6f
private const val DOUBLE_TAP_SCALE = 2.5f
private const val SNAP_SCALE = 1.05f

/**
 * Zoom and pan of a viewer page, drawn by a graphicsLayer that scales about the viewport centre.
 *
 * `viewport` is the size of the page and `content` the size the image covers in it at 1x, without
 * the letterbox bands (see [fittedSize]). Points are in viewport coordinates.
 */
data class ViewerTransform(
    val scale: Float = MIN_SCALE,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f,
) {
    val isZoomed: Boolean get() = scale > MIN_SCALE

    /** Scales keeping the image point under [focus] in place, except where that would expose empty space. */
    fun zoomBy(factor: Float, focus: Offset, viewport: Size, content: Size): ViewerTransform {
        val target = (scale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
        val ratio = target / scale
        val focusX = focus.x - viewport.width / 2
        val focusY = focus.y - viewport.height / 2
        return ViewerTransform(
            scale = target,
            offsetX = focusX - (focusX - offsetX) * ratio,
            offsetY = focusY - (focusY - offsetY) * ratio,
        ).clampedTo(viewport, content)
    }

    fun panBy(delta: Offset, viewport: Size, content: Size): ViewerTransform =
        copy(offsetX = offsetX + delta.x, offsetY = offsetY + delta.y).clampedTo(viewport, content)

    fun toggleZoom(tap: Offset, viewport: Size, content: Size): ViewerTransform =
        if (isZoomed) ViewerTransform() else zoomBy(DOUBLE_TAP_SCALE, tap, viewport, content)

    /** Drops a zoom too small to notice, which would otherwise keep the pager locked. */
    fun snapped(): ViewerTransform = if (scale < SNAP_SCALE) ViewerTransform() else this

    fun clampedTo(viewport: Size, content: Size): ViewerTransform = copy(
        offsetX = clampOffset(offsetX, content.width * scale - viewport.width),
        offsetY = clampOffset(offsetY, content.height * scale - viewport.height),
    )
}

// An axis that does not overflow the viewport has no room to pan and stays centred.
private fun clampOffset(offset: Float, overflow: Float): Float =
    if (overflow <= 0f) 0f else offset.coerceIn(-overflow / 2, overflow / 2)

/** Size that an image of [source] pixels covers when it is scaled to fit inside [viewport]. */
fun fittedSize(source: Size, viewport: Size): Size =
    source * minOf(viewport.width / source.width, viewport.height / source.height)
