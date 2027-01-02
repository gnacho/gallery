package app.galeria.ui

import android.os.Bundle
import android.os.Parcel
import androidx.compose.runtime.saveable.SaverScope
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
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class EditHistorySaverTest {
    @Test
    fun everyFieldComesBackFromASavedState() {
        val state = ImageEditState(
            rotationDegrees = 270,
            flipHorizontal = true,
            straighten = -12.5f,
            brightness = 1f,
            contrast = 1.2f,
            highlights = 3f,
            shadows = 4f,
            filter = ImageFilter.SEPIA,
            filterIntensity = 0.5f,
            saturation = 1.6f,
            warmth = 7f,
            tint = 8f,
            sharpness = 9f,
            blackAndWhite = 10f,
            crop = CropSpec(0.1f, 0.2f, 0.7f, 0.8f),
            cropRatio = CropRatio.THREE_FOUR,
            drawings = listOf(DrawingStroke(listOf(NormalizedPoint(0.1f, 0.2f), NormalizedPoint(0.3f, 0.4f)).map { it.packable() }, -65536, 0.01f, StrokeShape.ARROW, eraser = true)),
            texts = listOf(TextOverlay("Hola", 0.1f, 0.2f, -1, 0.3f, rotation = 30f, mirrored = true, sticker = true)),
            mosaics = listOf(MosaicRegion(CropSpec(0.1f, 0.1f, 0.2f, 0.2f), 0.02f)),
            border = BorderSpec(0.03f, -1, FrameStyle.INSTANT),
            watermark = WatermarkSpec("Luna", lunar = true),
            blur = BlurSpec(linear = true, x = 0.1f, y = 0.2f, radiusFraction = 0.4f, rotation = -50f, intensity = 0.7f),
        )
        val history = EditHistory().change(ImageEditState(warmth = 3f)).change(state).undo()

        assertEquals(history, roundTrip(history))
        assertEquals(state, roundTrip(history)?.redo()?.state)
        assertEquals(EditHistory(), roundTrip(EditHistory()))
    }

    @Test
    fun aGreatManyStrokesStayFarFromTheLimitOfTheSystem() {
        val history = (1..400).fold(EditHistory()) { history, stroke ->
            val points = List(500) { NormalizedPoint(it / 500f, stroke / 400f).packable() }
            history.change(history.state.copy(drawings = history.state.drawings + DrawingStroke(points, stroke)))
        }
        val parcel = parcel(history)
        assertTrue(parcel.dataSize() < 400_000, "${parcel.dataSize()} bytes")
        assertEquals(400, restored(parcel)?.state?.drawings?.size)
    }

    @Test
    fun theSettingsOfTheToolsComeBack() {
        val markup = MarkupState().apply {
            draw = MarkupOption.ERASER
            text = MarkupOption.TURN
            sticker = MarkupOption.SIZE
            frame = MarkupOption.SIZE
            blur = MarkupOption.TURN
            shape = StrokeShape.CIRCLE
            drawColor = 1
            textColor = 2
            drawSize = 7f
            selected = 3
        }
        fun save(state: MarkupState) = with(MarkupState.Saver) { SaverScope { true }.save(state) }
        val saved = requireNotNull(save(markup))
        assertEquals(saved, save(requireNotNull(MarkupState.Saver.restore(saved))))
    }

    @Test
    fun whatCannotBeReadStartsAgain() {
        assertNull(EditHistorySaver.restore(arrayListOf("something else")))
    }

    private fun roundTrip(history: EditHistory): EditHistory? = restored(parcel(history))

    /** As when the system stops the app. */
    private fun parcel(history: EditHistory): Parcel {
        val saved = with(EditHistorySaver) { SaverScope { true }.save(history) }
        return Parcel.obtain().apply { writeBundle(Bundle().apply { putSerializable("state", saved) }) }
    }

    private fun restored(parcel: Parcel): EditHistory? {
        parcel.setDataPosition(0)
        val bundle = requireNotNull(parcel.readBundle(javaClass.classLoader))
        @Suppress("UNCHECKED_CAST", "DEPRECATION")
        return EditHistorySaver.restore(bundle.getSerializable("state") as ArrayList<Any?>)
    }
}
