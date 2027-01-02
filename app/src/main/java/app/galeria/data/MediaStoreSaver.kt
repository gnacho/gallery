package app.galeria.data

import android.content.ContentResolver
import android.content.ContentValues
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.io.OutputStream

object MediaStoreSaver {
    /**
     * [writeExif] receives the finished JPEG. If it fails, the image is saved without metadata.
     * The file gets the date of [datedAs], the photo it was made from.
     */
    fun saveBitmap(
        resolver: ContentResolver,
        bitmap: Bitmap,
        displayName: String,
        datedAs: MediaItem? = null,
        writeExif: ((File) -> Unit)? = null,
    ): Uri {
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Galeria/")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(collection, values)) { "MediaStore refused the new image" }
        try {
            requireNotNull(resolver.openOutputStream(uri, "w")).use { output ->
                if (writeExif == null) compress(bitmap, output) else writeWithExif(bitmap, output, writeExif)
            }
            datedAs?.let { MediaStoreOperations.keepDate(resolver, uri, it) }
            val published = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, published, null, null)
            return uri
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    }

    private fun writeWithExif(bitmap: Bitmap, output: OutputStream, writeExif: (File) -> Unit) {
        // Android points java.io.tmpdir, the default directory here, at the app's cache directory.
        val file = File.createTempFile("edit", ".jpg")
        try {
            file.outputStream().use { compress(bitmap, it) }
            try {
                MultiPictureFormat.keepingIndex(file) { writeExif(file) }
            } catch (error: Exception) {
                Log.w("MediaStoreSaver", "Saving the image without its EXIF", error)
                // The failed write may have left a damaged file.
                file.outputStream().use { compress(bitmap, it) }
            }
            file.inputStream().use { it.copyTo(output) }
        } finally {
            file.delete()
        }
    }

    private fun compress(bitmap: Bitmap, output: OutputStream) {
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)) { "JPEG compression failed" }
    }
}
