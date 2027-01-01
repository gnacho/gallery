package app.galeria.data

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Exports an SDR bitmap as an UltraHDR JPEG: generates the gain map, compresses
 * the base and gain map images, and assembles the container via [UltraHdrEncoder].
 */
object UltraHdrExport {

    private const val JPEG_QUALITY = 90

    /** Saves a copy of [item] with its name and the metadata of the original. */
    fun save(resolver: ContentResolver, item: MediaItem, withLocation: Boolean): Uri =
        save(resolver, item, withLocation, ImageDecoder.createSource(resolver, Uri.parse(item.uri)))

    /** Takes the pixel source apart because JVM tests cannot decode through a content URI. */
    internal fun save(resolver: ContentResolver, item: MediaItem, withLocation: Boolean, source: ImageDecoder.Source): Uri {
        // The pixels are read one by one, which a hardware bitmap does not allow.
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, _, _ -> decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE }
        val bytes = encode(bitmap) { file -> OriginalExif.copy(resolver, Uri.parse(item.uri), file, withLocation) }
        return MediaStoreOperations.importBytes(resolver, item, bytes)
    }

    /** [writeExif] receives the base JPEG. If it fails, the image is exported without metadata. */
    fun encode(bitmap: Bitmap, maxBoost: Float = 3f, writeExif: ((File) -> Unit)? = null): ByteArray {
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val gainMap = GainMapGenerator.generate(pixels, width, height, maxBoost)

        // Before assembling, because the container records the size of the base image.
        val baseJpeg = compressToJpeg(bitmap).let { if (writeExif == null) it else withExif(it, writeExif) }

        val gainMapBitmap = toGrayBitmap(gainMap.encodeGainMap8Bit(), gainMap.width, gainMap.height)
        val gainMapJpeg = compressToJpeg(gainMapBitmap)

        return UltraHdrEncoder.encode(baseJpeg, gainMapJpeg, gainMap.metadata)
    }

    private fun withExif(jpeg: ByteArray, writeExif: (File) -> Unit): ByteArray {
        val file = File.createTempFile("hdr", ".jpg")
        return try {
            file.writeBytes(jpeg)
            writeExif(file)
            file.readBytes()
        } catch (error: Exception) {
            Log.w("UltraHdrExport", "Exporting the image without its EXIF", error)
            jpeg
        } finally {
            file.delete()
        }
    }

    private fun compressToJpeg(bitmap: Bitmap): ByteArray {
        val out = ByteArrayOutputStream()
        check(bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) { "JPEG compression failed" }
        return out.toByteArray()
    }

    private fun toGrayBitmap(gray: IntArray, width: Int, height: Int): Bitmap {
        val pixels = IntArray(width * height)
        for (i in gray.indices) {
            val v = gray[i].coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }
}
