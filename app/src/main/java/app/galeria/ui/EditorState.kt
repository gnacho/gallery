package app.galeria.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.galeria.data.BorderSpec
import app.galeria.data.CropRatio
import app.galeria.data.CropSpec
import app.galeria.data.DrawingStroke
import app.galeria.data.ImageEditState
import app.galeria.data.ImageFilter
import app.galeria.data.MosaicRegion
import app.galeria.data.NormalizedPoint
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

/** As plain values, because what the system keeps may be read by a later version of the app. */
internal val ImageEditStateSaver = Saver<ImageEditState, ArrayList<Any?>>(
    save = { state ->
        arrayListOf(
            state.rotationDegrees,
            state.flipHorizontal,
            state.cropRatio.name,
            state.filter.name,
            floatArrayOf(
                state.straighten,
                state.brightness,
                state.contrast,
                state.highlights,
                state.shadows,
                state.filterIntensity,
                state.saturation,
                state.warmth,
                state.tint,
                state.sharpness,
                state.blackAndWhite,
            ),
            state.crop?.saved(),
            ArrayList(state.drawings.map { stroke ->
                arrayListOf<Any>(
                    stroke.color,
                    stroke.widthFraction,
                    FloatArray(stroke.points.size * 2) { stroke.points[it / 2].run { if (it % 2 == 0) x else y } },
                )
            }),
            ArrayList(state.texts.map { arrayListOf<Any>(it.text, it.x, it.y, it.color, it.sizeFraction) }),
            ArrayList(state.mosaics.map { arrayListOf<Any>(it.region.saved(), it.blockFraction) }),
            state.border?.let { arrayListOf<Any>(it.widthFraction, it.color) },
            state.watermark?.let { arrayListOf<Any>(it.text, it.lunar) },
        )
    },
    // Null starts with a clean edit.
    restore = { saved -> runCatching { restoredEdit(saved) }.getOrNull() },
)

private fun CropSpec.saved() = floatArrayOf(left, top, right, bottom)

private fun restoredCrop(saved: Any?) = (saved as FloatArray).let { CropSpec(it[0], it[1], it[2], it[3]) }

private fun restoredEdit(saved: List<Any?>): ImageEditState {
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
        drawings = rows(saved[6]).map { (color, width, points) ->
            DrawingStroke(
                (points as FloatArray).toList().chunked(2) { (x, y) -> NormalizedPoint(x, y) },
                color as Int,
                width as Float,
            )
        },
        texts = rows(saved[7]).map { (text, x, y, color, size) ->
            TextOverlay(text as String, x as Float, y as Float, color as Int, size as Float)
        },
        mosaics = rows(saved[8]).map { (region, block) -> MosaicRegion(restoredCrop(region), block as Float) },
        border = (saved[9] as List<*>?)?.let { (width, color) -> BorderSpec(width as Float, color as Int) },
        watermark = (saved[10] as List<*>?)?.let { (text, lunar) -> WatermarkSpec(text as String, lunar as Boolean) },
    )
}

private fun rows(saved: Any?): List<List<*>> = (saved as List<*>).map { it as List<*> }
