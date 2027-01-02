package app.galeria.data

import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.Gainmap
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * The gain map of an Ultra HDR photo after an edit. It says how much brighter each part is on an HDR screen, and it
 * also shows the shapes of the photo, so it has to hide what the edit hides.
 */
internal object EditedGainmap {
    /** [original] belongs to the photo before [state]. */
    fun of(original: Gainmap, state: ImageEditState): Gainmap {
        val source = opaque(original.gainmapContents)
        val edited = try {
            ImageEditorRenderer.renderPhoto(source, onGainmap(state))
        } finally {
            source.recycle()
        }
        neutralizeDecorations(edited, source.width, source.height, state, neutralColor(original))
        return Gainmap(edited).apply {
            original.ratioMin.let { setRatioMin(it[0], it[1], it[2]) }
            original.ratioMax.let { setRatioMax(it[0], it[1], it[2]) }
            original.gamma.let { setGamma(it[0], it[1], it[2]) }
            original.epsilonSdr.let { setEpsilonSdr(it[0], it[1], it[2]) }
            original.epsilonHdr.let { setEpsilonHdr(it[0], it[1], it[2]) }
            displayRatioForFullHdr = original.displayRatioForFullHdr
            minDisplayRatioForHdrTransition = original.minDisplayRatioForHdrTransition
        }
    }

    /** The colors of the photo do not change its gain, but a gain with color would tint a photo in grey. */
    private fun onGainmap(state: ImageEditState) = ImageEditState(
        rotationDegrees = state.rotationDegrees,
        flipHorizontal = state.flipHorizontal,
        straighten = state.straighten,
        crop = state.crop,
        cropRatio = state.cropRatio,
        mosaics = state.mosaics,
        blur = state.blur,
        blackAndWhite = when {
            state.filter == ImageFilter.MONO || state.filter == ImageFilter.SEPIA -> 100f * state.filterIntensity
            state.saturation < 1f -> 100f * (1f - state.saturation)
            else -> 0f
        }.coerceAtLeast(state.blackAndWhite),
    )

    /** A map of one channel is decoded as transparency, which the renderer would take for a see-through photo. */
    private fun opaque(contents: Bitmap): Bitmap {
        val width = contents.width
        val height = contents.height
        val readable = if (contents.config == Bitmap.Config.HARDWARE) contents.copy(Bitmap.Config.ARGB_8888, false) else contents
        val single = readable.config == Bitmap.Config.ALPHA_8
        // Reading a pixel converts it from the color space of the map, and its values are not colors.
        val space = readable.colorSpace?.takeIf { !single && it is ColorSpace.Rgb } ?: ColorSpace.get(ColorSpace.Named.SRGB)
        val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val row = IntArray(width)
        val srgb = ColorSpace.get(ColorSpace.Named.SRGB)
        val back = if (space == srgb) null else ColorSpace.connect(srgb, space)
        for (y in 0 until height) {
            readable.getPixels(row, 0, width, 0, y, width, 1)
            for (x in row.indices) {
                row[x] = when {
                    single -> (row[x] ushr 24) * 0x010101
                    back != null -> back.transform((row[x] shr 16 and 0xFF) / 255f, (row[x] shr 8 and 0xFF) / 255f, (row[x] and 0xFF) / 255f)
                        .let { packed(it[0], it[1], it[2]) }
                    else -> row[x]
                } or OPAQUE
            }
            result.setPixels(row, 0, width, 0, y, width, 1)
        }
        if (readable !== contents) readable.recycle()
        return result
    }

    /** Whatever is drawn over the photo has the brightness it was given. */
    private fun neutralizeDecorations(edited: Bitmap, photoWidth: Int, photoHeight: Int, state: ImageEditState, neutral: Int) {
        if (state.undecorated() == state) return
        val decorations = Bitmap.createBitmap(edited.width, edited.height, Bitmap.Config.ARGB_8888)
        ImageEditorRenderer.decorate(decorations, photoWidth, photoHeight, state)
        val over = IntArray(edited.width)
        val row = IntArray(edited.width)
        for (y in 0 until edited.height) {
            decorations.getPixels(over, 0, edited.width, 0, y, edited.width, 1)
            edited.getPixels(row, 0, edited.width, 0, y, edited.width, 1)
            // Also where it is only half covered: what is under a sticker must not show around it.
            for (x in row.indices) if (over[x] ushr 24 != 0) row[x] = neutral
            edited.setPixels(row, 0, edited.width, 0, y, edited.width, 1)
        }
        decorations.recycle()
    }

    /** What the map says where an HDR screen shows the photo as any other. */
    internal fun neutralColor(map: Gainmap): Int {
        val values = FloatArray(3) { channel ->
            val low = ln(map.ratioMin[channel])
            val high = ln(map.ratioMax[channel])
            if (high <= low) 0f else ((0f - low) / (high - low)).coerceIn(0f, 1f).pow(map.gamma[channel])
        }
        return packed(values[0], values[1], values[2])
    }

    private fun packed(red: Float, green: Float, blue: Float) =
        OPAQUE or (level(red) shl 16) or (level(green) shl 8) or level(blue)

    private fun level(value: Float) = (value.coerceIn(0f, 1f) * 255f).roundToInt()

    private const val OPAQUE = 0xFF000000.toInt()
}
