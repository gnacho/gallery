package app.galeria.data

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileNotFoundException
import org.robolectric.RuntimeEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExternalMediaReaderTest {
    @Test
    fun preservesTheExternalUriAndReadsItsMetadata() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val uri = Uri.parse("content://external.documents/document/photo")
        ShadowContentResolver.registerProviderInternal("external.documents", ExternalProvider())

        val item = ExternalMediaReader.read(resolver, uri, "image/png")

        assertEquals(uri.toString(), item?.uri)
        assertEquals("shared.png", item?.displayName)
        assertEquals("image/png", item?.mimeType)
        assertEquals(640, item?.width)
    }

    // The intent type is whatever the caller wrote. What the provider reports
    // for the content is the better witness, so a hint cannot turn a text
    // file into an image.
    @Test
    fun theProviderTypeWinsOverTheIntentHint() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        register("opaque.text", OpaqueProvider("text/plain"))
        register("opaque.video", OpaqueProvider("video/mp4"))
        register("opaque.unknown", OpaqueProvider(null))

        assertNull(ExternalMediaReader.read(resolver, Uri.parse("content://opaque.text/notes"), "image/jpeg"))
        assertEquals("video/mp4", ExternalMediaReader.read(resolver, Uri.parse("content://opaque.video/clip"), "image/jpeg")?.mimeType)
        assertEquals("image/jpeg", ExternalMediaReader.read(resolver, Uri.parse("content://opaque.unknown/x"), "image/jpeg")?.mimeType)
    }

    @Test
    fun noRowAndNotOpenableGivesNoItem() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val provider = register("opaque.missing", OpaqueProvider("image/jpeg") { throw FileNotFoundException("gone") })

        assertNull(ExternalMediaReader.read(resolver, Uri.parse("content://opaque.missing/99999"), "image/jpeg"))
        assertEquals(1, provider.opened)
    }

    @Test
    fun deniedAccessGivesNoItem() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val provider = register(
            "opaque.denied",
            OpaqueProvider("image/jpeg", onQuery = { throw SecurityException("denied") }) { throw SecurityException("denied") },
        )

        assertNull(ExternalMediaReader.read(resolver, Uri.parse("content://opaque.denied/1"), "image/jpeg"))
        assertEquals(1, provider.opened)
    }

    @Test
    fun noRowButOpenableGivesTheItemAndLeavesNothingOpen() {
        val resolver = RuntimeEnvironment.getApplication().contentResolver
        val file = File.createTempFile("openable", ".jpg")
        val provider = register(
            "opaque.openable",
            OpaqueProvider("image/jpeg") { ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY) },
        )

        val item = ExternalMediaReader.read(resolver, Uri.parse("content://opaque.openable/photo"))

        assertEquals("photo", item?.displayName)
        assertEquals("content://opaque.openable/photo", item?.uri)
        assertEquals(1, provider.opened)
        assertFalse("the descriptor is still open", isOpen(file))
        file.delete()
    }

    /** Attached as well as registered: the framework refuses to open through a provider without a context. */
    private fun register(authority: String, provider: OpaqueProvider): OpaqueProvider {
        provider.attachInfo(RuntimeEnvironment.getApplication(), ProviderInfo().also { it.authority = authority })
        ShadowContentResolver.registerProviderInternal(authority, provider)
        return provider
    }

    /** A provider with no queryable metadata, only a type and, unless told otherwise, some content. */
    private class OpaqueProvider(
        private val type: String?,
        private val onQuery: () -> Unit = {},
        private val onOpen: () -> ParcelFileDescriptor = {
            ParcelFileDescriptor.open(File("/dev/null"), ParcelFileDescriptor.MODE_READ_ONLY)
        },
    ) : ContentProvider() {
        var opened = 0
            private set

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
            opened++
            return onOpen()
        }

        override fun onCreate() = true
        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor? {
            onQuery()
            return null
        }
        override fun getType(uri: Uri) = type
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    private class ExternalProvider : ContentProvider() {
        override fun onCreate() = true
        override fun query(
            uri: Uri,
            projection: Array<out String>?,
            selection: String?,
            selectionArgs: Array<out String>?,
            sortOrder: String?,
        ): Cursor = MatrixCursor(MediaStoreQuery.projection).apply {
            addRow(
                MediaStoreQuery.projection.map<String, Any?> { column ->
                    when (column) {
                        "_id" -> 42L
                        "_display_name" -> "shared.png"
                        "mime_type" -> "image/png"
                        "datetaken" -> 123000L
                        "width" -> 640
                        "height" -> 480
                        else -> null
                    }
                }.toTypedArray(),
            )
        }
        override fun getType(uri: Uri) = "image/png"
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }
}
