package app.galeria.data

import android.graphics.Matrix
import android.graphics.PointF
import android.graphics.RectF
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * A crop in pixels of the turned photo. The frame is upright and the photo is straightened under it, around
 * [centerX] and [centerY], so that point of the photo stays in the center whatever the angle is.
 */
internal data class CropFrame(val centerX: Float, val centerY: Float, val width: Float, val height: Float)

/** Which edges a handle of the crop moves: -1 for left and top, 1 for right and bottom, 0 for none. */
internal enum class CropHandle(val x: Int, val y: Int) {
    TOP_LEFT(-1, -1),
    TOP(0, -1),
    TOP_RIGHT(1, -1),
    RIGHT(1, 0),
    BOTTOM_RIGHT(1, 1),
    BOTTOM(0, 1),
    BOTTOM_LEFT(-1, 1),
    LEFT(-1, 0),
}

/** The crops that fit in a photo of [width] x [height] straightened by [degrees], without empty corners. */
internal class CropGeometry(private val width: Float, private val height: Float, degrees: Float) {
    private val cosine = cos(Math.toRadians(degrees.toDouble())).toFloat()
    private val sine = sin(Math.toRadians(degrees.toDouble())).toFloat()
    private val minWidth = width * MIN_SIDE
    private val minHeight = height * MIN_SIDE

    val whole = CropFrame(width / 2f, height / 2f, width, height)

    fun frame(crop: CropSpec?): CropFrame = if (crop == null) whole else CropFrame(
        (crop.left + crop.right) / 2f * width,
        (crop.top + crop.bottom) / 2f * height,
        (crop.right - crop.left) * width,
        (crop.bottom - crop.top) * height,
    )

    /** Null for the whole photo. */
    fun spec(frame: CropFrame): CropSpec? {
        if (frame.width > width - 0.5f && frame.height > height - 0.5f) return null
        return CropSpec(
            ((frame.centerX - frame.width / 2f) / width).coerceIn(0f, 1f),
            ((frame.centerY - frame.height / 2f) / height).coerceIn(0f, 1f),
            ((frame.centerX + frame.width / 2f) / width).coerceIn(0f, 1f),
            ((frame.centerY + frame.height / 2f) / height).coerceIn(0f, 1f),
        )
    }

    /** Shrinks [frame] around its center until the straightened photo covers it. */
    fun fit(frame: CropFrame): CropFrame {
        val scale = minOf(
            1f,
            minOf(frame.centerX, width - frame.centerX) / reachX(frame),
            minOf(frame.centerY, height - frame.centerY) / reachY(frame),
        )
        return frame.copy(width = frame.width * scale, height = frame.height * scale)
    }

    /** The largest crop of these proportions in the middle of the photo. */
    fun largest(ratio: Float): CropFrame =
        whole.copy(width = minOf(width, height * ratio), height = minOf(height, width / ratio))

    /** Moves the photo by [dx] and [dy] under [frame]. */
    fun move(frame: CropFrame, dx: Float, dy: Float): CropFrame {
        val moved = shifted(frame, -dx, -dy)
        val marginX = maxOf(reachX(frame), frame.width / 2f).coerceAtMost(width / 2f)
        val marginY = maxOf(reachY(frame), frame.height / 2f).coerceAtMost(height / 2f)
        return moved.copy(
            centerX = moved.centerX.coerceIn(marginX, width - marginX),
            centerY = moved.centerY.coerceIn(marginY, height - marginY),
        )
    }

    /** Drags [handle] by [dx] and [dy]. The opposite edges stay, and [ratio] is kept unless it is null. */
    fun resize(frame: CropFrame, handle: CropHandle, dx: Float, dy: Float, ratio: Float?): CropFrame {
        val draggedWidth = frame.width + handle.x * dx
        val draggedHeight = frame.height + handle.y * dy
        if (ratio == null) {
            // One edge after the other, so that one at its limit does not hold back the other.
            val wider = limit(frame, sized(frame, handle, maxOf(draggedWidth, minWidth), frame.height))
            return limit(wider, sized(wider, handle, wider.width, maxOf(draggedHeight, minHeight)))
        }
        val wanted = when {
            handle.y == 0 -> draggedWidth
            handle.x == 0 -> draggedHeight * ratio
            else -> (draggedWidth + draggedHeight * ratio) / 2f
        }
        val newWidth = maxOf(wanted, minWidth, minHeight * ratio)
        return limit(frame, sized(frame, handle, newWidth, newWidth / ratio))
    }

    private fun sized(frame: CropFrame, handle: CropHandle, width: Float, height: Float): CropFrame =
        shifted(frame, handle.x * (width - frame.width) / 2f, handle.y * (height - frame.height) / 2f)
            .copy(width = width, height = height)

    /** Moves the center along the edges of the frame, which are not those of a straightened photo. */
    private fun shifted(frame: CropFrame, dx: Float, dy: Float) = frame.copy(
        centerX = frame.centerX + cosine * dx + sine * dy,
        centerY = frame.centerY - sine * dx + cosine * dy,
    )

