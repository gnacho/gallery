package app.galeria.data

import kotlin.math.abs
import kotlin.math.roundToInt

enum class ImageFilter { ORIGINAL, MONO, SEPIA, VIVID }

/** The proportions of a crop. Both numbers are zero when they do not fix any. */
enum class CropRatio(val horizontal: Int, val vertical: Int) {
    FREE(0, 0),
    ORIGINAL(0, 0),
    SQUARE(1, 1),
    THREE_FOUR(3, 4),
    FOUR_THREE(4, 3),
    NINE_SIXTEEN(9, 16),
    SIXTEEN_NINE(16, 9);

    /** The same proportions after a quarter turn. */
    fun turned(): CropRatio = when (this) {
        THREE_FOUR -> FOUR_THREE
        FOUR_THREE -> THREE_FOUR
        NINE_SIXTEEN -> SIXTEEN_NINE
        SIXTEEN_NINE -> NINE_SIXTEEN
        FREE, ORIGINAL, SQUARE -> this
    }
}

data class CropSpec(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    init {
        require(left >= 0f && top >= 0f && right <= 1f && bottom <= 1f)
        require(right > left && bottom > top)
    }
}

data class NormalizedPoint(val x: Float, val y: Float) {
    init {
        require(x in 0f..1f && y in 0f..1f)
    }

    /** On the nearest point that [packed] can tell. */
    internal fun packable(): NormalizedPoint = unpacked(packed())

    /** Both coordinates in one number, for the saved state. */
    internal fun packed(): Int = ((x * PACKED_RANGE).roundToInt() shl 16) or (y * PACKED_RANGE).roundToInt()

    internal companion object {
        private const val PACKED_RANGE = 65_535

        fun unpacked(packed: Int) =
            NormalizedPoint((packed ushr 16) / PACKED_RANGE.toFloat(), (packed and 0xFFFF) / PACKED_RANGE.toFloat())
    }
}

/** What a stroke draws, and how many points it takes. An area has its four corners, which a straightened photo tilts. */
enum class StrokeShape(val points: Int?) { FREEHAND(null), LINE(2), ARROW(2), RECTANGLE(4), CIRCLE(4) }

/** The points and the width are relative to the photo before it is turned and cropped, so that they stay on what they mark. */
data class DrawingStroke(
    val points: List<NormalizedPoint>,
    val color: Int,
    val widthFraction: Float = 0.02f,
    val shape: StrokeShape = StrokeShape.FREEHAND,
    /** Takes away what the strokes before it drew, and nothing else. */
    val eraser: Boolean = false,
) {
    init {
        require(points.isNotEmpty() && (shape.points == null || shape.points == points.size))
        require(widthFraction > 0f)
    }
}

/** Relative to the photo before it is turned and cropped, as [DrawingStroke]. */
data class MosaicRegion(val region: CropSpec, val blockFraction: Float = 1f / 64f) {
    init {
        require(blockFraction > 0f && blockFraction <= 1f)
    }
}

/**
 * A text or, with [sticker], an emoji. The center, the size and the angle are relative to the photo before it is turned
 * and cropped, as in [DrawingStroke], because a sticker may be there to hide something.
 */
data class TextOverlay(
    val text: String,
    val x: Float,
    val y: Float,
    val color: Int,
    /** The height of the letters, relative to the short side. */
    val sizeFraction: Float = 0.1f,
    /** Clockwise, from -180 to 180. */
    val rotation: Float = 0f,
    /** Written backwards on the photo, to be read on a mirrored one. */
    val mirrored: Boolean = false,
    val sticker: Boolean = false,
) {
    init {
        require(text.isNotBlank())
        require(x in 0f..1f && y in 0f..1f)
        require(sizeFraction > 0f)
        require(rotation in -180f..180f)
    }

    /** A text can still be read after mirroring the photo. A sticker is mirrored with it, and covers the same. */
    internal fun readable(upsideDown: Boolean): TextOverlay = if (sticker) this else copy(
        mirrored = !mirrored,
        rotation = if (upsideDown) normalizedDegrees(rotation + 180f) else rotation,
    )
}

/** The same angle from -180 to 180. */
internal fun normalizedDegrees(degrees: Float): Float = (degrees + 180f).mod(360f) - 180f

/** An area that stays sharp while the rest is blurred. Relative to the photo before it is turned and cropped. */
data class BlurSpec(
    /** A band that crosses the photo, at [rotation] degrees clockwise. Otherwise, a circle. */
    val linear: Boolean,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    /** Half the width of the area, relative to the short side. */
    val radiusFraction: Float = 0.3f,
    val rotation: Float = 0f,
    val intensity: Float = 0.5f,
) {
    init {
        require(x in 0f..1f && y in 0f..1f)
        require(radiusFraction > 0f)
        require(rotation in -180f..180f)
        require(intensity in 0f..1f)
    }
}

