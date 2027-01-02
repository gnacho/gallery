package app.galeria.data

import android.graphics.Bitmap
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/** The blurred part of a photo as a small bitmap, which is transparent where the photo stays sharp. */
internal object PhotoBlur {
    /** The longest side. It bounds the memory, and gives the preview and the photo the same blur. */
    private const val MAX_SIDE = 1024

    /** [hide] draws on the small photo what must not come back from under the blur. */
    fun of(photo: Bitmap, spec: BlurSpec, hide: (Bitmap) -> Unit): Bitmap {
        val small = shrink(photo)
        hide(small)
        val width = small.width
        val height = small.height
        val pixels = IntArray(width * height)
        small.getPixels(pixels, 0, width, 0, 0, width, height)
        // Three boxes of this radius are close to a gaussian whose deviation is the same.
        val radius = (maxOf(width, height) * (0.002f + 0.028f * spec.intensity)).roundToInt().coerceAtLeast(1)
        val line = IntArray(maxOf(width, height))
        repeat(3) {
            for (y in 0 until height) blurLine(pixels, y * width, 1, width, radius, line)
            for (x in 0 until width) blurLine(pixels, x, width, height, radius, line)
        }
        mask(pixels, width, height, spec)
        small.setPixels(pixels, 0, width, 0, 0, width, height)
        return small
    }

    /** Averages every pixel, which a plain reduction of a large photo would skip. */
    private fun shrink(photo: Bitmap): Bitmap {
        val scale = minOf(1f, MAX_SIDE / maxOf(photo.width, photo.height).toFloat())
        val width = (photo.width * scale).roundToInt().coerceAtLeast(1)
        val height = (photo.height * scale).roundToInt().coerceAtLeast(1)
        val small = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val columns = IntArray(photo.width) { (it.toLong() * width / photo.width).toInt() }
        val sums = Array(4) { IntArray(width) }
        val counts = IntArray(width)
        val source = IntArray(photo.width)
        val result = IntArray(width)
        var next = 0
        for (y in 0 until height) {
            sums.forEach { it.fill(0) }
            counts.fill(0)
            val end = ((y + 1L) * photo.height / height).toInt()
            while (next < end) {
                photo.getPixels(source, 0, photo.width, 0, next++, photo.width, 1)
                for (x in source.indices) {
                    val column = columns[x]
                    val color = source[x]
                    for (channel in 0..3) sums[channel][column] += color ushr (8 * channel) and 0xFF
                    counts[column]++
                }
            }
            for (x in 0 until width) {
                result[x] = (0..3).fold(0) { color, channel -> color or (sums[channel][x] / counts[x] shl (8 * channel)) }
            }
            small.setPixels(result, 0, width, 0, y, width, 1)
        }
        return small
    }

    /** The mean of the pixels around each one, with the last ones repeated past the ends. */
    private fun blurLine(pixels: IntArray, start: Int, step: Int, count: Int, radius: Int, line: IntArray) {
        for (index in 0 until count) line[index] = pixels[start + index * step]
        val size = 2 * radius + 1
        var alpha = size / 2
        var red = alpha
        var green = alpha
        var blue = alpha
        fun add(color: Int, sign: Int) {
            alpha += sign * (color ushr 24)
            red += sign * (color shr 16 and 0xFF)
            green += sign * (color shr 8 and 0xFF)
            blue += sign * (color and 0xFF)
        }
        for (index in -radius..radius) add(line[index.coerceIn(0, count - 1)], 1)
        for (index in 0 until count) {
            pixels[start + index * step] =
                (alpha / size shl 24) or (red / size shl 16) or (green / size shl 8) or (blue / size)
            add(line[minOf(index + radius + 1, count - 1)], 1)
            add(line[maxOf(index - radius, 0)], -1)
        }
    }

    /** From nothing at the edge of the sharp area to everything at half its size further away. */
    private fun mask(pixels: IntArray, width: Int, height: Int, spec: BlurSpec) {
        val radius = spec.radiusFraction * minOf(width, height)
        val radians = Math.toRadians(spec.rotation.toDouble())
        val sine = sin(radians).toFloat()
        val cosine = cos(radians).toFloat()
        for (y in 0 until height) for (x in 0 until width) {
            val dx = x + 0.5f - spec.x * width
            val dy = y + 0.5f - spec.y * height
            val distance = if (spec.linear) abs(dy * cosine - dx * sine) else hypot(dx, dy)
            val part = ((distance / radius - 1f) * 2f).coerceIn(0f, 1f)
            val color = pixels[y * width + x]
            val alpha = ((color ushr 24) * part * part * (3f - 2f * part)).roundToInt()
            pixels[y * width + x] = (alpha shl 24) or (color and 0xFFFFFF)
        }
    }
}