    /** As far from [from], which fits, towards [to] as the photo allows. */
    private fun limit(from: CropFrame, to: CropFrame): CropFrame {
        val start = margins(from)
        val end = margins(to)
        var part = 1f
        for (index in start.indices) {
            if (end[index] >= 0f || end[index] >= start[index]) continue
            val room = start[index].coerceAtLeast(0f)
            part = minOf(part, room / (room - end[index]))
        }
        return CropFrame(
            from.centerX + (to.centerX - from.centerX) * part,
            from.centerY + (to.centerY - from.centerY) * part,
            from.width + (to.width - from.width) * part,
            from.height + (to.height - from.height) * part,
        )
    }

    /** The room between [frame] and each edge of the photo. All are linear, so [limit] can solve for them. */
    private fun margins(frame: CropFrame): FloatArray {
        val reachX = reachX(frame)
        val reachY = reachY(frame)
        return floatArrayOf(
            frame.centerX - reachX,
            width - frame.centerX - reachX,
            frame.centerY - reachY,
            height - frame.centerY - reachY,
            // A CropSpec is also inside the photo before it is straightened.
            frame.centerX - frame.width / 2f,
            width - frame.centerX - frame.width / 2f,
            frame.centerY - frame.height / 2f,
            height - frame.centerY - frame.height / 2f,
        )
    }

    /** How far the corners get from the center, along each side of the photo. */
    private fun reachX(frame: CropFrame) = (frame.width * abs(cosine) + frame.height * abs(sine)) / 2f

    private fun reachY(frame: CropFrame) = (frame.width * abs(sine) + frame.height * abs(cosine)) / 2f

    private companion object {
        const val MIN_SIDE = 0.05f
    }
}

/** Where each pixel of a photo ends up. The preview, the crop tool and the saved copy all take it from here. */
internal class EditGeometry(private val sourceWidth: Int, private val sourceHeight: Int, private val state: ImageEditState) {
    private val turned = state.rotationDegrees % 180 != 0
    private val photoWidth = if (turned) sourceHeight else sourceWidth
    private val photoHeight = if (turned) sourceWidth else sourceHeight

    val crop = CropGeometry(photoWidth.toFloat(), photoHeight.toFloat(), state.straighten)

    /** Width over height, or null when the crop is free. */
    val ratio: Float? = ratioOf(state.cropRatio)
    val frame: CropFrame = crop.fit(crop.frame(state.crop).withRatio(ratio))

    val outputWidth = frame.width.roundToInt().coerceIn(1, photoWidth)
    val outputHeight = frame.height.roundToInt().coerceIn(1, photoHeight)

    /** From pixels of the photo to pixels of the result. */
    val toOutput: Matrix = matrix(
        if (state.straighten == 0f) {
            // On whole pixels, so that a crop copies them as they are.
            val left = (frame.centerX - frame.width / 2f).roundToInt().coerceIn(0, photoWidth - outputWidth)
            val top = (frame.centerY - frame.height / 2f).roundToInt().coerceIn(0, photoHeight - outputHeight)
            CropFrame(left + outputWidth / 2f, top + outputHeight / 2f, outputWidth.toFloat(), outputHeight.toFloat())
        } else {
            frame.copy(width = outputWidth.toFloat(), height = outputHeight.toFloat())
        },
    )

    /** The crop was chosen on a smaller photo, whose rounded sides are not exactly as these. */
    private fun CropFrame.withRatio(ratio: Float?): CropFrame =
        if (ratio == null) this else copy(width = maxOf(width, height * ratio), height = maxOf(height, width / ratio))

    fun ratioOf(ratio: CropRatio): Float? = when (ratio) {
        CropRatio.FREE -> null
        CropRatio.ORIGINAL -> photoWidth / photoHeight.toFloat()
        else -> ratio.horizontal / ratio.vertical.toFloat()
    }

    /** From pixels of the photo to those of [frame], with the origin at its top left corner. */
    fun matrix(frame: CropFrame): Matrix = Matrix().apply {
        setRotate(state.rotationDegrees.toFloat())
        if (state.flipHorizontal) postScale(-1f, 1f)
        val bounds = RectF(0f, 0f, sourceWidth.toFloat(), sourceHeight.toFloat())
        mapRect(bounds)
        postTranslate(-bounds.left - frame.centerX, -bounds.top - frame.centerY)
        if (state.straighten != 0f) postRotate(state.straighten)
        postTranslate(frame.width / 2f, frame.height / 2f)
    }

    private val fromOutput = Matrix().also { toOutput.invert(it) }

    /** The point of the photo under a point of the result, both from 0 to 1. */
    fun toPhoto(x: Float, y: Float): NormalizedPoint {
        val point = floatArrayOf(x * outputWidth, y * outputHeight)
        fromOutput.mapPoints(point)
        return NormalizedPoint((point[0] / sourceWidth).coerceIn(0f, 1f), (point[1] / sourceHeight).coerceIn(0f, 1f))
    }

