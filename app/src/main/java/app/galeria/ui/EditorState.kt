package app.galeria.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.galeria.data.BlurSpec
import app.galeria.data.BorderSpec
import app.galeria.data.CropRatio
import app.galeria.data.CropSpec
import app.galeria.data.DrawingStroke
import app.galeria.data.EditHistory
import app.galeria.data.FrameStyle
import app.galeria.data.ImageEditState
import app.galeria.data.ImageFilter
import app.galeria.data.MosaicRegion
import app.galeria.data.NormalizedPoint
import app.galeria.data.StrokeShape
import app.galeria.data.TextOverlay
import app.galeria.data.WatermarkSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Runs the saves of the editor, which go on and are still reported when the activity is recreated. */
internal class EditorSaves : ViewModel() {
    class Finished(val uri: String, val failure: Throwable?)

    private var running by mutableStateOf(emptyList<String>())

    /** What ended and has not been reported yet. */
    var finished by mutableStateOf(emptyList<Finished>())
        private set

    /** Also until its end is reported, so that it cannot be started twice. */
    fun isRunning(uri: String) = uri in running

    fun start(uri: String, save: () -> Unit) {
        running = running + uri
        viewModelScope.launch {
            val failure = withContext(Dispatchers.IO) { runCatching(save).exceptionOrNull() }
            finished = finished + Finished(uri, failure)
        }
    }

    fun reported(ended: List<Finished>) {
        finished = finished - ended.toSet()
        running = running - ended.map { it.uri }.toSet()
    }
}

/** In numbers of four bytes. The system allows about 1 MB for everything that the app saves. */
internal const val SAVED_EDIT_BUDGET = 60_000

/** As plain values, because what the system keeps may be read by a later version of the app. */
internal val EditHistorySaver = Saver<EditHistory, ArrayList<Any?>>(
    save = { current ->
        val history = current.fitting(SAVED_EDIT_BUDGET)
        // Once each, however many steps they are in.
        val strokes = LinkedHashMap<DrawingStroke, Int>()
        history.steps.forEach { step -> step.drawings.forEach { strokes.getOrPut(it) { strokes.size } } }
        arrayListOf(
            history.index,
            ArrayList(strokes.keys.map { stroke ->
                arrayListOf<Any>(
                    stroke.color,
                    stroke.widthFraction,
                    stroke.shape.name,
                    stroke.eraser,
                    IntArray(stroke.points.size) { stroke.points[it].packed() },
                )
            }),
            ArrayList(history.steps.map { it.saved(strokes) }),
        )
    },
    // Null starts with a clean edit.
    restore = { saved -> runCatching { restoredHistory(saved) }.getOrNull() },
)

private fun ImageEditState.saved(strokes: Map<DrawingStroke, Int>): ArrayList<Any?> = arrayListOf(
    rotationDegrees,
    flipHorizontal,
    cropRatio.name,
    filter.name,
    floatArrayOf(
        straighten,
        brightness,
        contrast,
        highlights,
        shadows,
        filterIntensity,
        saturation,
        warmth,
        tint,
        sharpness,
        blackAndWhite,
    ),
    crop?.saved(),
    drawings.map { strokes.getValue(it) }.toIntArray(),
    ArrayList(texts.map { arrayListOf<Any>(it.text, it.x, it.y, it.color, it.sizeFraction, it.rotation, it.mirrored, it.sticker) }),
    ArrayList(mosaics.map { arrayListOf<Any>(it.region.saved(), it.blockFraction) }),
    border?.let { arrayListOf<Any>(it.widthFraction, it.color, it.style.name) },
    watermark?.let { arrayListOf<Any>(it.text, it.lunar) },
    blur?.let { arrayListOf<Any>(it.linear, it.x, it.y, it.radiusFraction, it.rotation, it.intensity) },
)

private fun CropSpec.saved() = floatArrayOf(left, top, right, bottom)

private fun restoredCrop(saved: Any?) = (saved as FloatArray).let { CropSpec(it[0], it[1], it[2], it[3]) }

private fun restoredHistory(saved: List<Any?>): EditHistory {
    val strokes = rows(saved[1]).map { (color, width, shape, eraser, points) ->
        DrawingStroke(
            (points as IntArray).map(NormalizedPoint::unpacked),
            color as Int,
            width as Float,
            StrokeShape.valueOf(shape as String),
            eraser as Boolean,
        )
    }
    return EditHistory(rows(saved[2]).map { restoredEdit(it, strokes) }, saved[0] as Int)
}

private fun restoredEdit(saved: List<Any?>, strokes: List<DrawingStroke>): ImageEditState {
    val values = saved[4] as FloatArray
    return ImageEditState(
        rotationDegrees = saved[0] as Int,
        flipHorizontal = saved[1] as Boolean,
        cropRatio = CropRatio.valueOf(saved[2] as String),
        filter = ImageFilter.valueOf(saved[3] as String),
        straighten = values[0],
        brightness = values[1],
        contrast = values[2],
        highlights = values[3],
        shadows = values[4],
        filterIntensity = values[5],
        saturation = values[6],
        warmth = values[7],
        tint = values[8],
        sharpness = values[9],
        blackAndWhite = values[10],
        crop = saved[5]?.let(::restoredCrop),
        drawings = (saved[6] as IntArray).map(strokes::get),
        texts = rows(saved[7]).map {
            TextOverlay(
                text = it[0] as String,
                x = it[1] as Float,
                y = it[2] as Float,
                color = it[3] as Int,
                sizeFraction = it[4] as Float,
                rotation = it[5] as Float,
                mirrored = it[6] as Boolean,
                sticker = it[7] as Boolean,
            )
        },
        mosaics = rows(saved[8]).map { (region, block) -> MosaicRegion(restoredCrop(region), block as Float) },
        border = (saved[9] as List<*>?)?.let { (width, color, style) ->
            BorderSpec(width as Float, color as Int, FrameStyle.valueOf(style as String))
        },
        watermark = (saved[10] as List<*>?)?.let { (text, lunar) -> WatermarkSpec(text as String, lunar as Boolean) },
        blur = (saved[11] as List<*>?)?.let {
            BlurSpec(
                linear = it[0] as Boolean,
                x = it[1] as Float,
                y = it[2] as Float,
                radiusFraction = it[3] as Float,
                rotation = it[4] as Float,
                intensity = it[5] as Float,
            )
        },
    )
}

private fun rows(saved: Any?): List<List<*>> = (saved as List<*>).map { it as List<*> }
