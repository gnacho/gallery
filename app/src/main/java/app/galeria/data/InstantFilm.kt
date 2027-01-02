package app.galeria.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.util.Size
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** [ratio] is the width of each photo over its height. Several prints lie on the [table], which one alone fills. */
enum class InstantTemplate(
    val paper: Int,
    val ink: Int,
    val table: Int,
    val ratio: Float,
    val photos: IntRange = 1..9,
) {
    CLASSIC(0xFFFCFBF7.toInt(), 0xFF33302C.toInt(), 0xFFCDBFAE.toInt(), 1f),
    NIGHT(0xFF1B1C20.toInt(), 0xFFF4F1EA.toInt(), 0xFF56607A.toInt(), 1f),
    WIDE(0xFFF5E8D0.toInt(), 0xFF5A4630.toInt(), 0xFF8DA391.toInt(), 1.5f),

    /** The photos one below the other on the same paper, as from a photo booth. */
    STRIP(0xFFFFFFFF.toInt(), 0xFF222222.toInt(), 0xFFFFFFFF.toInt(), 1.25f, 1..4),
}

/** Photos on the paper of an instant camera, with room to write below them. */
object InstantFilm {
    private const val WIDTH = 1600
    private val TILTS = floatArrayOf(-3f, 2.2f, -1.6f, 2.8f)

    /**
     * With a single print, [text] and the first of [dates] are written on it. With several, each one has its date and
     * the text goes below all of them.
     */
    fun render(
        photos: List<Bitmap>,
        template: InstantTemplate,
        dates: List<String> = emptyList(),
        text: String = "",
        width: Int = WIDTH,
    ): Bitmap {
        require(photos.size in template.photos) { "This template does not take ${photos.size} photos" }
        val single = listOfNotNull(text, dates.firstOrNull()).filter { it.isNotEmpty() }.joinToString(" · ")
        return when {
            template == InstantTemplate.STRIP -> strip(photos, template, single, width)
            photos.size == 1 -> {
                val output = Bitmap.createBitmap(width, printHeight(width.toFloat(), template).toInt(), Bitmap.Config.ARGB_8888)
                print(Canvas(output), photos.single(), template, single, 0f, 0f, width.toFloat(), shadow = false)
                output
            }
            else -> table(photos, template, dates, text, width)
        }
    }

    /** Few photos are seen large, and many would not fit in memory at that size. */
    fun load(resolver: ContentResolver, items: List<MediaItem>): List<Bitmap> {
        val side = if (items.size <= 4) 2048 else 1024
        return items.map { resolver.loadThumbnail(Uri.parse(it.uri), Size(side, side), null) }
    }

    /** Saves what [render] gave and was seen on screen. */
    fun save(resolver: ContentResolver, print: Bitmap): Uri {
        val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
        return MediaStoreSaver.saveBitmap(resolver, print, "Instantanea_$timestamp.jpg")
    }

    private fun strip(photos: List<Bitmap>, template: InstantTemplate, caption: String, width: Int): Bitmap {
        val margin = width * 0.06f
        val photoWidth = width - 2 * margin
        val photoHeight = photoWidth / template.ratio
        val captionTop = margin + photos.size * (photoHeight + margin)
        val captionHeight = if (caption.isEmpty()) 0f else width * 0.12f
        val output = Bitmap.createBitmap(width, (captionTop + captionHeight).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(template.paper)
        photos.forEachIndexed { index, photo ->
            val top = margin + index * (photoHeight + margin)
            drawCropped(canvas, photo, RectF(margin, top, margin + photoWidth, top + photoHeight))
        }
        write(canvas, caption, template.ink, width / 2f, captionTop + captionHeight * 0.35f, photoWidth, width * 0.07f)
        return output
    }

    private fun table(photos: List<Bitmap>, template: InstantTemplate, dates: List<String>, text: String, width: Int): Bitmap {
        val layout = CollageLayout.forCount(photos.size)
        val cellWidth = width / layout.columns.toFloat()
        val printWidth = cellWidth * 0.84f
        val gap = cellWidth - printWidth
        val cellHeight = printHeight(printWidth, template) + gap
        val textHeight = if (text.isEmpty()) 0f else width * 0.1f
        val output = Bitmap.createBitmap(width, (layout.rows * cellHeight + textHeight).toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(template.table)
        layout.cells.forEach { cell ->
            // The last row can have fewer, which go in the middle.
            val missing = layout.columns - layout.cells.count { it.row == cell.row }
            val left = cell.left * width + missing * cellWidth / 2f + gap / 2f
            val top = cell.row * cellHeight + gap / 2f
            canvas.save()
            canvas.rotate(TILTS[cell.index % TILTS.size], left + printWidth / 2f, top + (cellHeight - gap) / 2f)
            print(canvas, photos[cell.index], template, dates.getOrNull(cell.index).orEmpty(), left, top, printWidth, shadow = true)
            canvas.restore()
        }
        val ink = if (Color.luminance(template.table) > 0.4f) 0xFF2A2622.toInt() else Color.WHITE
        write(canvas, text, ink, width / 2f, layout.rows * cellHeight + textHeight * 0.35f, width * 0.9f, width * 0.055f)
        return output
    }

    private fun printHeight(width: Float, template: InstantTemplate) = width * (0.06f + 0.88f / template.ratio + 0.2f)

    private fun print(
        canvas: Canvas,
        photo: Bitmap,
        template: InstantTemplate,
        caption: String,
        left: Float,
        top: Float,
        width: Float,
        shadow: Boolean,
    ) {
        val height = printHeight(width, template)
        val margin = width * 0.06f
        val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = template.paper
            if (shadow) setShadowLayer(width * 0.025f, 0f, width * 0.012f, 0x66000000)
        }
        canvas.drawRect(left, top, left + width, top + height, paper)
        val photoHeight = (width - 2 * margin) / template.ratio
        drawCropped(canvas, photo, RectF(left + margin, top + margin, left + width - margin, top + margin + photoHeight))
        write(canvas, caption, template.ink, left + width / 2f, top + height - width * 0.1f, width - 2 * margin, width * 0.085f)
    }

    /** The middle of [photo], as much of it as fits in [target]. */
    private fun drawCropped(canvas: Canvas, photo: Bitmap, target: RectF) {
        val ratio = target.width() / target.height()
        val width = minOf(photo.width.toFloat(), photo.height * ratio)
        val height = width / ratio
        val left = ((photo.width - width) / 2f).toInt()
        val top = ((photo.height - height) / 2f).toInt()
        val source = Rect(left, top, left + width.toInt().coerceAtLeast(1), top + height.toInt().coerceAtLeast(1))
        canvas.drawBitmap(photo, source, target, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }

    /** In one line around [centerX] and [centerY], smaller if it does not fit. */
    private fun write(canvas: Canvas, text: String, ink: Int, centerX: Float, centerY: Float, width: Float, size: Float) {
        if (text.isEmpty()) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            textAlign = Paint.Align.CENTER
            textSize = size
            typeface = Typeface.create("cursive", Typeface.NORMAL)
        }
        val length = paint.measureText(text)
        if (length > width) paint.textSize = size * width / length
        canvas.drawText(text, centerX, centerY - (paint.ascent() + paint.descent()) / 2f, paint)
    }
}
