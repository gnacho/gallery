package app.galeria.ui

import android.app.Application
import android.graphics.Bitmap
import android.util.LruCache
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.galeria.R
import app.galeria.data.MediaItem
import app.galeria.data.PrivateVault
import app.galeria.data.VaultDamagedException
import app.galeria.data.VaultEntry
import app.galeria.data.VaultFormat
import app.galeria.data.VaultReader
import java.io.Closeable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal sealed interface VaultContent {
    data object Loading : VaultContent
    data object Failed : VaultContent
    class Loaded(val entries: List<VaultEntry>) : VaultContent
}

internal sealed interface VaultOperation {
    data class Importing(val number: Int, val total: Int) : VaultOperation
    data object Restoring : VaultOperation
    data object Deleting : VaultOperation
}

internal class VaultPreview(val entry: VaultEntry) {
    /** What a video was doing when its player was last released. */
    var positionMillis = 0L
    var playWhenReady = true
}

internal class VaultImport(val items: List<MediaItem>, val entries: List<VaultEntry>)

internal class VaultEvent(@param:StringRes val message: Int, val reload: Boolean = false)

/**
 * The private vault as the UI sees it. It outlives the Activity, so that a rotation neither locks the vault
 * nor interrupts an operation, and saves nothing: a new process always starts locked.
 *
 * All the disk and Keystore work runs on [io]. One operation runs at a time.
 */
