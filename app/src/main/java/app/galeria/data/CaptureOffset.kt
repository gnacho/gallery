package app.galeria.data

import androidx.exifinterface.media.ExifInterface
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale
import kotlin.math.abs

private const val ZONE_STEP_MILLIS = 15 * 60_000L
private const val MAX_OFFSET_MILLIS = 14 * 3_600_000L
private const val TOLERANCE_MILLIS = 1_000L

private val EXIF_DATE = DateTimeFormatter.ofPattern("uuuu:MM:dd HH:mm:ss", Locale.ROOT)

/**
 * The OffsetTimeOriginal to add to a copy so that MediaStore keeps its capture date, or null to add none.
 *
 * MediaStore ignores a capture date without an offset unless the file is about as old as the photo, and a copy
 * is always new. [capturedMillis] is the instant MediaStore holds for the original, [tag] reads its EXIF.
 *
 * That instant may itself be a guess that MediaStore made from the file's modification time, and DATE_TAKEN does
 * not tell a guess from a real value. The copy then keeps the original's place in the timeline, but the offset can
 * name a zone the photo was not taken in. The alternative is losing the date.
 */
internal fun missingCaptureOffset(capturedMillis: Long?, tag: (String) -> String?): String? {
    if (capturedMillis == null || !tag(ExifInterface.TAG_OFFSET_TIME_ORIGINAL).isNullOrBlank()) return null
    val localTime = tag(ExifInterface.TAG_DATETIME_ORIGINAL) ?: return null
    return offsetBetween(localTime, capturedMillis)
}

private fun offsetBetween(localTime: String, capturedMillis: Long): String? {
    val localMillis = try {
        LocalDateTime.parse(localTime, EXIF_DATE).toInstant(ZoneOffset.UTC).toEpochMilli()
    } catch (_: DateTimeParseException) {
        // Cameras without a set clock write zeros or blanks, which is no date at all.
        return null
    }
    val difference = localMillis - capturedMillis
    val offset = Math.floorDiv(difference + ZONE_STEP_MILLIS / 2, ZONE_STEP_MILLIS) * ZONE_STEP_MILLIS
    if (abs(difference - offset) > TOLERANCE_MILLIS || abs(offset) > MAX_OFFSET_MILLIS) return null
    val minutes = abs(offset) / 60_000
    return String.format(Locale.ROOT, "%s%02d:%02d", if (offset < 0) "-" else "+", minutes / 60, minutes % 60)
}
