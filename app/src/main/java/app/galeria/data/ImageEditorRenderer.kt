package app.galeria.data

import android.app.ActivityManager
import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

object ImageEditorRenderer {
    /**
     * What any phone can export: 32 MP is about 128 MB per ARGB_8888 bitmap.
     * The sample size is an integer, so with this limit a 48-50 MP photo is halved on each side and exports at about 12 MP.
     */
    internal const val MAX_DECODED_PIXELS = 32_000_000L

    /** The largest sensors have 200 MP. */
    private const val LARGEST_PHOTO = 210_000_000L

    /** The photo and the edited one are in memory together. */
    private const val BYTES_PER_PIXEL = 8L

    /** The longest side of the preview, which is what the photo is edited on. */
    const val PREVIEW_SIZE = 2048

    private const val LAYER_ROWS = 512

    /** Never recycles [source]: it belongs to the caller. */
    fun render(source: Bitmap, state: ImageEditState): Bitmap =
        renderPhoto(source, state).also { decorate(it, source.width, source.height, state) }

    /** The pixels of the photo, without what [decorate] draws over them. */
    internal fun renderPhoto(source: Bitmap, state: ImageEditState): Bitmap {
        val geometry = EditGeometry(source.width, source.height, state)
        val output = Bitmap.createBitmap(geometry.outputWidth, geometry.outputHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        // Repeating the edge pixels leaves no half-transparent rim where a straightened crop touches the edge.
        val photo = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        photo.setLocalMatrix(geometry.toOutput)
        canvas.drawPaint(
            Paint().apply {
                shader = photo
                isFilterBitmap = state.straighten != 0f
            },
        )
        // The finest first: where two overlap, the one that hides more stays.
        val mosaics = state.mosaics.sortedBy { it.blockFraction }
        canvas.withPhoto(geometry) { mosaics.forEach { drawMosaic(canvas, source, it) } }
        state.blur?.let { blur ->
            val blurred = PhotoBlur.of(source, blur) { small -> Canvas(small).let { on -> mosaics.forEach { drawMosaic(on, small, it) } } }
            val shader = BitmapShader(blurred, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            shader.setLocalMatrix(
                Matrix(geometry.toOutput).apply {
                    preScale(source.width / blurred.width.toFloat(), source.height / blurred.height.toFloat())
                },
            )
            canvas.drawPaint(Paint(Paint.FILTER_BITMAP_FLAG).apply { this.shader = shader })
            blurred.recycle()
        }
        PixelAdjuster.apply(
            output,
            colorMatrix(state).array,
            highlights = state.highlights,
            shadows = state.shadows,
            sharpness = state.sharpness,
            detailScale = maxOf(source.width, source.height) / PREVIEW_SIZE.toFloat(),
        )
        return output
    }

    /** Draws on [output], which [renderPhoto] made from a photo of these sides. */
    internal fun decorate(output: Bitmap, sourceWidth: Int, sourceHeight: Int, state: ImageEditState) {
        val geometry = EditGeometry(sourceWidth, sourceHeight, state)
        val canvas = Canvas(output)
        val drawings = { canvas.withPhoto(geometry) { state.drawings.forEach { StrokePainter.draw(canvas, sourceWidth, sourceHeight, it) } } }
        if (state.drawings.any { it.eraser }) {
            // The eraser needs the strokes on a layer of their own. In bands, because a layer as large as the photo is
            // as heavy as another copy of it.
            for (top in 0 until output.height step LAYER_ROWS) {
                canvas.save()
                canvas.clipRect(0, top, output.width, minOf(top + LAYER_ROWS, output.height))
                canvas.saveLayer(null, null)
                drawings()
                canvas.restore()
                canvas.restore()
            }
        } else {
            drawings()
        }
        canvas.withPhoto(geometry) { state.texts.forEach { TextPainter(it, sourceWidth, sourceHeight).draw(canvas) } }
        state.border?.let { FramePainter.draw(canvas, output.width.toFloat(), output.height.toFloat(), it) }
        state.watermark?.let { watermark ->
            val margin = output.height * 0.03f
            val watermarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = output.height * 0.06f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setShadowLayer(output.height / 768f, output.height / 1536f, output.height / 1536f, Color.BLACK)
            }
            if (watermark.lunar) {
                val radius = output.height * 0.06f
                val centerX = margin + radius
                val centerY = output.height - margin - radius
                val outer = Path().apply { addCircle(centerX, centerY, radius, Path.Direction.CW) }
                val cutout = Path().apply {
                    addCircle(centerX + radius * 0.45f, centerY - radius * 0.15f, radius * 0.85f, Path.Direction.CW)
                }
                val crescent = Path()
                crescent.op(outer, cutout, Path.Op.DIFFERENCE)
                canvas.drawPath(crescent, watermarkPaint)
            }
            canvas.drawText(
                watermark.text,
                output.width - watermarkPaint.measureText(watermark.text) - margin,
                output.height - margin,
                watermarkPaint,
            )
        }
    }

    /** At the size of the original if the memory that is free now allows it. */
    fun save(context: Context, item: MediaItem, state: ImageEditState): Uri {
        val memory = ActivityManager.MemoryInfo()
        context.getSystemService(ActivityManager::class.java).getMemoryInfo(memory)
        val resolver = context.contentResolver
        val original = ImageDecoder.createSource(resolver, Uri.parse(item.uri))
        return save(resolver, item, state, OriginalMedia.canReadLocation(context), original, maxPixelsFor(memory.availMem - memory.threshold))
    }

    /** Half of the [free] memory stays for the rest of the phone. */
    internal fun maxPixelsFor(free: Long): Long = (free / 2 / BYTES_PER_PIXEL).coerceIn(MAX_DECODED_PIXELS, LARGEST_PHOTO)

    /** Takes the pixel source apart because JVM tests cannot decode through a content URI. */
    internal fun save(
        resolver: ContentResolver,
        item: MediaItem,
        state: ImageEditState,
        withLocation: Boolean,
        original: ImageDecoder.Source,
        maxDecodedPixels: Long = MAX_DECODED_PIXELS,
    ): Uri {
        require(item.mimeType.startsWith("image/")) { "Only still images can be edited" }
        val edited = try {
            edit(original, state, maxDecodedPixels)
        } catch (error: OutOfMemoryError) {
            if (maxDecodedPixels <= MAX_DECODED_PIXELS) throw error
            Log.w("ImageEditorRenderer", "Saving a smaller photo", error)
            edit(original, state, MAX_DECODED_PIXELS)
        }
        try {
            val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())
            return MediaStoreSaver.saveBitmap(resolver, edited, "Edicion_$timestamp.jpg", datedAs = item) { file ->
                OriginalExif.copy(resolver, Uri.parse(item.uri), file, withLocation)
            }
        } finally {
            edited.recycle()
        }
    }

