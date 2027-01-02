package app.galeria.data

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Typeface
import kotlin.math.hypot

/** Draws a stroke on a canvas in pixels of the photo. */
internal object StrokePainter {
    fun draw(canvas: Canvas, photoWidth: Int, photoHeight: Int, stroke: DrawingStroke) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = stroke.color
            style = Paint.Style.STROKE
            strokeWidth = stroke.widthFraction * minOf(photoWidth, photoHeight)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            if (stroke.eraser) xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
        }
        val x = FloatArray(stroke.points.size) { stroke.points[it].x * photoWidth }
        val y = FloatArray(stroke.points.size) { stroke.points[it].y * photoHeight }
        if (stroke.points.size == 1) {
            paint.style = Paint.Style.FILL
            canvas.drawCircle(x[0], y[0], paint.strokeWidth / 2f, paint)
            return
        }
        val path = Path()
        if (stroke.shape == StrokeShape.CIRCLE) {
            path.addOval(-1f, -1f, 1f, 1f, Path.Direction.CW)
            // Inside the corners, which are not upright on a straightened photo.
            path.transform(
                Matrix().apply {
                    setPolyToPoly(
                        floatArrayOf(-1f, -1f, 1f, -1f, 1f, 1f), 0,
                        floatArrayOf(x[0], y[0], x[1], y[1], x[2], y[2]), 0,
                        3,
                    )
                },
            )
        } else {
            path.moveTo(x[0], y[0])
            for (index in 1 until x.size) path.lineTo(x[index], y[index])
            if (stroke.shape == StrokeShape.RECTANGLE) path.close()
            if (stroke.shape == StrokeShape.ARROW) path.addHead(x, y, paint.strokeWidth)
        }
        canvas.drawPath(path, paint)
    }

    /** Two sides at 30 degrees from the tip, never longer than the arrow. */
    private fun Path.addHead(x: FloatArray, y: FloatArray, width: Float) {
        val length = hypot(x[1] - x[0], y[1] - y[0])
        val scale = minOf(4.5f * width, length) / length
        val backX = (x[0] - x[1]) * scale
        val backY = (y[0] - y[1]) * scale
        moveTo(x[1] + 0.866f * backX - 0.5f * backY, y[1] + 0.5f * backX + 0.866f * backY)
        lineTo(x[1], y[1])
        lineTo(x[1] + 0.866f * backX + 0.5f * backY, y[1] - 0.5f * backX + 0.866f * backY)
    }
}

/** A text or a sticker as it is drawn on a canvas in pixels of the photo, and the box that it fills. */
internal class TextPainter(private val overlay: TextOverlay, private val photoWidth: Int, private val photoHeight: Int) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        color = overlay.color
        textSize = overlay.sizeFraction * minOf(photoWidth, photoHeight)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        isLinearText = true
    }
    private val lines = overlay.text.lines()
    private val lineHeight = paint.fontSpacing

    val width: Float = lines.maxOf(paint::measureText)
    val height: Float = lineHeight * lines.size

    fun draw(canvas: Canvas) {
        canvas.save()
        canvas.translate(overlay.x * photoWidth, overlay.y * photoHeight)
        canvas.rotate(overlay.rotation)
        if (overlay.mirrored) canvas.scale(-1f, 1f)
        val metrics = paint.fontMetrics
        val first = (lineHeight - metrics.ascent - metrics.descent - height) / 2f
        lines.forEachIndexed { index, line -> canvas.drawText(line, 0f, first + index * lineHeight, paint) }
        canvas.restore()
    }
}

/** Draws a frame over the edges of the result. */
internal object FramePainter {
    fun draw(canvas: Canvas, width: Float, height: Float, border: BorderSpec) {
        val thickness = (border.widthFraction * minOf(width, height)).toInt().coerceAtLeast(1).toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = border.color }
        when (border.style) {
            FrameStyle.SOLID -> canvas.drawBand(width, height, 0f, thickness, paint)
            FrameStyle.ROUNDED -> canvas.drawBand(width, height, 0f, thickness, paint, radius = 2.5f * thickness)
            FrameStyle.LINE -> canvas.drawBand(width, height, thickness, 0.3f * thickness, paint)
            FrameStyle.DOUBLE -> {
                canvas.drawBand(width, height, 0f, 0.6f * thickness, paint)
                canvas.drawBand(width, height, thickness, 0.2f * thickness, paint)
            }
            FrameStyle.INSTANT -> canvas.drawBand(width, height, 0f, thickness, paint, bottom = 3.5f * thickness)
        }
    }

    /** From [inset] inwards, and up to [bottom] on that side. */
    private fun Canvas.drawBand(
        width: Float,
        height: Float,
        inset: Float,
        thickness: Float,
        paint: Paint,
        bottom: Float = thickness,
        radius: Float = 0f,
    ) {
        val outer = RectF(inset, inset, width - inset, height - inset)
        val inner = RectF(outer.left + thickness, outer.top + thickness, outer.right - thickness, outer.bottom - bottom)
        drawPath(
            Path().apply {
                fillType = Path.FillType.EVEN_ODD
                addRect(outer, Path.Direction.CW)
                addRoundRect(inner, radius, radius, Path.Direction.CW)
            },
            paint,
        )
    }
}
