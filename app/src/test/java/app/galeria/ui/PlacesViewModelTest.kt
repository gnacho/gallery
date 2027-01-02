package app.galeria.ui

import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.exifinterface.media.ExifInterface
import app.galeria.data.MediaItem
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es")
class PlacesViewModelTest {
    private val application = RuntimeEnvironment.getApplication()
    private val opened = AtomicInteger()
    private val items = (1L..3L).map {
        MediaItem(it, "content://media/external/images/media/$it", "$it.jpg", "image/jpeg", it, sizeBytes = 10)
    }

    private fun serve(item: MediaItem, bytes: ByteArray) =
        shadowOf(application.contentResolver).registerInputStreamSupplier(Uri.parse(item.uri)) {
            opened.incrementAndGet()
            ByteArrayInputStream(bytes)
        }

    private fun PlacesViewModel.findAll(photos: List<MediaItem>) {
        find(photos)
        assertTrue(finding)
        val limit = System.nanoTime() + 20_000_000_000
        while (finding && System.nanoTime() < limit) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(5)
        }
        assertFalse(finding, "It never ends")
        assertNull(progress)
    }

    @Test
    fun eachPhotoIsOpenedOnceEvenAfterARestart() {
        serve(items[0], jpeg(withLocation = true))
        serve(items[1], jpeg(withLocation = false))
        val first = PlacesViewModel(application)
        first.findAll(items.take(2))
        assertEquals(listOf("Sevilla"), first.found.map { it.place?.name })
        assertEquals(2, opened.get())

        first.findAll(items.take(2))
        val restarted = PlacesViewModel(application)
        restarted.findAll(items.take(2))
        assertEquals(listOf(1L), restarted.found.map { it.item.id })
        assertEquals(2, opened.get())

        serve(items[2], jpeg(withLocation = true))
        restarted.findAll(items)
        assertEquals(listOf(3L, 1L), restarted.found.map { it.item.id })
        assertEquals(3, opened.get())
    }

    @Test
    fun askingAgainInTheMiddleStillEnds() {
        serve(items[0], jpeg(withLocation = true))
        val places = PlacesViewModel(application)
        places.find(items.take(1))
        places.findAll(items.take(1))
        assertEquals(1, places.found.size)
    }

    private fun jpeg(withLocation: Boolean): ByteArray {
        val file = File.createTempFile("place", ".jpg")
        return try {
            file.outputStream().use { Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it) }
            if (withLocation) ExifInterface(file).apply { setLatLong(37.3861, -5.9926) }.saveAttributes()
            file.readBytes()
        } finally {
            file.delete()
        }
    }
}
