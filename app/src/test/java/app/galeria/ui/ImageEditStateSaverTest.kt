package app.galeria.ui

import android.os.Bundle
import android.os.Parcel
import androidx.compose.runtime.saveable.SaverScope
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
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ImageEditStateSaverTest {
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
            drawings = listOf(DrawingStroke(listOf(NormalizedPoint(0.1f, 0.2f), NormalizedPoint(0.3f, 0.4f)), -65536, 0.01f)),
            texts = listOf(TextOverlay("Hola", 0.1f, 0.2f, -1, 0.3f)),
            mosaics = listOf(MosaicRegion(CropSpec(0.1f, 0.1f, 0.2f, 0.2f), 0.02f)),
            border = BorderSpec(0.03f, -1),
            watermark = WatermarkSpec("Luna", lunar = true),
        )

        assertEquals(state, roundTrip(state))
        assertEquals(ImageEditState(), roundTrip(ImageEditState()))
    }

    @Test
    fun whatCannotBeReadStartsAgain() {
        assertNull(ImageEditStateSaver.restore(arrayListOf("something else")))
    }

    /** Through a parcel, as when the system stops the app. */
    private fun roundTrip(state: ImageEditState): ImageEditState? {
        val saved = with(ImageEditStateSaver) { SaverScope { true }.save(state) }
        val parcel = Parcel.obtain()
        parcel.writeBundle(Bundle().apply { putSerializable("state", saved) })
        parcel.setDataPosition(0)
        val restored = requireNotNull(parcel.readBundle(javaClass.classLoader))
        @Suppress("UNCHECKED_CAST", "DEPRECATION")
        return ImageEditStateSaver.restore(restored.getSerializable("state") as ArrayList<Any?>)
    }
}
