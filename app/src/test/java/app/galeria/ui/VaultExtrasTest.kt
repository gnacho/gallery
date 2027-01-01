package app.galeria.ui

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.provider.MediaStore
import app.galeria.data.LibraryOrganizer
import app.galeria.data.LibraryOrganizerStore
import app.galeria.data.MediaItem
import app.galeria.data.MediaNotesStore
import app.galeria.data.PeopleStore
import app.galeria.data.TestVault
import app.galeria.data.entries
import app.galeria.ui.VaultTestSupport.application
import app.galeria.ui.VaultTestSupport.item
import app.galeria.ui.VaultTestSupport.openVault
import app.galeria.ui.VaultTestSupport.viewModel
import app.galeria.ui.VaultTestSupport.waitUntil
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Notes, people and own albums are kept by URI outside the vault, and must not stay there for a private item. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultExtrasTest {
    private val notes = MediaNotesStore(application)
    private val people = PeopleStore(application)
    private val albums = LibraryOrganizerStore(application)

    private fun tag(item: MediaItem) {
        notes.set(item.uri, "secret note")
        people.assign("Alex", listOf(item))
        albums.save(LibraryOrganizer(customAlbums = mapOf(item.uri to "Trip")))
    }

    private fun assertNothingLeft() {
        assertTrue(notes.all().isEmpty())
        assertTrue(people.assignments().isEmpty())
        assertTrue(albums.load().customAlbums.isEmpty())
    }

    /** Answers that the item at content://originals/here exists, and that any other is gone. */
    class Originals : ContentProvider() {
        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, order: String?) =
            MatrixCursor(arrayOf("_id")).apply { if (uri.lastPathSegment == "here") addRow(arrayOf<Any>(1)) }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
    }

    private fun movedByAnEarlierVersion(name: String): MediaItem {
        Robolectric.setupContentProvider(Originals::class.java, "originals")
        val uri = Uri.parse("content://originals/$name")
        for (source in listOf(uri, MediaStore.setRequireOriginal(uri))) {
            shadowOf(application.contentResolver).registerInputStreamSupplier(source) { byteArrayOf(1).inputStream() }
        }
        val item = MediaItem(7, uri.toString(), "$name.jpg", "image/jpeg", 1L)
        openVault().importItem(item)
        tag(item) // After the import, so the record has none of it.
        return item
    }

    @Test
    fun unlockingAdoptsWhatAnEarlierMoveLeftBehind() {
        movedByAnEarlierVersion("gone")

        viewModel().unlock()
        waitUntil("the adoption") { notes.all().isEmpty() && albums.load().customAlbums.isEmpty() }

        assertNothingLeft()
        val extras = openVault().entries(TestVault.session).single().extras
        assertEquals("secret note", extras.note)
        assertEquals(setOf("Alex"), extras.people)
        assertEquals("Trip", extras.album)
    }

    @Test
    fun whatBelongsToAnItemStillInTheGalleryStays() {
        val item = movedByAnEarlierVersion("here")

        assertFalse(openVault().adoptExtras(TestVault.session))

        assertEquals(mapOf(item.uri to "secret note"), notes.all())
    }

    private fun moved(item: MediaItem, confirmed: Boolean): VaultViewModel {
        val model = viewModel()
        model.import(listOf(item))
        waitUntil("the import") { model.pendingImport != null }
        model.takePendingImport()
        model.deleteRequestFinished(confirmed)
        return model
    }

    @Test
    fun aConfirmedMoveLeavesNothingBehindAndTheRecordKeepsIt() {
        val item = item("a.jpg") { byteArrayOf(1, 2, 3).inputStream() }
        tag(item)

        moved(item, confirmed = true)
        waitUntil("the cleanup") { notes.all().isEmpty() && albums.load().customAlbums.isEmpty() }

        assertNothingLeft()
    }

    @Test
    fun aCancelledMoveKeepsEverything() {
        val item = item("a.jpg") { byteArrayOf(1, 2, 3).inputStream() }
        tag(item)

        val model = moved(item, confirmed = false)
        waitUntil("the rollback") { model.event != null }

        assertEquals(mapOf(item.uri to "secret note"), notes.all())
        assertEquals(mapOf("Alex" to setOf(item.uri)), people.assignments())
    }

    @Test
    fun restoringBringsThemBackForTheNewItem() {
        val item = item("a.jpg") { byteArrayOf(1, 2, 3).inputStream() }
        tag(item)
        val model = moved(item, confirmed = true)
        waitUntil("the cleanup") { notes.all().isEmpty() && albums.load().customAlbums.isEmpty() }
        model.unlock()
        waitUntil("the list") { model.content is VaultContent.Loaded }

        val entry = openVault().entries().single()
        val restored = openVault().restore(entry, TestVault.session).toString()

        assertEquals(mapOf(restored to "secret note"), notes.all())
        assertEquals(mapOf("Alex" to setOf(restored)), people.assignments())
        assertEquals(mapOf(restored to "Trip"), albums.load().customAlbums)
        assertNull(notes.all()[item.uri])
    }
}
