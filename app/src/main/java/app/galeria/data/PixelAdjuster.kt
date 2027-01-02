package app.galeria.data

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.roundToInt

/** Changes the colors of a bitmap in place and row by row, so that a large photo needs no second copy. */
internal object PixelAdjuster {
    /**
     * [matrix] is a color matrix of 4 x 5. [detailScale] is how many pixels are as large as one of the preview,
     * so that sharpening the full photo looks as it did there.
     */
    fun apply(bitmap: Bitmap, matrix: FloatArray, highlights: Float, shadows: Float, sharpness: Float, detailScale: Float) {
        val gains = if (highlights == 0f && shadows == 0f) null else toneGains(highlights, shadows)
        val recolors = gains != null || !isIdentity(matrix)
        if (!recolors && sharpness == 0f) return
        val readRow = { y: Int, row: IntArray ->
            bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            if (recolors) recolor(row, matrix, gains)
        }
        if (sharpness == 0f) {
            val row = IntArray(bitmap.width)
            for (y in 0 until bitmap.height) {
                readRow(y, row)
                bitmap.setPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
            }
        } else {
            val radius = (1.5f * detailScale - 0.5f).roundToInt().coerceAtLeast(1)
            sharpen(bitmap, radius, sharpness / 100f * MAX_SHARPENING, readRow)
        }
    }

    /**
     * What to multiply a pixel by, for each luminance. Black and white stay where they are, and a lighter pixel
     * never ends darker than another, which would look like a negative.
     */
    internal fun toneGains(highlights: Float, shadows: Float): FloatArray {
        // Away from the middle tones the curve flattens sooner, so it is not as strong.
        val lift = shadows / 100f * if (shadows > 0f) 1.5f else 0.9f
        val light = highlights / 100f * if (highlights > 0f) 0.9f else 1.5f
        return FloatArray(256) { level ->
            val luminance = level / 255f
            val dark = 1f - luminance
            1f + lift * dark * dark + light * luminance * dark
        }
    }

    internal fun luminance(color: Int): Int =
        ((color shr 16 and 0xFF) * 54 + (color shr 8 and 0xFF) * 183 + (color and 0xFF) * 19) shr 8

    private fun isIdentity(matrix: FloatArray) =
        matrix.indices.all { abs(matrix[it] - if (it % 6 == 0) 1f else 0f) < 0.0001f }

    private fun recolor(row: IntArray, matrix: FloatArray, gains: FloatArray?) {
        for (x in row.indices) {
            val color = row[x]
            val gain = gains?.get(luminance(color)) ?: 1f
            val red = (color shr 16 and 0xFF) * gain
            val green = (color shr 8 and 0xFF) * gain
            val blue = (color and 0xFF) * gain
            row[x] = (color and 0xFF000000.toInt()) or
                (channel(matrix[0] * red + matrix[1] * green + matrix[2] * blue + matrix[4]) shl 16) or
                (channel(matrix[5] * red + matrix[6] * green + matrix[7] * blue + matrix[9]) shl 8) or
                channel(matrix[10] * red + matrix[11] * green + matrix[12] * blue + matrix[14])
        }
    }

    private fun channel(value: Float): Int = (value + 0.5f).toInt().coerceIn(0, 255)

    /** Adds to each pixel its difference with the mean luminance of the square around it. */
    private fun sharpen(bitmap: Bitmap, radius: Int, amount: Float, readRow: (Int, IntArray) -> Unit) {
        val width = bitmap.width
        val height = bitmap.height
        // The rows around the current one, already recolored but not sharpened.
        val rows = Array(minOf(2 * radius + 2, height)) { IntArray(width) }
        var loaded = -1
        fun row(y: Int): IntArray {
            val wanted = y.coerceIn(0, height - 1)
            while (loaded < wanted) {
                loaded++
                readRow(loaded, rows[loaded % rows.size])
            }
            return rows[wanted % rows.size]
        }
        val columns = IntArray(width)
        fun addRow(y: Int, sign: Int) {
            val row = row(y)
            for (x in 0 until width) columns[x] += sign * luminance(row[x])
        }
        for (y in -radius..radius) addRow(y, 1)
        val area = (2 * radius + 1) * (2 * radius + 1)
        val result = IntArray(width)
        for (y in 0 until height) {
            val row = row(y)
            var sum = 0
            for (x in -radius..radius) sum += columns[x.coerceIn(0, width - 1)]
            for (x in 0 until width) {
                val color = row[x]
                val detail = amount * (luminance(color) - sum / area.toFloat())
                result[x] = (color and 0xFF000000.toInt()) or
                    (channel((color shr 16 and 0xFF) + detail) shl 16) or
                    (channel((color shr 8 and 0xFF) + detail) shl 8) or
                    channel((color and 0xFF) + detail)
                sum += columns[minOf(x + radius + 1, width - 1)] - columns[maxOf(x - radius, 0)]
            }
            if (y < height - 1) {
                addRow(y - radius, -1)
                addRow(y + radius + 1, 1)
            }
            bitmap.setPixels(result, 0, width, 0, y, width, 1)
        }
    }

    private const val MAX_SHARPENING = 1.5f
}