    /** The other way around: where a point of the photo is on the result, in its pixels and maybe outside. */
    fun toOutput(x: Float, y: Float): PointF {
        val point = floatArrayOf(x * sourceWidth, y * sourceHeight)
        toOutput.mapPoints(point)
        return PointF(point[0], point[1])
    }

    /** From how tilted a box is on the photo to how it is seen, or back. Mirroring it does not turn it around. */
    fun toOutputAngle(degrees: Float): Float = normalizedDegrees(
        if (state.flipHorizontal) state.straighten - state.rotationDegrees - degrees
        else degrees + state.straighten + state.rotationDegrees,
    )

    fun toPhotoAngle(degrees: Float): Float = normalizedDegrees(
        if (state.flipHorizontal) state.straighten - state.rotationDegrees - degrees
        else degrees - state.straighten - state.rotationDegrees,
    )

    /** From a fraction of the short side of the result to one of the photo. */
    val sizeScale: Float = minOf(outputWidth, outputHeight) / minOf(sourceWidth, sourceHeight).toFloat()

    /** How far from an upright box a point is, in its own directions and in pixels of the photo. */
    fun offsetIn(box: NormalizedPoint, rotation: Float, outputX: Float, outputY: Float): PointF {
        val point = floatArrayOf(outputX, outputY)
        fromOutput.mapPoints(point)
        val offset = floatArrayOf(point[0] - box.x * sourceWidth, point[1] - box.y * sourceHeight)
        Matrix().apply { setRotate(-rotation) }.mapPoints(offset)
        return PointF(offset[0], offset[1])
    }

    /**
     * A stroke through [points] of the result, whose width is a fraction of the result too. A shape goes from the first
     * point to the last one. Null if it is too small to be meant.
     */
    fun stroke(
        points: List<NormalizedPoint>,
        color: Int,
        widthFraction: Float = DEFAULT_STROKE,
        shape: StrokeShape = StrokeShape.FREEHAND,
        eraser: Boolean = false,
    ): DrawingStroke? {
        val first = points.first()
        val last = points.last()
        if (shape != StrokeShape.FREEHAND && maxOf(abs(first.x - last.x), abs(first.y - last.y)) < 0.01f) return null
        val path = when (shape) {
            StrokeShape.FREEHAND -> simplified(points)
            StrokeShape.LINE, StrokeShape.ARROW -> listOf(first, last)
            StrokeShape.RECTANGLE, StrokeShape.CIRCLE ->
                listOf(first, NormalizedPoint(last.x, first.y), last, NormalizedPoint(first.x, last.y))
        }
        return DrawingStroke(path.map { toPhoto(it.x, it.y).packable() }, color, widthFraction * sizeScale, shape, eraser)
    }

    /** Without the points that a straight line goes through anyway, which would only make the saved state larger. */
    private fun simplified(points: List<NormalizedPoint>): List<NormalizedPoint> {
        if (points.size < 3) return points
        val tolerance = maxOf(outputWidth, outputHeight) * 0.0005f
        val kept = BooleanArray(points.size)
        kept[0] = true
        kept[points.lastIndex] = true
        val pending = ArrayDeque(listOf(0 to points.lastIndex))
        while (pending.isNotEmpty()) {
            val (from, to) = pending.removeLast()
            val x = points[from].x * outputWidth
            val y = points[from].y * outputHeight
            val dx = points[to].x * outputWidth - x
            val dy = points[to].y * outputHeight - y
            val length = dx * dx + dy * dy
            var farthest = -1
            var distance = tolerance
            for (index in from + 1 until to) {
                val px = points[index].x * outputWidth - x
                val py = points[index].y * outputHeight - y
                val along = if (length == 0f) 0f else ((px * dx + py * dy) / length).coerceIn(0f, 1f)
                val away = hypot(px - along * dx, py - along * dy)
                if (away > distance) {
                    farthest = index
                    distance = away
                }
            }
            if (farthest < 0) continue
            kept[farthest] = true
            pending += from to farthest
            pending += farthest to to
        }
        return points.filterIndexed { index, _ -> kept[index] }
    }

    /** Covers at least the rectangle of the result between two corners. Null if it is too small to be meant. */
    fun mosaic(first: NormalizedPoint, last: NormalizedPoint): MosaicRegion? {
        if (abs(first.x - last.x) <= 0.01f || abs(first.y - last.y) <= 0.01f) return null
        val corners = listOf(first.x to first.y, last.x to first.y, last.x to last.y, first.x to last.y)
            .map { (x, y) -> toPhoto(x, y) }
        val region = CropSpec(corners.minOf { it.x }, corners.minOf { it.y }, corners.maxOf { it.x }, corners.maxOf { it.y })
        val scale = maxOf(outputWidth, outputHeight) / maxOf(sourceWidth, sourceHeight).toFloat()
        return MosaicRegion(region, DEFAULT_BLOCK * scale)
    }

    private companion object {
        const val DEFAULT_STROKE = 0.02f
        const val DEFAULT_BLOCK = 1f / 64f
    }
}