internal class VaultViewModel(
    application: Application,
    private val io: CoroutineDispatcher,
    openVault: () -> PrivateVault,
) : AndroidViewModel(application) {
    @Suppress("unused") // Called by the default ViewModel factory.
    constructor(application: Application) : this(application, Dispatchers.IO, { PrivateVault(application) })

    // Reads the index and the Keystore, so only touched from io. A failure is not kept: the next use tries again.
    private val vault by lazy(openVault)
    private val thumbnailIo = io.limitedParallelism(2)
    private val thumbnails = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    var unlocked by mutableStateOf(false)
        private set
    var content by mutableStateOf<VaultContent>(VaultContent.Loading)
        private set
    var preview by mutableStateOf<VaultPreview?>(null)
        private set
    var operation by mutableStateOf<VaultOperation?>(null)
        private set

    /** A finished import whose originals still have to be deleted. */
    var pendingImport by mutableStateOf<VaultImport?>(null)
        private set

    /** A one-off result for the user. */
    var event by mutableStateOf<VaultEvent?>(null)
        private set

    /**
     * The import whose delete request is with the user. Set only by [takePendingImport], just before the
     * launch. Cleared only by the result of the vault's own launcher ([deleteRequestFinished]), or by
     * [deleteRequestFailed] if that launch threw and no result will come. No other request may clear it, as
     * a rollback after the originals are deleted would lose the items.
     */
    private var requestedImport: VaultImport? = null

    init {
        deleteStalePreviews()
    }

    fun unlock() {
        unlocked = true
        deleteStalePreviews()
        refresh()
    }

    fun lock() {
        unlocked = false
        preview = null
        content = VaultContent.Loading
        thumbnails.evictAll()
    }

    fun refresh() {
        viewModelScope.launch {
            val loaded = try {
                VaultContent.Loaded(withContext(io) { vault.entries() })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                VaultContent.Failed
            }
            if (unlocked) content = loaded
        }
    }

    fun openPreview(entry: VaultEntry) {
        preview = VaultPreview(entry)
    }

    fun closePreview() {
        preview = null
    }

    fun eventShown() {
        event = null
    }

    /** Null if the vault is locked, or if the entry has none: a frame of a legacy video would decrypt the whole video into memory. */
    suspend fun thumbnail(entry: VaultEntry): VaultPicture? {
        val isVideo = entry.item.mimeType.startsWith("video/")
        if (isVideo && entry.format == VaultFormat.Legacy) return null
        thumbnails.get(entry.fileName)?.let { return VaultPicture.Ready(it) }
        val picture = withContext(thumbnailIo) {
            // It may have waited for its turn, and nothing is decrypted after a lock.
            if (unlocked) vaultThumbnail(isVideo) { vault.openReader(entry) } else null
        }?.releasedIfLocked()
        (picture as? VaultPicture.Ready)?.bitmap?.let { thumbnails.put(entry.fileName, it) }
        return picture
    }

    suspend fun image(entry: VaultEntry, screenSide: Int): VaultPicture =
        withContext(io) { vaultImage(screenSide) { vault.openReader(entry) } }.releasedIfLocked()

    /** The vault may have been locked during the work, and nothing decrypted stays behind then. */
    private fun VaultPicture.releasedIfLocked() = also { if (!unlocked && it is VaultPicture.Ready) it.release() }

    /** Blocking. The caller closes the reader. */
    fun openReader(entry: VaultEntry): VaultReader = vault.openReader(entry)

    /** Closes [resource] off the main thread, even if this ViewModel is already cleared. */
    fun closeInBackground(resource: Closeable) {
        CoroutineScope(io).launch { resource.close() }
    }

    fun restore(entry: VaultEntry) = start(VaultOperation.Restoring) {
        val message = try {
            val kept = withContext(io) {
                vault.restore(entry)
                vault.entries().any { it.fileName == entry.fileName }
            }
            if (preview?.entry?.fileName == entry.fileName) preview = null
            if (kept) R.string.vault_restored_kept else R.string.vault_item_restored
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: VaultDamagedException) {
            R.string.vault_item_damaged
        } catch (_: Throwable) {
            // Also OutOfMemoryError: the legacy format decrypts the whole file at once.
            R.string.vault_restore_failed
        }
        refresh()
        // A failed restore may have left a copy in the gallery too.
        VaultEvent(message, reload = true)
    }

    fun delete(entry: VaultEntry) = start(VaultOperation.Deleting) {
        val deleted = try {
            withContext(io) { vault.deletePermanent(entry) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        refresh()
        VaultEvent(if (deleted) R.string.vault_item_deleted else R.string.vault_delete_failed)
    }

    /*
     * Rollback rule: a vault copy is deleted only while its original is known to exist, that is, until the
     * request to delete the originals is confirmed. From then on nothing of that import is rolled back. If
     * the process dies before the answer, the items stay in both places.
     */

    /** Copies [items] into the vault, all or none, and leaves them in [pendingImport]. */
    fun import(items: List<MediaItem>) = start(VaultOperation.Importing(1, items.size)) {
        val imported = mutableListOf<VaultEntry>()
        try {
            items.forEachIndexed { index, item ->
                operation = VaultOperation.Importing(index + 1, items.size)
                // Added inside the block: a cancellation discards the result, but not the vault copy.
                withContext(io) { imported += vault.importItem(item) }
            }
            pendingImport = VaultImport(items, imported)
            null
        } catch (error: Throwable) {
            withContext(NonCancellable + io) { imported.forEach { vault.rollback(it) } }
            if (error is CancellationException) throw error
            VaultEvent(R.string.import_vault_failed)
        }
    }

    /** Hands over [pendingImport] to whoever launches the request to delete its originals. */
    fun takePendingImport(): VaultImport? {
        val taken = pendingImport ?: return null
        pendingImport = null
        requestedImport = taken
        return taken
    }

    fun deleteRequestFinished(confirmed: Boolean) {
        val finished = requestedImport ?: return
        requestedImport = null
        if (!confirmed) rollBack(finished, R.string.operation_cancelled_no_move)
    }

    /** The request never reached the user. */
    fun deleteRequestFailed() {
        val failed = requestedImport ?: return
        requestedImport = null
        rollBack(failed, R.string.delete_originals_failed)
    }

    private fun rollBack(import: VaultImport, @StringRes message: Int) {
        viewModelScope.launch {
            withContext(NonCancellable + io) { import.entries.forEach { vault.rollback(it) } }
            event = VaultEvent(message)
        }
    }

    private fun start(started: VaultOperation, block: suspend () -> VaultEvent?) {
        if (operation != null || pendingImport != null || requestedImport != null) {
            event = VaultEvent(R.string.vault_busy)
            return
        }
        operation = started
        viewModelScope.launch {
            try {
                block()?.let { event = it }
            } finally {
                operation = null
            }
        }
    }

    /** Versions up to 0.1.4 decrypted videos to the cache and could leave them there. */
    private fun deleteStalePreviews() {
        val cache = getApplication<Application>().cacheDir
        viewModelScope.launch(io) {
            cache.listFiles { file -> file.name.startsWith("vault-preview") }?.forEach { it.delete() }
        }
    }
}
