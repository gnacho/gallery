package app.galeria.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Gainmap
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditedGainmapTest {
    /** Bright on the left half. */
    private fun map(config: Bitmap.Config = Bitmap.Config.ARGB_8888): Gainmap {
        val contents = Bitmap.createBitmap(80, 60, config)
        for (y in 0 until 60) for (x in 0 until 80) {
            val level = if (x < 40) 200 else 20
            contents.setPixel(x, y, if (config == Bitmap.Config.ALPHA_8) level shl 24 else Color.rgb(level, level, level))
        }
        return Gainmap(contents).apply {
            setRatioMin(0.5f, 0.5f, 0.5f)
            setRatioMax(8f, 8f, 8f)
            setGamma(1f, 1f, 1f)
            displayRatioForFullHdr = 6f
        }
    }

    private fun Gainmap.level(x: Int, y: Int) = Color.red(gainmapContents.getPixel(x, y))

    @Test
    fun followsTheShapeOfThePhoto() {
        val edited = EditedGainmap.of(map(), ImageEditState(rotationDegrees = 90, crop = CropSpec(0f, 0f, 1f, 0.5f)))

        assertEquals(60, edited.gainmapContents.width)
        assertEquals(40, edited.gainmapContents.height)
        assertEquals(200, edited.level(30, 5))
        assertEquals(200, edited.level(30, 35))
        assertEquals(20, EditedGainmap.of(map(), ImageEditState(flipHorizontal = true)).level(5, 30))
    }

    @Test
    fun keepsTheNumbersOfTheMap() {
        val edited = EditedGainmap.of(map(), ImageEditState(brightness = 50f))

        assertEquals(200, edited.level(5, 30), "The colors of the photo are not those of the map")
        assertEquals(0.5f, edited.ratioMin[0])
        assertEquals(8f, edited.ratioMax[2])
        assertEquals(6f, edited.displayRatioForFullHdr)
    }

    @Test
    fun readsAMapOfOneChannel() {
        val edited = EditedGainmap.of(map(Bitmap.Config.ALPHA_8), ImageEditState(brightness = 10f))

        assertEquals(200, edited.level(5, 30))
        assertEquals(20, edited.level(75, 30))
    }

    @Test
    fun hidesWhatAStickerHides() {
        val sticker = TextOverlay("\u2588", 0.5f, 0.5f, Color.WHITE, sizeFraction = 0.5f, sticker = true)
        val edited = EditedGainmap.of(map(), ImageEditState(texts = listOf(sticker)))

        // log2 of 1 is a quarter of the way from 0.5 to 8.
        assertEquals(64, edited.level(40, 30))
        assertEquals(64, edited.level(38, 30))
        assertEquals(200, edited.level(2, 2))
        assertEquals(20, edited.level(77, 2))
    }

    @Test
    fun hidesWhatAMosaicHides() {
        val mosaic = MosaicRegion(CropSpec(0.25f, 0f, 0.75f, 1f), blockFraction = 0.5f)
        val edited = EditedGainmap.of(map(), ImageEditState(mosaics = listOf(mosaic)))

        assertTrue(edited.level(39, 30) in 100..120, "The edge shows: ${edited.level(39, 30)}")
        assertEquals(edited.level(39, 30), edited.level(41, 30))
        assertEquals(200, edited.level(5, 30))
    }
}
