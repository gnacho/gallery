package app.galeria.ui

import android.graphics.Bitmap
import android.os.Looper
import androidx.lifecycle.ViewModelStore
import app.galeria.R
import app.galeria.data.VaultEntry
import app.galeria.data.VaultIndexStore
import app.galeria.ui.VaultTestSupport.application
import app.galeria.ui.VaultTestSupport.fileOf
import app.galeria.ui.VaultTestSupport.files
import app.galeria.ui.VaultTestSupport.item
import app.galeria.ui.VaultTestSupport.openVault
import app.galeria.ui.VaultTestSupport.stored
import app.galeria.ui.VaultTestSupport.storedInAnEarlierVault
import app.galeria.ui.VaultTestSupport.viewModel
import app.galeria.ui.VaultTestSupport.waitUntil
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.ProviderException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import kotlin.coroutines.CoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.async
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VaultViewModelTest {
    private val gate = CountDownLatch(1)

    @Test
    fun startsLockedAndHoldsOnlyTheApplication() {
        val model = viewModel()

        assertFalse(model.unlocked)
        assertSame(application, model.getApplication())
    }

    @Test
    fun opensListsAndDeletesOffTheMainThread() {
        val entry = stored("a.jpg")
        val threads = CopyOnWriteArrayList<Thread>()
        val context = object : android.content.ContextWrapper(application) {
            override fun getApplicationContext() = this
            override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences {
                val real = super.getSharedPreferences(name, mode)
                return object : android.content.SharedPreferences by real {
                    override fun getString(key: String, default: String?): String? {
                        threads += Thread.currentThread()
                        return real.getString(key, default)
                    }
                }
            }
        }
        val model = viewModel {
            threads += Thread.currentThread()
            openVault(VaultIndexStore(context))
        }

        model.unlock()
        waitUntil("the list") { names(model) == listOf("a.jpg") }
        model.delete(entry)
        waitUntil("the deletion") { names(model) == emptyList<String>() }

        assertTrue(threads.size >= 4)
        assertFalse(Looper.getMainLooper().thread in threads)
        assertEquals(R.string.vault_item_deleted, model.event?.message)
        assertTrue(files().isEmpty())
    }

    @Test
    fun openFailureCanBeRetriedAndDeletesNothing() {
        val entry = stored("a.jpg")
        var broken = true
        val model = viewModel { if (broken) throw ProviderException("Keystore busy") else openVault() }

        model.unlock()
        waitUntil("the failure") { model.content is VaultContent.Failed }
        assertEquals(setOf(entry.fileName), files())
        broken = false
        model.refresh()

        waitUntil("the list") { names(model) == listOf("a.jpg") }
    }

    @Test
    fun lockClearsPreviewListAndThumbnails() {
        val entry = stored("a.jpg", bytes = jpeg())
        val model = viewModel()
        model.unlock()
        waitUntil("the list") { names(model) != null }
        model.openPreview(entry)
        val first = thumbnail(model, entry)
        assertSame(first, thumbnail(model, entry))

        model.lock()

        assertFalse(model.unlocked)
        assertNull(model.preview)
        assertIs<VaultContent.Loading>(model.content)
        model.unlock()
        assertNotSame(first, thumbnail(model, entry))
    }

    @Test
    fun lateThumbnailIsNotCachedAfterLock() {
        val entry = stored("a.jpg", bytes = jpeg())
        val opening = CountDownLatch(1)
        var listed = false
        val model = viewModel {
            // The list fails first, so that only the thumbnail can be the one waiting here.
            if (!listed) throw ProviderException("Keystore busy")
            opening.countDown()
            gate.await()
            openVault()
        }
        model.unlock()
        waitUntil("the list") { model.content == VaultContent.Failed }
        listed = true
        val late = CoroutineScope(Dispatchers.Main.immediate).async { model.thumbnail(entry) }
        opening.await()

        model.lock()
        gate.countDown()
        waitUntil("the late thumbnail") { late.isCompleted }

        assertNull(assertIs<VaultPicture.Ready>(late.getCompleted()).bitmap)
        // With its file gone, only a cached thumbnail could still be shown.
        assertTrue(fileOf(entry).delete())
        model.unlock()
        val again = CoroutineScope(Dispatchers.Main.immediate).async { model.thumbnail(entry) }
        waitUntil("the second thumbnail") { again.isCompleted }
        assertIs<VaultPicture.Failed>(again.getCompleted())
    }

    @Test
    fun queuedThumbnailDoesNotOpenTheVaultAfterLock() {
        val entry = stored("a.jpg", bytes = jpeg())
        val queue = ConcurrentLinkedQueue<Runnable>()
        val held = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                queue += block
            }
        }
        val runQueue = { while (true) (queue.poll() ?: break).run() }
        var opened = 0
        // It never opens, so every reader has to try again.
        val model = VaultViewModel(application, held) {
            opened++
            throw ProviderException("Keystore busy")
        }
        model.unlock()
        runQueue()
        assertEquals(1, opened)
        val queued = CoroutineScope(Dispatchers.Main.immediate).async { model.thumbnail(entry) }
        assertFalse(queue.isEmpty())

        model.lock()
        runQueue()
        waitUntil("the queued thumbnail") { queued.isCompleted }

        assertEquals(1, opened)
        assertNull(queued.getCompleted())
    }

    @Test
    fun lockDoesNotStopAnImport() {
        val model = viewModel()
        model.unlock()
        model.import(listOf(blocked("a.mp4")))
        waitUntil("the import") { model.operation == VaultOperation.Importing(1, 1) }

        model.lock()
        gate.countDown()

        waitUntil("the import to finish") { model.pendingImport != null }
        assertNull(model.operation)
        assertEquals(1, files().size)
    }

    @Test
    fun secondOperationIsRefused() {
        val stored = stored("old.jpg")
        val model = viewModel()
        model.import(listOf(blocked("a.mp4")))

        model.import(listOf(item("b.jpg") { byteArrayOf(1).inputStream() }))
        assertEquals(R.string.vault_busy, model.event?.message)
        model.eventShown()
        model.delete(stored)
        assertEquals(R.string.vault_busy, model.event?.message)

        gate.countDown()
        waitUntil("the import") { model.pendingImport != null }
        assertEquals(listOf("a.mp4"), model.pendingImport?.items?.map { it.displayName })
        assertEquals(listOf("a.mp4", "old.jpg"), openVault().entries().map { it.item.displayName })
        // The originals are still waiting for their request.
        model.eventShown()
        model.delete(stored)
        assertEquals(R.string.vault_busy, model.event?.message)
    }

    @Test
    fun operationsAreRefusedWhileTheDeleteRequestIsOutstanding() {
        val stored = stored("old.jpg")
        val model = imported("a.jpg")
        model.takePendingImport()
        val before = files()

        for (attempt in listOf<() -> Unit>({ model.import(listOf(good("b.jpg"))) }, { model.delete(stored) }, { model.restore(stored) })) {
            attempt()
            assertNull(model.operation)
            assertEquals(R.string.vault_busy, model.event?.message)
            model.eventShown()
        }

        assertEquals(before, files())
        model.deleteRequestFinished(confirmed = true)
        model.import(listOf(good("b.jpg")))
        waitUntil("the import after the answer") { model.pendingImport != null }
    }

    @Test
    fun failedImportRollsBackEarlierItems() {
        val kept = stored("old.jpg")
        val model = viewModel()

        model.import(listOf(good("a.jpg"), item("b.jpg") { throw IOException("source lost") }))

        waitUntil("the failure") { model.event != null }
        assertEquals(R.string.import_vault_failed, model.event?.message)
        assertNull(model.pendingImport)
        assertEquals(setOf(kept.fileName), files())
    }

    @Test
    fun clearedImportRollsBack() {
        val model = viewModel()
        val store = ViewModelStore().apply { put("vault", model) }
        model.import(listOf(good("a.jpg"), blocked("b.mp4")))
        waitUntil("the second item") { model.operation == VaultOperation.Importing(2, 2) }

        store.clear()
        gate.countDown()

        waitUntil("the rollback") { model.operation == null }
        assertTrue(files().isEmpty())
        assertTrue(openVault().entries().isEmpty())
    }

    @Test
    fun unlaunchedBatchIsNotTaken() {
        val model = imported("a.jpg")

        // The answer to some other request.
        model.deleteRequestFinished(confirmed = false)

        assertNotNull(model.pendingImport)
        assertEquals(1, files().size)
    }

    @Test
    fun cancelledDeleteRequestRollsBack() {
        val model = imported("a.jpg", "b.jpg")
        model.takePendingImport()

        model.deleteRequestFinished(confirmed = false)

        waitUntil("the rollback") { model.event != null }
        assertEquals(R.string.operation_cancelled_no_move, model.event?.message)
        assertTrue(files().isEmpty())
    }

    @Test
    fun failedDeleteRequestRollsBack() {
        val model = imported("a.jpg")
        model.takePendingImport()

        model.deleteRequestFailed()

        waitUntil("the rollback") { model.event != null }
        assertEquals(R.string.delete_originals_failed, model.event?.message)
        assertTrue(files().isEmpty())
    }

    @Test
    fun confirmedImportIsKeptWhateverFailsNext() {
        val model = imported("a.jpg")
        val entry = requireNotNull(model.takePendingImport()).entries.single()
        model.deleteRequestFinished(confirmed = true)

        model.deleteRequestFailed()
        model.deleteRequestFinished(confirmed = false)
        model.import(listOf(good("b.jpg"), item("c.jpg") { throw IOException("source lost") }))
        waitUntil("the failed import") { model.event != null }
        // A rollback of the first import would have been queued before this one.
        assertEquals(R.string.import_vault_failed, model.event?.message)

        assertEquals(setOf(entry.fileName), files())
        assertEquals(listOf("a.jpg"), openVault().entries().map { it.item.displayName })
    }

    @Test
    fun failedRestoreKeepsTheEntryAndReloads() {
        val entry = stored("a.jpg", bytes = ByteArray(100))
        fileOf(entry).outputStream().use { it.write(ByteArray(160)) }
        val missing = stored("b.jpg")
        assertTrue(fileOf(missing).delete())
        val model = viewModel()
        model.unlock()

        for ((failing, message) in listOf(entry to R.string.vault_item_damaged, missing to R.string.vault_restore_failed)) {
            model.restore(failing)
            waitUntil("the failure") { model.event != null }
            assertEquals(message, model.event?.message)
            assertEquals(true, model.event?.reload)
            model.eventShown()
        }
        assertEquals(2, openVault().entries().size)
        assertEquals(setOf(entry.fileName), files())
    }

    @Test
    fun anItemOfAnEarlierVaultIsNotSaidToBeDamaged() {
        val entry = storedInAnEarlierVault("a.jpg")
        val model = viewModel()
        model.unlock()

        model.restore(entry)

        waitUntil("the failure") { model.event != null }
        assertEquals(R.string.vault_item_earlier_vault, model.event?.message)
        assertEquals(setOf(entry.fileName), files())
        assertEquals(1, openVault().entries().size)
    }

    @Test
    fun restoreClosesThePreviewOfTheItem() {
        val entry = stored("a.jpg")
        val model = viewModel()
        model.unlock()
        model.openPreview(entry)

        model.restore(entry)

        waitUntil("the restore") { model.event != null }
        assertEquals(R.string.vault_item_restored, model.event?.message)
        assertNull(model.preview)
        assertTrue(files().isEmpty())
    }

    @Test
    fun failuresToSaveTheIndexAreReported() {
        val entry = stored("a.jpg")
        val model = viewModel { openVault(VaultIndexStore(ReadOnlyPreferences(application))) }
        model.unlock()

        model.delete(entry)
        waitUntil("the failed deletion") { model.event != null }
        assertEquals(R.string.vault_delete_failed, model.event?.message)
        model.eventShown()
        model.restore(entry)
        waitUntil("the restore") { model.event != null }

        assertEquals(R.string.vault_restored_kept, model.event?.message)
        assertEquals(setOf(entry.fileName), files())
    }

    @Test
    fun stalePreviewsAreDeleted() {
        val stale = File(application.cacheDir, "vault-preview123.mp4").apply { writeText("clear") }
        val other = File(application.cacheDir, "slideshow.mp4").apply { writeText("other") }
        val model = viewModel()
        waitUntil("the first clean-up") { !stale.exists() }

        stale.writeText("clear")
        model.unlock()

        waitUntil("the second clean-up") { !stale.exists() }
        assertTrue(other.exists())
    }

    private fun imported(vararg names: String): VaultViewModel {
        val model = viewModel()
        model.import(names.map(::good))
        waitUntil("the import") { model.pendingImport != null }
        return model
    }

    private fun good(name: String) = item(name) { byteArrayOf(1, 2, 3).inputStream() }

    /** An item whose content does not arrive until [gate] opens. */
    private fun blocked(name: String) = item(name, "video/mp4") {
        object : InputStream() {
            private var left = 3

            override fun read(): Int {
                gate.await()
                return if (left-- > 0) 1 else -1
            }
        }
    }

    private fun names(model: VaultViewModel) =
        (model.content as? VaultContent.Loaded)?.entries?.map { it.item.displayName }

    private fun thumbnail(model: VaultViewModel, entry: VaultEntry): Bitmap {
        val result = CoroutineScope(Dispatchers.Main.immediate).async { model.thumbnail(entry) }
        waitUntil("the thumbnail") { result.isCompleted }
        return assertNotNull(assertIs<VaultPicture.Ready>(result.getCompleted()).bitmap)
    }

    private fun jpeg(): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(40, 30, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
    }.toByteArray()

    /** Preferences that cannot be saved. */
    private class ReadOnlyPreferences(base: android.content.Context) : android.content.ContextWrapper(base) {
        override fun getApplicationContext() = this
        override fun getSharedPreferences(name: String, mode: Int): android.content.SharedPreferences {
            val real = super.getSharedPreferences(name, mode)
            return object : android.content.SharedPreferences by real {
                override fun edit() = object : android.content.SharedPreferences.Editor by real.edit() {
                    override fun putString(key: String, value: String?) = this
                    override fun putStringSet(key: String, values: Set<String>?) = this
                    override fun commit() = false
                    override fun apply() = Unit
                }
            }
        }
    }
}