    private fun edit(original: ImageDecoder.Source, state: ImageEditState, maxPixels: Long): Bitmap {
        val source = decode(original, maxPixels)
        try {
            val edited = render(source, state)
            try {
                // The JPEG of a bitmap with a gain map is Ultra HDR.
                source.gainmap?.let { edited.gainmap = EditedGainmap.of(it, state) }
            } catch (error: Exception) {
                Log.w("ImageEditorRenderer", "Saving the photo without HDR", error)
            }
            return edited
        } finally {
            source.recycle()
        }
    }

    internal fun sampleSizeFor(width: Int, height: Int, maxPixels: Long = MAX_DECODED_PIXELS): Int {
        var sample = 1
        while ((width.toLong() / sample) * (height / sample) > maxPixels) sample++
        return sample
    }

    private fun decode(original: ImageDecoder.Source, maxPixels: Long): Bitmap =
        ImageDecoder.decodeBitmap(original) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(sampleSizeFor(info.size.width, info.size.height, maxPixels))
        }

    private inline fun Canvas.withPhoto(geometry: EditGeometry, draw: () -> Unit) {
        save()
        concat(geometry.toOutput)
        draw()
        restore()
    }

    /** Draws over the region a small bitmap with one pixel for each block. */
    private fun drawMosaic(canvas: Canvas, photo: Bitmap, mosaic: MosaicRegion) {
        val left = (mosaic.region.left * photo.width).toInt().coerceAtMost(photo.width - 1)
        val top = (mosaic.region.top * photo.height).toInt().coerceAtMost(photo.height - 1)
        val right = ceil(mosaic.region.right * photo.width).toInt().coerceIn(left + 1, photo.width)
        val bottom = ceil(mosaic.region.bottom * photo.height).toInt().coerceIn(top + 1, photo.height)
        val blockSize = (mosaic.blockFraction * maxOf(photo.width, photo.height)).coerceAtLeast(2f)
        // Edges come from the exact block size, so rounding does not shift the grid between resolutions.
        val columns = blockEdges(left, right, blockSize)
        val rows = blockEdges(top, bottom, blockSize)
        val blocks = Bitmap.createBitmap(columns.size - 1, rows.size - 1, Bitmap.Config.ARGB_8888)
        rows.zipWithNext().forEachIndexed { row, (blockTop, blockBottom) ->
            columns.zipWithNext().forEachIndexed { column, (blockLeft, blockRight) ->
                blocks.setPixel(
                    column,
                    row,
                    averageColor(photo, blockLeft, blockTop, blockRight - blockLeft, blockBottom - blockTop),
                )
            }
        }
        val paint = Paint().apply { isFilterBitmap = false }
        canvas.save()
        canvas.clipRect(left, top, right, bottom)
        canvas.drawBitmap(
            blocks,
            null,
            RectF(left.toFloat(), top.toFloat(), left + blocks.width * blockSize, top + blocks.height * blockSize),
            paint,
        )
        canvas.restore()
        blocks.recycle()
    }

    private fun blockEdges(start: Int, end: Int, blockSize: Float): List<Int> {
        val blocks = ceil((end - start) / blockSize).toInt()
        return List(blocks + 1) { index -> (start + (index * blockSize).roundToInt()).coerceAtMost(end) }.distinct()
    }

    private fun averageColor(bitmap: Bitmap, left: Int, top: Int, width: Int, height: Int): Int {
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, left, top, width, height)
        var red = 0L
        var green = 0L
        var blue = 0L
        var alpha = 0L
        for (color in pixels) {
            red += Color.red(color)
            green += Color.green(color)
            blue += Color.blue(color)
            alpha += Color.alpha(color)
        }
        val count = pixels.size
        return Color.argb((alpha / count).toInt(), (red / count).toInt(), (green / count).toInt(), (blue / count).toInt())
    }

    private fun colorMatrix(state: ImageEditState): ColorMatrix {
        val filter = when (state.filter) {
            ImageFilter.ORIGINAL -> ColorMatrix()
            ImageFilter.MONO -> ColorMatrix().apply { setSaturation(0f) }
            ImageFilter.VIVID -> ColorMatrix().apply { setSaturation(1.4f) }
            ImageFilter.SEPIA -> ColorMatrix(
                floatArrayOf(
                    0.393f, 0.769f, 0.189f, 0f, 0f,
                    0.349f, 0.686f, 0.168f, 0f, 0f,
                    0.272f, 0.534f, 0.131f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
        }
        val filterValues = filter.array
        val intensity = state.filterIntensity
        val weightedFilter = ColorMatrix(FloatArray(20) { index ->
            val identity = if (index % 6 == 0) 1f else 0f
            identity * (1f - intensity) + filterValues[index] * intensity
        })
        weightedFilter.postConcat(ColorMatrix().apply { setSaturation(state.saturation) })
        val warmth = state.warmth / 100f
        weightedFilter.postConcat(ColorMatrix().apply { setScale(1f + warmth, 1f, 1f - warmth, 1f) })
        val tint = state.tint / 100f
        weightedFilter.postConcat(ColorMatrix().apply { setScale(1f + 0.1f * tint, 1f - 0.2f * tint, 1f + 0.1f * tint, 1f) })
        // After the other colors, which would otherwise tint the greys.
        weightedFilter.postConcat(ColorMatrix().apply { setSaturation(1f - state.blackAndWhite / 100f) })
        val contrast = state.contrast
        val translation = state.brightness + 128f * (1f - contrast)
        val adjustment = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translation,
                0f, contrast, 0f, 0f, translation,
                0f, 0f, contrast, 0f, translation,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        weightedFilter.postConcat(adjustment)
        return weightedFilter
    }
}
