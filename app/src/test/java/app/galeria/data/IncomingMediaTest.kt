package app.galeria.data

import android.content.Intent
import android.net.Uri
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class IncomingMediaTest {
    private val content = Uri.parse("content://media/external/images/media/7")

    @Test
    fun launcherIntentIsNotIncomingMedia() {
        assertNull(IncomingMedia.from(Intent(Intent.ACTION_MAIN)))
    }

    @Test
    fun viewAndEditCarryTheirDataUri() {
        val view = assertNotNull(IncomingMedia.from(Intent(Intent.ACTION_VIEW).setDataAndType(content, "image/jpeg")))
        val edit = assertNotNull(IncomingMedia.from(Intent(Intent.ACTION_EDIT).setDataAndType(content, "image/jpeg")))

        assertEquals(IncomingMedia.Kind.View, view.kind)
        assertEquals(listOf(content), view.uris)
        assertEquals("image/jpeg", view.mimeTypeHint)
        assertEquals(IncomingMedia.Kind.Edit, edit.kind)
    }

    @Test
    fun sendAndSendMultipleCarryTheirStreams() {
        val other = Uri.parse("content://com.example.files/doc/9")
        val single = assertNotNull(
            IncomingMedia.from(Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, content)),
        )
        val many = assertNotNull(
            IncomingMedia.from(
                Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(content, other)),
            ),
        )

        assertEquals(IncomingMedia.Kind.Import, single.kind)
        assertEquals(listOf(content), single.uris)
        assertEquals(listOf(content, other), many.uris)
    }

    // A file:// URI is resolved with this app's own file access, so a caller
    // could name a file inside the app's private directory and have it copied
    // into shared storage. Only content:// goes through the sender's provider.
    @Test
    fun onlyContentUrisAreAccepted() {
        val rejected = listOf(
            "file:///data/user/0/app.galeria/shared_prefs/private_vault.xml",
            "file:///sdcard/DCIM/a.jpg",
            "android.resource://app.galeria/drawable/ic_launcher",
            "http://example.com/a.jpg",
            "/data/user/0/app.galeria/files/vault/x",
        ).map(Uri::parse)

        rejected.forEach { uri ->
            val view = assertNotNull(IncomingMedia.from(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/jpeg")))
            val send = assertNotNull(
                IncomingMedia.from(Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)),
            )
            assertTrue(view.uris.isEmpty(), "VIEW accepted $uri")
            assertTrue(send.uris.isEmpty(), "SEND accepted $uri")
        }

        val mixed = assertNotNull(
            IncomingMedia.from(
                Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
                    .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(rejected + content)),
            ),
        )
        assertEquals(listOf(content), mixed.uris)
    }
}
