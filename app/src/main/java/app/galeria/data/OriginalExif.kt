package app.galeria.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.InputStream

/** Carries the metadata that still holds after an edit from the original photo to the exported JPEG. */
internal object OriginalExif {
    fun copy(resolver: ContentResolver, source: Uri, target: File, withLocation: Boolean) {
        val located = if (withLocation) openWithLocation(resolver, source) else null
        val stream = located ?: requireNotNull(resolver.openInputStream(source)) { "The original image cannot be opened" }
        val original = stream.use { ExifInterface(it) }
        ExifInterface(target).apply {
            // MediaStore blanks the GPS tags of a plain stream, so there is nothing valid to copy from it.
            // Some providers keep the tags and blank them, which must not become a position in the copy.
            val tags = if (located != null && original.latLong != null) PHOTO_TAGS + GPS_TAGS else PHOTO_TAGS
            tags.forEach { tag -> original.getAttribute(tag)?.let { setAttribute(tag, it) } }
            missingCaptureOffset(captureInstant(resolver, source), original::getAttribute)
                ?.let { setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, it) }
            // The decoder already turned the pixels upright.
            setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            saveAttributes()
        }
    }

    /** Null when the provider has no original to give, as with an image that another app shares. */
    private fun openWithLocation(resolver: ContentResolver, source: Uri): InputStream? = try {
        // Only MediaStore hides the position. Any other provider hands over its bytes as they are, and may
        // refuse a URI that asks for the original.
        resolver.openInputStream(OriginalMedia.uri(source, withLocation = source.isInMediaStore))
    } catch (error: Exception) {
        Log.w(TAG, "Copying the EXIF without GPS", error)
        null
    }

    /**
     * Read here and not from [MediaItem.dateTakenMillis], which falls back to the date the file was added.
     * Only MediaStore is sure to have this column, so any other provider may reject the query.
     */
    private fun captureInstant(resolver: ContentResolver, source: Uri): Long? = try {
        resolver.query(source, arrayOf(MediaStore.MediaColumns.DATE_TAKEN), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0).takeIf { it > 0 } else null
        }
    } catch (error: Exception) {
        Log.w(TAG, "The provider does not know the capture date", error)
        null
    }

    private const val TAG = "OriginalExif"

    private val PHOTO_TAGS = listOf(
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_OFFSET_TIME,
        ExifInterface.TAG_OFFSET_TIME_ORIGINAL,
        ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME,
        ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_LENS_MAKE,
        ExifInterface.TAG_LENS_MODEL,
        ExifInterface.TAG_LENS_SPECIFICATION,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_EXPOSURE_PROGRAM,
        ExifInterface.TAG_EXPOSURE_MODE,
        ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY,
        ExifInterface.TAG_SENSITIVITY_TYPE,
        ExifInterface.TAG_ISO_SPEED,
        ExifInterface.TAG_SHUTTER_SPEED_VALUE,
        ExifInterface.TAG_APERTURE_VALUE,
        ExifInterface.TAG_MAX_APERTURE_VALUE,
        ExifInterface.TAG_BRIGHTNESS_VALUE,
        ExifInterface.TAG_METERING_MODE,
        ExifInterface.TAG_LIGHT_SOURCE,
        ExifInterface.TAG_FLASH,
        ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
        ExifInterface.TAG_WHITE_BALANCE,
        ExifInterface.TAG_DIGITAL_ZOOM_RATIO,
        ExifInterface.TAG_SCENE_CAPTURE_TYPE,
    )

    private val GPS_TAGS = listOf(
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_SPEED,
        ExifInterface.TAG_GPS_SPEED_REF,
        ExifInterface.TAG_GPS_TRACK,
        ExifInterface.TAG_GPS_TRACK_REF,
        ExifInterface.TAG_GPS_IMG_DIRECTION,
        ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
        ExifInterface.TAG_GPS_DOP,
        ExifInterface.TAG_GPS_H_POSITIONING_ERROR,
    )
}
