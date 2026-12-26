package app.galeria.data

import android.content.Context
import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultIndexStoreTest {
    @Test
    fun restoresEncryptedEntriesAndTheirMediaMetadata() {
        val store = VaultIndexStore(RuntimeEnvironment.getApplication())
        val item = MediaItem(
            id = 4,
            uri = "content://media/4",
            displayName = "secreto.mp4",
            mimeType = "video/mp4",
            dateTakenMillis = 1234L,
            width = 1920,
            height = 1080,
            sizeBytes = 9000L,
            bucketId = 7L,
            bucketName = "Camera",
            durationMillis = 5000L,
        )
        assertTrue(store.replace(listOf(VaultEntry(item, "cifrado.bin", 777L, VaultFormat.Chunked))))

        val restored = store.load().single()
        assertEquals("cifrado.bin", restored.fileName)
        assertEquals(777L, restored.importedAt)
        assertEquals(item, restored.item)
        assertEquals(VaultFormat.Chunked, restored.format)
    }

    @Test
    fun entryWithoutFormatIsLegacy() {
        saveRaw("[${entryJson("old")}]")

        assertEquals(VaultFormat.Legacy, VaultIndexStore(context).load().single().format)
    }

    @Test
    fun skipsADamagedEntryAndKeepsTheOthers() {
        val noFile = """{"id":2,"uri":"u","name":"n","mime":"image/jpeg","imported":5}"""
        val unknownFormat = entryJson("future").dropLast(1) + ""","format":99}"""
        saveRaw("""[${entryJson("a")},$noFile,"text",null,$unknownFormat,${entryJson("b")}]""")

        assertEquals(listOf("a", "b"), VaultIndexStore(context).load().map { it.fileName })
    }

    @Test
    fun preservesAnUnreadableDocumentBeforeOverwriting() {
        val broken = "[${entryJson("a")},{\"id\":"
        saveRaw(broken)
        val store = VaultIndexStore(context)

        assertTrue(store.load().isEmpty())
        assertTrue(store.replace(listOf(entry("new"))))

        assertEquals(listOf("new"), store.load().map { it.fileName })
        assertEquals(setOf(broken), preservedDocuments())
    }

    @Test
    fun preservesTheDocumentWhenOnlyOneEntryIsDamaged() {
        val damaged = """[${entryJson("a")},{"file":"lost"}]"""
        saveRaw(damaged)
        val store = VaultIndexStore(context)

        assertTrue(store.replace(store.load()))
        assertTrue(store.replace(store.load() + entry("b")))

        assertEquals(listOf("a", "b"), store.load().map { it.fileName })
        assertEquals(setOf(damaged), preservedDocuments())
    }

    @Test
    fun failedCommitKeepsThePreviousEntries() {
        val failing = FailingCommitContext(context).apply { this.failing = false }
        val store = VaultIndexStore(failing)
        assertTrue(store.replace(listOf(entry("a"))))
        val before = preferences.getString("entries", null)
        failing.failing = true

        assertFalse(store.replace(listOf(entry("a"), entry("b"))))

        assertEquals(listOf("a"), store.load().map { it.fileName })
        assertEquals(JSONArray(before).toString(), preferences.getString("entries", null))
    }

    @Test
    fun entriesNamingAFileOutsideTheVaultAreDamaged() {
        val names = listOf("../x", "a/b", "a/", "/x", "..", ".", "")
        val document = (names.map(::entryJson) + entryJson("good")).joinToString(",", "[", "]")
        saveRaw(document)
        val store = VaultIndexStore(context)

        assertEquals(listOf("good"), store.load().map { it.fileName })
        assertTrue(store.replace(store.load()))
        assertEquals(setOf(document), preservedDocuments())
    }

    private val context = RuntimeEnvironment.getApplication()
    private val preferences = context.getSharedPreferences("private_vault", Context.MODE_PRIVATE)

    private fun saveRaw(text: String) = assertTrue(preferences.edit().putString("entries", text).commit())

    private fun preservedDocuments() = preferences.getStringSet("entries_damaged", null)

    private fun entry(file: String) =
        VaultEntry(MediaItem(1, "content://media/1", "a.jpg", "image/jpeg", 1L), file, 5L, VaultFormat.Chunked)

    private fun entryJson(file: String) =
        """{"id":1,"uri":"content://media/1","name":"a.jpg","mime":"image/jpeg","file":"$file","imported":5}"""
}
