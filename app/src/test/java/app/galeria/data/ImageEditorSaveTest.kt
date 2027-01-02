package app.galeria.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageEditorSaveTest {
    private val resolver = RuntimeEnvironment.getApplication().contentResolver
    private val item = MediaItem(1, SOURCE, "photo.jpg", "image/jpeg", 1)
    private lateinit var provider: PhotoProvider
    private var documents: PhotoProvider? = null

    @Before
    fun registerProvider() {
        // The source is a MediaStore row, and Robolectric's MediaStore keeps receiving the saved copies.
        val saved = Robolectric.buildContentProvider(org.robolectric.fakes.FakeMediaProvider::class.java)
            .create(MediaStore.AUTHORITY).get()
        provider = Robolectric.buildContentProvider(PhotoProvider::class.java).create(MediaStore.AUTHORITY).get()
        provider.mediaStore = saved
    }

    @After
    fun deleteFiles() {
        documents?.let {
            it.original.delete()
            it.redacted.delete()
        }
        provider.original.delete()
        provider.redacted.delete()
    }

    @Test
    fun exportsAtTheOriginalPixelSize() {
        servePhoto(3000, 200)

        val saved = decode(save(ImageEditState()))

        assertEquals(3000, saved.width)
        assertEquals(200, saved.height)
    }

    @Test
    fun cropAndRotationApplyToTheOriginalPixels() {
        servePhoto(3000, 200)
        val state = ImageEditState(rotationDegrees = 90, crop = CropSpec(0f, 0f, 0.5f, 1f))

        val saved = decode(save(state))

        assertEquals(100, saved.width)
        assertEquals(3000, saved.height)
    }

    @Test
    fun keepsTwelveMegapixelsAndBoundsHugeImages() {
        assertEquals(1, ImageEditorRenderer.sampleSizeFor(4000, 3000))
        assertEquals(1, ImageEditorRenderer.sampleSizeFor(8000, 4000))
        assertEquals(2, ImageEditorRenderer.sampleSizeFor(8160, 6120))
        assertEquals(3, ImageEditorRenderer.sampleSizeFor(16320, 12240))
        // The pixel count of this one overflows an Int.
        assertEquals(12, ImageEditorRenderer.sampleSizeFor(65_535, 65_535))
    }

    @Test
    fun copiesDateCameraExposureAndGps() {
        servePhoto(64, 48)

        val exif = exif(save(ImageEditState(), withLocation = true))

        TEXT_TAGS.forEach { (tag, value) -> assertEquals(tag, value, exif.getAttribute(tag)) }
        assertEquals(1.0 / 8000, exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0), 1e-7)
        assertEquals(1.8, exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0), 1e-6)
        assertEquals(6.81, exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, 0.0), 1e-6)
        assertEquals(125, exif.getAttributeInt(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0))
        val position = requireNotNull(exif.latLong)
        assertEquals(40.4168, position[0], 0.00001)
        assertEquals(-3.7038, position[1], 0.00001)
        assertEquals(650.0, exif.getAltitude(0.0), 0.01)
        assertEquals("08:09:10", exif.getAttribute(ExifInterface.TAG_GPS_TIMESTAMP))
    }

    // As with a document of the Files app: its bytes carry the position, and asking for the original is refused.
    @Test
    fun keepsGpsOfASourceOutsideMediaStore() {
        val documents = Robolectric.buildContentProvider(PhotoProvider::class.java).create(DOCUMENTS).get()
        this.documents = documents
        documents.rejectOriginal = true
        servePhoto(64, 48)
        provider.original.copyTo(documents.redacted, overwrite = true)

        val exif = exif(save(ImageEditState(), withLocation = true, edited = item.copy(uri = "content://$DOCUMENTS/document/1")))

        val position = requireNotNull(exif.latLong)
        assertEquals(40.4168, position[0], 0.00001)
        assertEquals(-3.7038, position[1], 0.00001)
        assertFalse("The original must not be requested", documents.originalRequested)
    }

    // The permission decides, although these bytes carry the position without asking for anything.
    @Test
    fun skipsGpsOfASourceOutsideMediaStoreWithoutLocationAccess() {
        val documents = Robolectric.buildContentProvider(PhotoProvider::class.java).create(DOCUMENTS).get()
        this.documents = documents
        servePhoto(64, 48)
        provider.original.copyTo(documents.redacted, overwrite = true)

        val exif = exif(save(ImageEditState(), edited = item.copy(uri = "content://$DOCUMENTS/document/1")))

        assertNull(exif.latLong)
    }

    // As some providers hand over a photo whose position they removed: the tags stay, with nothing in them.
    @Test
    fun doesNotCopyBlankedGpsTags() {
        servePhoto(64, 48)
        ExifInterface(provider.original).apply {
            setAttribute(ExifInterface.TAG_GPS_LATITUDE, "0/1,0/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LATITUDE_REF, "")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE, "0/1,0/1,0/1")
            setAttribute(ExifInterface.TAG_GPS_LONGITUDE_REF, "")
            setAttribute(ExifInterface.TAG_GPS_ALTITUDE, "0/1")
            saveAttributes()
        }

        val exif = exif(save(ImageEditState(), withLocation = true))

        listOf(
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
        ).forEach { assertNull(it, exif.getAttribute(it)) }
    }

    @Test
    fun skipsGpsWithoutLocationAccess() {
        servePhoto(64, 48)

        val exif = exif(save(ImageEditState(), withLocation = false))

        TEXT_TAGS.forEach { (tag, value) -> assertEquals(tag, value, exif.getAttribute(tag)) }
        assertNull(exif.latLong)
        assertFalse("The original must not be requested", provider.originalRequested)
    }

    @Test
    fun keepsDateAndCameraWhenTheOriginalCannotBeRequested() {
        servePhoto(64, 48)
        provider.rejectOriginal = true

        val exif = exif(save(ImageEditState(), withLocation = true))

        assertTrue(provider.originalRequested)
        TEXT_TAGS.forEach { (tag, value) -> assertEquals(tag, value, exif.getAttribute(tag)) }
        assertNull(exif.latLong)
    }

    @Test
    fun completesOnlyTheCaptureOffsetFromTheDateInMediaStore() {
        servePhoto(64, 48, offset = null)
        provider.dateTaken = CAPTURED_AT_PLUS_TWO

        val exif = exif(save(ImageEditState()))

        assertEquals("+02:00", exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL))
        // These dates may belong to a later edit or scan, in another zone.
        assertNull(exif.getAttribute(ExifInterface.TAG_OFFSET_TIME))
        assertNull(exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_DIGITIZED))
    }

    // MediaItem.dateTakenMillis may be the date the file was added, which says nothing about the time zone.
    @Test
    fun ignoresTheItemDateWhenMediaStoreHasNoCaptureDate() {
        servePhoto(64, 48, offset = null)

        val exif = exif(save(ImageEditState(), edited = item.copy(dateTakenMillis = CAPTURED_AT_PLUS_TWO)))

        assertEquals("2019:05:06 07:08:09", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertNull(exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL))
    }

    @Test
    fun decodesAnImageAboveTheBoundAtAReducedSize() {
        servePhoto(400, 200)

        val saved = decode(save(ImageEditState(), maxDecodedPixels = 40_000))

        assertEquals(200, saved.width)
        assertEquals(100, saved.height)
    }

    @Test
    fun writesNormalOrientationForARotatedOriginal() {
        servePhoto(64, 48, ExifInterface.ORIENTATION_ROTATE_90)

        val uri = save(ImageEditState())

        val saved = decode(uri)
        assertEquals(48, saved.width)
        assertEquals(64, saved.height)
        assertEquals(
            ExifInterface.ORIENTATION_NORMAL,
            exif(uri).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED),
        )
    }

    @Test
    fun theLimitFollowsTheFreeMemory() {
        assertEquals(ImageEditorRenderer.MAX_DECODED_PIXELS, ImageEditorRenderer.maxPixelsFor(-1))
        assertEquals(ImageEditorRenderer.MAX_DECODED_PIXELS, ImageEditorRenderer.maxPixelsFor(300_000_000))
        // A photo of 50 MP is not reduced with 1 GB to spare.
        assertEquals(1, ImageEditorRenderer.sampleSizeFor(8160, 6120, ImageEditorRenderer.maxPixelsFor(1_000_000_000)))
        assertEquals(1, ImageEditorRenderer.sampleSizeFor(16320, 12240, ImageEditorRenderer.maxPixelsFor(8_000_000_000)))
    }

    /** The order of Android, whose XMP is moved to the front when the metadata is written. */
    private fun withXmpAfterTheIndex(photo: ByteArray): ByteArray {
        val xmpEnd = 4 + (ByteBuffer.wrap(photo).getShort(4).toInt() and 0xFFFF)
        val indexEnd = xmpEnd + 90
        val moved = photo.copyOfRange(0, 2) + photo.copyOfRange(xmpEnd, indexEnd) +
            photo.copyOfRange(2, xmpEnd) + photo.copyOfRange(indexEnd, photo.size)
        val gainMapOffset = 2 + 8 + 50 + 16 + 8
        return moved.also { ByteBuffer.wrap(it).run { putInt(gainMapOffset, getInt(gainMapOffset) + xmpEnd - 2) } }
    }

    @Test
    fun theIndexOfAnUltraHdrPhotoKnowsItsMetadata() {
        val photo = withXmpAfterTheIndex(UltraHdrExport.encode(photo(64, 48)))
        val file = File.createTempFile("index", ".jpg")
        try {
            file.writeBytes(photo)
            MultiPictureFormat.keepingIndex(file) {
                ExifInterface(file).apply { setAttribute(ExifInterface.TAG_MODEL, "Pixel 8") }.saveAttributes()
            }

            val bytes = file.readBytes()
            val start = String(bytes, Charsets.ISO_8859_1).indexOf("MPF\u0000") + 4
            val index = ByteBuffer.wrap(bytes, start, 82).slice()
            val gainMap = start + index.getInt(50 + 16 + 8)
            assertEquals("The first picture ends where the gain map starts", gainMap, index.getInt(50 + 4))
            assertEquals(0xFFD8.toShort(), ByteBuffer.wrap(bytes).getShort(gainMap))
            assertEquals(bytes.size, gainMap + index.getInt(50 + 16 + 4))
        } finally {
            file.delete()
        }
    }

    @Test
    fun savesTheImageWhenWritingExifFails() {
        var temporary: File? = null

        val uri = MediaStoreSaver.saveBitmap(resolver, photo(64, 48), "edit.jpg") { file ->
            temporary = file
            file.writeBytes(byteArrayOf(1, 2, 3))
            throw IOException("broken metadata")
        }

        assertEquals(64, decode(uri).width)
        resolver.query(uri, arrayOf(MediaStore.Images.Media.IS_PENDING), null, null, null).use {
            assertTrue(requireNotNull(it).moveToFirst())
            assertEquals(0, it.getInt(0))
        }
        assertFalse("The temporary file must be deleted", requireNotNull(temporary).exists())
    }

    // Regression guard: the row was already deleted before the EXIF step existed.
    @Test
    fun deletesThePendingRowWhenTheSaveFails() {
        var temporary: File? = null
        val bitmap = photo(64, 48)

        assertThrows(IllegalStateException::class.java) {
            MediaStoreSaver.saveBitmap(resolver, bitmap, "edit.jpg") { file ->
                temporary = file
                // Makes the retry without EXIF fail too.
                bitmap.recycle()
                throw IOException("broken metadata")
            }
        }

        assertFalse("The temporary file must be deleted", requireNotNull(temporary).exists())
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        resolver.query(collection, arrayOf(MediaStore.Images.Media._ID), null, null, null).use {
            assertEquals(0, requireNotNull(it).count)
        }
    }

    /** Robolectric cannot decode a file descriptor, so the pixels come from memory and the EXIF from the provider. */
    private fun save(
        state: ImageEditState,
        withLocation: Boolean = false,
        edited: MediaItem = item,
        maxDecodedPixels: Long = ImageEditorRenderer.MAX_DECODED_PIXELS,
    ): Uri = ImageEditorRenderer.save(
        resolver,
        edited,
        state,
        withLocation,
        ImageDecoder.createSource(ByteBuffer.wrap(provider.redacted.readBytes())),
        maxDecodedPixels,
    )

    private fun servePhoto(
        width: Int,
        height: Int,
        orientation: Int = ExifInterface.ORIENTATION_NORMAL,
        offset: String? = "+02:00",
    ) {
        listOf(provider.original, provider.redacted).forEach { file ->
            file.outputStream().use { photo(width, height).compress(Bitmap.CompressFormat.JPEG, 95, it) }
            ExifInterface(file).apply {
                TEXT_TAGS.forEach { (tag, value) -> setAttribute(tag, value) }
                setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, offset)
                setAttribute(ExifInterface.TAG_EXPOSURE_TIME, "0.000125")
                setAttribute(ExifInterface.TAG_F_NUMBER, "1.8")
                setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "681/100")
                setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, "125")
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                if (file == provider.original) {
                    setLatLong(40.4168, -3.7038)
                    setAltitude(650.0)
                    setAttribute(ExifInterface.TAG_GPS_TIMESTAMP, "08:09:10")
                }
                saveAttributes()
            }
        }
    }

    private fun photo(width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }

    private fun decode(uri: Uri): Bitmap {
        val bitmap = resolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
        assertNotNull("The saved file must be a readable image", bitmap)
        return bitmap
    }

    private fun exif(uri: Uri): ExifInterface = requireNotNull(resolver.openInputStream(uri)).use { ExifInterface(it) }

    /** Behaves like MediaStore: GPS is only present when the original file is requested. */
    class PhotoProvider : ContentProvider() {
        val original: File = File.createTempFile("original", ".jpg")
        val redacted: File = File.createTempFile("redacted", ".jpg")
        var originalRequested = false
        var rejectOriginal = false
        var dateTaken: Long? = null
        /** Takes everything that is not the source photo, when this provider stands in for MediaStore. */
        var mediaStore: ContentProvider? = null

        private fun other(uri: Uri): ContentProvider? = mediaStore?.takeUnless { uri.path == SOURCE_PATH }

        override fun onCreate() = true

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            other(uri)?.let { return requireNotNull(it.openFile(uri, mode)) }
            val wantsOriginal = MediaStore.getRequireOriginal(uri)
            if (wantsOriginal) originalRequested = true
            if (wantsOriginal && rejectOriginal) throw SecurityException("No original for this URI")
            return ParcelFileDescriptor.open(if (wantsOriginal) original else redacted, ParcelFileDescriptor.MODE_READ_ONLY)
        }

        override fun getType(uri: Uri) = "image/jpeg"
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? {
            other(uri)?.let { return it.query(uri, p, s, a, o) }
            return MatrixCursor(arrayOf("datetaken")).apply { addRow(arrayOf(dateTaken)) }
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri? = mediaStore?.insert(uri, values)
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = other(uri)?.delete(uri, s, a) ?: 0
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) =
            other(uri)?.update(uri, values, s, a) ?: 0
    }

    private companion object {
        const val SOURCE_PATH = "/test/source/1"
        const val SOURCE = "content://${MediaStore.AUTHORITY}$SOURCE_PATH"
        const val DOCUMENTS = "app.galeria.test.documents"

        /** 2019-05-06T05:08:09Z */
        const val CAPTURED_AT_PLUS_TWO = 1_557_119_289_000L

        val TEXT_TAGS = mapOf(
            ExifInterface.TAG_DATETIME_ORIGINAL to "2019:05:06 07:08:09",
            ExifInterface.TAG_OFFSET_TIME_ORIGINAL to "+02:00",
            ExifInterface.TAG_SUBSEC_TIME_ORIGINAL to "123",
            ExifInterface.TAG_DATETIME to "2019:07:08 09:10:11",
            ExifInterface.TAG_DATETIME_DIGITIZED to "2019:05:06 07:08:09",
            ExifInterface.TAG_MAKE to "Google",
            ExifInterface.TAG_MODEL to "Pixel 8",
        )
    }
}
