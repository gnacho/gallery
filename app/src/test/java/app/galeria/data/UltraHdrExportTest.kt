package app.galeria.data

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.nio.ByteBuffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UltraHdrExportTest {
    private val resolver = RuntimeEnvironment.getApplication().contentResolver
    private val item = MediaItem(1, "content://${MediaStore.AUTHORITY}/test/source/1", "photo-hdr.jpg", "image/jpeg", 1)
    private lateinit var provider: ImageEditorSaveTest.PhotoProvider

    @Before
    fun servePhoto() {
        val saved = Robolectric.buildContentProvider(org.robolectric.fakes.FakeMediaProvider::class.java)
            .create(MediaStore.AUTHORITY).get()
        provider = Robolectric.buildContentProvider(ImageEditorSaveTest.PhotoProvider::class.java).create(MediaStore.AUTHORITY).get()
        provider.mediaStore = saved
        listOf(provider.original, provider.redacted).forEach { file ->
            val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
            ExifInterface(file).apply {
                setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2019:05:06 07:08:09")
                setAttribute(ExifInterface.TAG_MODEL, "Pixel 8")
                if (file == provider.original) setLatLong(40.4168, -3.7038)
                saveAttributes()
            }
        }
    }

    @After
    fun deleteFiles() {
        provider.original.delete()
        provider.redacted.delete()
    }

    @Test
    fun keepsDateCameraAndGps() {
        val exif = ExifInterface(export(withLocation = true).inputStream())

        assertEquals("2019:05:06 07:08:09", exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL))
        assertEquals("Pixel 8", exif.getAttribute(ExifInterface.TAG_MODEL))
        assertEquals(40.4168, requireNotNull(exif.latLong)[0], 0.00001)
    }

    @Test
    fun leavesGpsOutWithoutLocationAccess() {
        val exif = ExifInterface(export(withLocation = false).inputStream())

        assertEquals("Pixel 8", exif.getAttribute(ExifInterface.TAG_MODEL))
        assertNull(exif.latLong)
    }

    @Test
    fun pointsAtTheGainMap() {
        val file = export(withLocation = true)
        val start = String(file, Charsets.ISO_8859_1).indexOf("MPF\u0000") + 4
        val mpf = ByteBuffer.wrap(file, start, 82).slice()

        // Every offset counts from the byte order mark, "MM" for big-endian.
        assertEquals(0x4D4D002A, mpf.getInt(0))
        val size = mpf.getInt(50 + 16 + 4)
        val position = start + mpf.getInt(50 + 16 + 8)
        assertEquals(file.size, position + size)
        assertEquals(0xFFD8.toShort(), ByteBuffer.wrap(file).getShort(position))
    }

    @Test
    fun exportsWithoutMetadataWhenItCannotBeWritten() {
        val bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)

        assertNotNull(UltraHdrExport.encode(bitmap) { error("broken metadata") })
    }

    private fun export(withLocation: Boolean): ByteArray {
        val source = ImageDecoder.createSource(ByteBuffer.wrap(provider.redacted.readBytes()))
        val uri = UltraHdrExport.save(resolver, item, withLocation, source)
        return requireNotNull(resolver.openInputStream(uri)).use { it.readBytes() }
    }
}
