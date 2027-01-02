package app.galeria.data

import android.content.Context
import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import androidx.exifinterface.media.ExifInterface
import app.galeria.R

data class DetailEntry(val label: String, val value: String)

data class MediaDetails(
    val item: MediaItem,
    val entries: List<DetailEntry>,
    val histogram: IntArray,
    val latitude: Double?,
    val longitude: Double?,
    val camera: String? = null,
    /** From the root of the storage, or none for what is not in MediaStore. */
    val path: String? = null,
    val place: String? = null,
)

object MediaDetailsReader {
    fun read(context: Context, item: MediaItem): MediaDetails {
        val resolver = context.contentResolver
        val entries = mutableListOf<DetailEntry>()
        var latitude: Double? = null
        var longitude: Double? = null
        var camera: String? = null
        if (item.mimeType.startsWith("image/")) {
            val uri = OriginalMedia.uri(Uri.parse(item.uri), item.isInMediaStore && OriginalMedia.canReadLocation(context))
            resolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                val tags = listOf(
                    context.getString(R.string.exif_date_original) to ExifInterface.TAG_DATETIME_ORIGINAL,
                    context.getString(R.string.exif_iso) to ExifInterface.TAG_ISO_SPEED,
                    context.getString(R.string.exif_exposure) to ExifInterface.TAG_EXPOSURE_TIME,
                    context.getString(R.string.exif_aperture) to ExifInterface.TAG_F_NUMBER,
                    context.getString(R.string.exif_focal_length) to ExifInterface.TAG_FOCAL_LENGTH,
                    context.getString(R.string.exif_white_balance) to ExifInterface.TAG_WHITE_BALANCE,
                    context.getString(R.string.exif_flash) to ExifInterface.TAG_FLASH,
                    context.getString(R.string.exif_software) to ExifInterface.TAG_SOFTWARE,
                )
                tags.forEach { (label, tag) ->
                    exif.getAttribute(tag)?.takeIf { it.isNotBlank() }?.let { entries += DetailEntry(label, it) }
                }
                camera = cameraName(exif.getAttribute(ExifInterface.TAG_MAKE), exif.getAttribute(ExifInterface.TAG_MODEL))
                exif.latLong?.let { coordinates ->
                    if (coordinates.size == 2) {
                        latitude = coordinates[0]
                        longitude = coordinates[1]
                    }
                }
            }
        }
        val histogram = if (item.mimeType.startsWith("image/")) {
            // The rest of the details do not depend on it.
            runCatching { histogram(resolver.loadThumbnail(Uri.parse(item.uri), Size(256, 256), null)) }
                .getOrDefault(IntArray(256))
        } else {
            IntArray(256)
        }
        // The rest of the details do not depend on it either.
        val place = latitude?.let { north -> longitude?.let { east -> runCatching { PlaceNames.get(context).nearest(north, east) }.getOrNull() } }
        return MediaDetails(item, entries, histogram, latitude, longitude, camera, path(resolver, item), place?.name)
    }

    /** Most cameras already say their make in the model. */
    internal fun cameraName(make: String?, model: String?): String? {
        val parts = listOfNotNull(make?.trim(), model?.trim()).filter { it.isNotEmpty() }
        return if (parts.size == 2 && parts[1].startsWith(parts[0], ignoreCase = true)) parts[1]
        else parts.joinToString(" ").ifEmpty { null }
    }

    private fun path(resolver: ContentResolver, item: MediaItem): String? {
        if (!item.isInMediaStore) return null
        return runCatching {
            resolver.query(Uri.parse(item.uri), arrayOf(MediaStore.MediaColumns.RELATIVE_PATH), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()?.let { it + item.displayName }
    }

    private fun histogram(bitmap: Bitmap): IntArray {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return HistogramCalculator.luminance(pixels)
    }
}