enum class FrameStyle { SOLID, ROUNDED, LINE, DOUBLE, INSTANT }

/** Unlike what is put on the photo, a frame goes around the result, whatever its crop is. */
data class BorderSpec(val widthFraction: Float, val color: Int, val style: FrameStyle = FrameStyle.SOLID) {
    init {
        require(widthFraction > 0f && widthFraction <= 0.25f)
    }
}

data class WatermarkSpec(val text: String, val lunar: Boolean = false) {
    init {
        require(text.isNotBlank())
    }
}

data class ImageEditState(
    val rotationDegrees: Int = 0,
    /** After the rotation. A vertical mirror is this one and half a turn. */
    val flipHorizontal: Boolean = false,
    /** Clockwise, around the center of the crop. */
    val straighten: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val filter: ImageFilter = ImageFilter.ORIGINAL,
    val filterIntensity: Float = 1f,
    val saturation: Float = 1f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val sharpness: Float = 0f,
    val blackAndWhite: Float = 0f,
    /** Relative to the turned photo. Straightening shrinks it as needed, see [CropGeometry.fit]. */
    val crop: CropSpec? = null,
    val cropRatio: CropRatio = CropRatio.FREE,
    val drawings: List<DrawingStroke> = emptyList(),
    val texts: List<TextOverlay> = emptyList(),
    val mosaics: List<MosaicRegion> = emptyList(),
    val blur: BlurSpec? = null,
    val border: BorderSpec? = null,
    val watermark: WatermarkSpec? = null,
) {
    init {
        require(rotationDegrees in 0..359 && rotationDegrees % 90 == 0)
        require(abs(straighten) <= MAX_STRAIGHTEN)
        require(brightness in -100f..100f)
        require(contrast in 0.5f..2f)
        require(highlights in -100f..100f)
        require(shadows in -100f..100f)
        require(filterIntensity in 0f..1f)
        require(saturation in 0f..2f)
        require(warmth in -100f..100f)
        require(tint in -100f..100f)
        require(sharpness in 0f..100f)
        require(blackAndWhite in 0f..100f)
    }

    /** False when saving would give the photo as it was. */
    val hasChanges: Boolean
        get() = copy(
            cropRatio = CropRatio.FREE,
            filterIntensity = if (filter == ImageFilter.ORIGINAL) 1f else filterIntensity,
        ) != ImageEditState()

    fun rotateClockwise(): ImageEditState = rotateCounterClockwise().rotateCounterClockwise().rotateCounterClockwise()

    fun rotateCounterClockwise(): ImageEditState = copy(
        // The mirror comes after the rotation and turns it around.
        rotationDegrees = (rotationDegrees + if (flipHorizontal) 90 else 270) % 360,
        crop = crop?.let { CropSpec(it.top, 1f - it.right, it.bottom, 1f - it.left) },
        cropRatio = cropRatio.turned(),
    )

    fun toggleFlip(): ImageEditState = copy(
        flipHorizontal = !flipHorizontal,
        straighten = 0f - straighten,
        crop = crop?.let { CropSpec(1f - it.right, it.top, 1f - it.left, it.bottom) },
        texts = texts.map { it.readable(upsideDown = false) },
    )

    fun toggleVerticalFlip(): ImageEditState = copy(
        flipHorizontal = !flipHorizontal,
        rotationDegrees = (rotationDegrees + 180) % 360,
        straighten = 0f - straighten,
        crop = crop?.let { CropSpec(it.left, 1f - it.bottom, it.right, 1f - it.top) },
        texts = texts.map { it.readable(upsideDown = true) },
    )

    fun reset(): ImageEditState = ImageEditState()

    /** The whole photo as it was taken, with its colors and what is drawn on it: what the crop tool works on. */
    fun uncropped(): ImageEditState = copy(
        rotationDegrees = 0,
        flipHorizontal = false,
        straighten = 0f,
        crop = null,
        cropRatio = CropRatio.FREE,
        border = null,
        watermark = null,
    )

    /** Without what is drawn over the finished colors, which is quick to draw again. */
    internal fun undecorated(): ImageEditState =
        copy(drawings = emptyList(), texts = emptyList(), border = null, watermark = null)

    companion object {
        const val MAX_STRAIGHTEN = 45f
    }
}
