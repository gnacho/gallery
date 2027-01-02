package app.galeria.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MediaDetailsReaderTest {
    @Test
    fun cameraSaysItsMakeOnce() {
        assertEquals("Canon EOS 80D", MediaDetailsReader.cameraName("Canon", "Canon EOS 80D"))
        assertEquals("Google Pixel 8", MediaDetailsReader.cameraName("Google", "Pixel 8 "))
        assertEquals("Pixel 8", MediaDetailsReader.cameraName(" ", "Pixel 8"))
        assertNull(MediaDetailsReader.cameraName(null, null))
    }
}
