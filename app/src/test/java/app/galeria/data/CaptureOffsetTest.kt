package app.galeria.data

import androidx.exifinterface.media.ExifInterface
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

class CaptureOffsetTest {
    @Test
    fun derivesTheOffsetFromTheCaptureInstant() {
        assertEquals("+01:00", offsetFor("2019-03-10T07:15:00Z"))
        assertEquals("+05:30", offsetFor("2019-03-10T02:45:00Z"))
        assertEquals("-03:30", offsetFor("2019-03-10T11:45:00Z"))
        assertEquals("+00:00", offsetFor("2019-03-10T08:15:00Z"))
        assertEquals("+14:00", offsetFor("2019-03-09T18:15:00Z"))
    }

    @Test
    fun toleratesTheSubsecondsOfTheCaptureInstant() {
        assertEquals("+01:00", offsetFor("2019-03-10T07:15:00.987Z"))
        assertEquals("-03:30", offsetFor("2019-03-10T11:45:00.987Z"))
    }

    @Test
    fun rejectsDifferencesThatAreNotATimeZone() {
        assertEquals(null, offsetFor("2019-03-10T07:22:41Z"))
        assertEquals(null, offsetFor("2019-03-10T07:15:02Z"))
        assertEquals(null, offsetFor("2019-03-09T18:00:00Z"))
        assertEquals(null, offsetFor("2024-06-01T07:15:00Z"))
    }

    @Test
    fun neverOverwritesAnExistingOffset() {
        val tags = mapOf(
            ExifInterface.TAG_DATETIME_ORIGINAL to LOCAL_TIME,
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "+09:00",
        )

        assertEquals(null, missingCaptureOffset(CAPTURED, tags::get))
    }

    @Test
    fun writesNothingWithoutAUsableDateOrInstant() {
        assertEquals(null, missingCaptureOffset(CAPTURED, mapOf(ExifInterface.TAG_DATETIME to LOCAL_TIME)::get))
        val unset = mapOf(ExifInterface.TAG_DATETIME_ORIGINAL to "0000:00:00 00:00:00")
        assertEquals(null, missingCaptureOffset(CAPTURED, unset::get))
        assertEquals(null, missingCaptureOffset(null, mapOf(ExifInterface.TAG_DATETIME_ORIGINAL to LOCAL_TIME)::get))
    }

    private fun offsetFor(captured: String): String? {
        val tags = mapOf(ExifInterface.TAG_DATETIME_ORIGINAL to LOCAL_TIME)
        return missingCaptureOffset(Instant.parse(captured).toEpochMilli(), tags::get)
    }

    private companion object {
        const val LOCAL_TIME = "2019:03:10 08:15:00"
        const val CAPTURED = 1_552_202_100_000L
    }
}
