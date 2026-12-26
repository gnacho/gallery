package app.galeria

import android.net.Uri
import android.os.Looper
import app.galeria.data.FakeMediaProvider
import app.galeria.data.IncomingMedia
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "es")
class GalleryViewModelTest {
    @Test
    fun missingItemShowsTheNoticeAndNoViewer() {
        FakeMediaProvider.install(File("/nonexistent/99999.jpg"))
        val model = GalleryViewModel(RuntimeEnvironment.getApplication())
        val uri = Uri.parse("content://media/external/images/media/99999")

        model.receive(IncomingMedia(IncomingMedia.Kind.View, listOf(uri), "image/jpeg")) {}
        val deadline = System.nanoTime() + 10_000_000_000
        while (model.notice == null && model.state.viewerItem == null && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }

        assertNull(model.state.viewerItem)
        assertEquals("El elemento ya no está disponible o no se puede abrir", model.notice)
    }
}
