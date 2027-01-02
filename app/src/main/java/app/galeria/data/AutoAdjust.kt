package app.galeria.data

import android.graphics.Bitmap
import kotlin.math.roundToInt

/** Light and contrast chosen from the photo. They are plain slider values, so they can be corrected afterwards. */
internal data class AutoAdjust(val brightness: Float, val contrast: Float, val highlights: Float, val shadows: Float) {
    fun applyTo(state: ImageEditState): ImageEditState =
        state.copy(brightness = brightness, contrast = contrast, highlights = highlights, shadows = shadows)

    fun isIn(state: ImageEditState): Boolean = applyTo(state) == state

    companion object {
        val NONE = AutoAdjust(0f, 1f, 0f, 0f)

        fun of(photo: Bitmap): AutoAdjust {
            val histogram = IntArray(256)
            val row = IntArray(photo.width)
            for (y in 0 until photo.height step maxOf(1, photo.height / SAMPLES)) {
                photo.getPixels(row, 0, photo.width, 0, y, photo.width, 1)
                for (x in row.indices step maxOf(1, photo.width / SAMPLES)) histogram[PixelAdjuster.luminance(row[x])]++
            }
            return of(histogram)
        }

        internal fun of(histogram: IntArray): AutoAdjust {
            val total = histogram.sum()
            val darkest = percentile(histogram, total * 0.01f)
            val lightest = percentile(histogram, total * 0.99f)
            // A plain surface or a page of fog has no contrast to recover, only noise to amplify.
            if (lightest - darkest < 32) return NONE
            val contrast = ((245f / (lightest - darkest)).coerceIn(1f, 1.5f) * 100).roundToInt() / 100f
            val brightness = (contrast * (128f - (darkest + lightest) / 2f)).roundToInt().coerceIn(-40, 40).toFloat()
            val mean = histogram.indices.sumOf { it.toLong() * histogram[it] } / total.toFloat()
            val average = (contrast * mean + brightness + 128f * (1f - contrast)) / 255f
            return AutoAdjust(
                brightness = brightness,
                contrast = contrast,
                highlights = -((average - 0.55f) * 200).roundToInt().coerceIn(0, 50).toFloat() + 0f,
                shadows = ((0.45f - average) * 200).roundToInt().coerceIn(0, 50).toFloat(),
            )
        }

        private fun percentile(histogram: IntArray, count: Float): Int {
            var seen = 0
            return histogram.indices.first { level ->
                seen += histogram[level]
                seen >= count
            }
        }

        private const val SAMPLES = 512
    }
}
