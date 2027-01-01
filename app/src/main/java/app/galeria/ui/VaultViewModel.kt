package app.galeria.ui

import android.app.Application
import android.app.KeyguardManager
import android.graphics.Bitmap
import android.os.CancellationSignal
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
import app.galeria.data.VaultEarlierVaultException
import app.galeria.data.VaultEntry
import app.galeria.data.VaultFormat
import app.galeria.data.VaultKeyFile
import app.galeria.data.VaultKeyLostException
import app.galeria.data.VaultKeysChangedException
import app.galeria.data.VaultNewKeys
import app.galeria.data.VaultNotSetUpException
import app.galeria.data.VaultOrphan
import app.galeria.data.VaultPromptExpiredException
import app.galeria.data.VaultReader
import app.galeria.data.VaultRecoveryCode
import app.galeria.data.VaultSaveUnsureException
import app.galeria.data.VaultSession
import app.galeria.data.VaultStatus
import app.galeria.data.VaultWrongCodeException
import java.io.Closeable
import java.io.IOException
import javax.crypto.Cipher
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

/** What stands between the user and the vault. One at a time. */
internal sealed interface VaultGate {
    /** The vault has no keys, or those it has are being given up. Nothing is created until the user accepts. */
    data class SetUp(val kind: VaultSetUp) : VaultGate

    /**
     * A new recovery code to write down, for a new vault or [replacing] that of an open one. [error] is about the
     * last attempt to go on. Not a data class: the code must not reach any text.
     */
    class SaveCode(val code: String, val replacing: Boolean, @param:StringRes val error: Int? = null) : VaultGate

    /** The device can no longer open the vault. [error] is about the last attempt to recover it. */
    class Lost(val recoverable: Boolean, @param:StringRes val error: Int? = null) : VaultGate

    /** For the activity to show, once. Without a [cipher] it only guards files that the old key still opens. */
    class Prompt(val cipher: Cipher?, internal val survivesStop: Boolean, internal val release: () -> Unit) : VaultGate {
        /** For whoever shows it. */
        val cancellation = CancellationSignal()

        /** A stop has left it up, as [survivesStop] says. */
        internal var stopped = false
    }
}

internal enum class VaultSetUp {
    Empty,

    /** There are files in the old formats. */
    Upgrade,

    /** Leaves behind a vault that this device cannot open. */
    StartOver,

    /** The same, when there is no key file either, so its recovery code is of no use. */
    StartOverWithoutKeys,
}

internal class VaultProgress(val number: Int, val total: Int)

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
    var gate by mutableStateOf<VaultGate?>(null)
        private set

    /** The files being moved from an old format. */
    var migration by mutableStateOf<VaultProgress?>(null)
        private set
    var content by mutableStateOf<VaultContent>(VaultContent.Loading)
        private set

    /** Records of an earlier vault, or damaged ones, that can only be deleted. */
    var orphans by mutableStateOf<List<VaultOrphan>>(emptyList())
        private set

    var preview by mutableStateOf<VaultPreview?>(null)
        private set
    var operation by mutableStateOf<VaultOperation?>(null)
        private set

    /** Goes up when notes, people or own albums change here, so that whoever holds them reads them again. */
    var extrasVersion by mutableStateOf(0)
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

    /** Null while locked, and also when only the old key is left to open the vault. */
    @Volatile
    private var session: VaultSession? = null

    /** Keys that are not written yet: those of a setup or recovery, or a new recovery code for an open vault. */
    private var newKeys: VaultNewKeys? = null
    private var replacingCode = false

    /** The keys of a setup or recovery that has not ended. */
    private val unfinishedKeys: VaultNewKeys? get() = newKeys?.takeUnless { replacingCode }

    /** About the last attempt to go on from the recovery code that [newKeys] has. */
    private var codeError: Int? = null

    /** The prompt the user is looking at. */
    private var asked: VaultGate.Prompt? = null

    /** The unlock going on after its prompt, until it ends or something makes its result unwanted. */
    private var opening: Any? = null

    /** Whether Keystore work for a gate is going on. Creating a pair can take seconds. */
    var preparing by mutableStateOf(false)
        private set

    /** The recovery code as typed so far. Only here, as the saved state is written to disk. */
    var typedCode by mutableStateOf("")
        private set

    /** A stop took away the prompt, so it is due when the user returns. See [returned]. */
    var askOnReturn by mutableStateOf(false)
        private set

    /** A stop took away the last prompt. */
    private var promptWasStopped = false

    init {
        deleteStalePreviews()
    }

    /** Leads to a prompt, or to whatever has to come before it. */
    fun requestUnlock() {
        // Setup and recovery wait for the user, and a second request must not throw their keys away.
        if (gate != null || preparing) return
        val unanswered = asked
        if (unanswered != null && unfinishedKeys != null) {
            // Nor a second tap while their prompt is up. After a stop, whoever taps has no prompt in front: either
            // [lock] cancelled it, or it stayed and the system never answered it, and then this brings them back.
            if (!unanswered.stopped) return
            asked = null
            unanswered.cancellation.cancel()
            // The system may not answer that either. If it does, releasing it again does nothing.
            release(unanswered)
            return promptEnded()
        }
        // The system never answered an earlier prompt.
        asked = null
        askOnReturn = false
        if (unfinishedKeys != null) discardNewKeys()
        prepare(R.string.vault_open_failed) {
            when (val status = withContext(io) { vault.status() }) {
                VaultStatus.New -> gate = newVaultGate()
                is VaultStatus.Lost -> gate = VaultGate.Lost(status.file != null)
                is VaultStatus.Ready -> ask(status.file)
            }
        }
    }

    /** Creates the keys of a new vault and shows its recovery code. */
    fun setUp() {
        if (gate !is VaultGate.SetUp) return
        if (!isDeviceSecure()) {
            gate = null
            event = VaultEvent(R.string.vault_lock_required)
            return
        }
        prepare(R.string.vault_setup_failed, onFailure = { openWithTheOldKey() }) {
            val created = withContext(NonCancellable + io) { vault.keys.newVault() }
            newKeys = created
            replacingCode = false
            codeError = null
            showCode(created)
        }
    }

    /** From [VaultGate.Lost] to an explanation of what a new vault means. */
    fun startNewVault() {
        val lost = gate as? VaultGate.Lost ?: return
        if (preparing) return
        typedCode = ""
        gate = VaultGate.SetUp(if (lost.recoverable) VaultSetUp.StartOver else VaultSetUp.StartOverWithoutKeys)
    }

    /** The user has the code. A setup goes on to the prompt that proves that the new keys work. */
    fun codeSaved() {
        val keys = newKeys ?: return
        if (gate !is VaultGate.SaveCode) return
        if (replacingCode) {
            val open = session ?: return
            prepareOr({ error ->
                if (error is VaultKeysChangedException) return@prepareOr leaveReplacedVault(open)
                val unsure = error is VaultSaveUnsureException
                codeNotSaved(keys, if (unsure) R.string.vault_code_unsure else R.string.vault_code_replace_failed)
            }) {
                withContext(NonCancellable + io) {
                    try {
                        vault.keys.replaceCode(keys)
                    } catch (_: VaultKeysChangedException) {
                        // Another screen has recovered this vault. The same code, for the keys that it has now.
                        vault.keys.replaceCode(vault.keys.newCode(open, requireNotNull(keys.code)))
                    }
                }
                newKeys = null
                gate = null
                event = VaultEvent(R.string.vault_code_replaced)
            }
        } else {
            prepareOr({ codeNotSaved(keys, R.string.vault_setup_failed) }) { ask(keys.file) }
        }
    }

    fun typeCode(typed: String) {
        typedCode = typed
    }

    /** Only for a vault that this device can no longer open: while its own keys work, the code opens nothing. */
    fun recover(typed: String) {
        if (gate !is VaultGate.Lost) return
        if (!isDeviceSecure()) {
            gate = VaultGate.Lost(recoverable = true, error = R.string.vault_lock_required)
            return
        }
        val code = VaultRecoveryCode.parse(typed)
        if (code == null) {
            gate = VaultGate.Lost(recoverable = true, error = R.string.vault_code_typo)
            return
        }
        prepareOr({ gate = VaultGate.Lost(recoverable = true, error = R.string.vault_recover_failed) }) {
            try {
                val recovered = withContext(NonCancellable + io) {
                    val lost = vault.status() as? VaultStatus.Lost ?: throw IOException("The vault is not lost")
                    vault.keys.recover(lost.file ?: throw IOException("There are no keys to recover"), code)
                }
                newKeys = recovered
                replacingCode = false
                ask(recovered.file)
            } catch (_: VaultWrongCodeException) {
                gate = VaultGate.Lost(recoverable = true, error = R.string.vault_code_wrong)
            }
        }
    }

    /**
     * Shows another recovery code. The current one works until the user says that the new one is saved. A lock
     * hides it, and the next unlock shows it again: only the owner may change the code.
     */
    fun newCode() {
        val open = session ?: return
        if (gate != null) return
        prepare(R.string.vault_code_replace_failed, onFailure = { if (it is VaultKeysChangedException) leaveReplacedVault(open) }) {
            val created = withContext(io) { vault.keys.newCode(open) }
            // Nobody has seen this code yet.
            if (session !== open) return@prepare
            newKeys = created
            replacingCode = true
            codeError = null
            showCode(created)
        }
    }

    /** Another screen has put a new vault in the place of [open], so only opening that one lets the code change. */
    private fun leaveReplacedVault(open: VaultSession) {
        discardNewKeys()
        if (session === open) lock()
        event = VaultEvent(R.string.vault_code_vault_replaced)
    }

    fun cancelGate() {
        // What is being prepared would come up after the cancellation.
        if (gate is VaultGate.Prompt || preparing) return
        gate = null
        typedCode = ""
        discardNewKeys()
    }

    /** Hands over the prompt to whoever shows it, who then calls [promptSucceeded] or [promptFailed]. */
    fun takePrompt(): VaultGate.Prompt? {
        val prompt = gate as? VaultGate.Prompt ?: return null
        gate = null
        asked = prompt
        return prompt
    }

    fun promptSucceeded(prompt: VaultGate.Prompt) {
        if (asked !== prompt) return release(prompt)
        asked = null
        if (prompt.cipher == null) return opened(null)
        val attempt = Any().also { opening = it }
        // Nothing may discard the new keys while they are being written.
        preparing = true
        viewModelScope.launch {
            var failure: Exception? = null
            val opened = try {
                withContext(NonCancellable + io) { open(prompt.cipher) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                failure = error
                null
            } finally {
                preparing = false
            }
            // The keys are written by now, whether or not the vault is still wanted.
            if (opened != null && !replacingCode) newKeys = null
            val wanted = opening === attempt
            if (wanted) opening = null
            when {
                opened == null && failure is VaultPromptExpiredException && wanted -> askAgain()
                opened == null -> {
                    release(prompt)
                    event = VaultEvent(R.string.vault_open_failed)
                    // Those keys can never be used now, and the next request finds the ones that took their place.
                    if (failure is VaultKeysChangedException) discardNewKeys()
                    promptEnded(R.string.vault_code_unsure.takeIf { failure is VaultSaveUnsureException })
                }
                wanted -> opened(opened)
            }
        }
    }

    /** The user did not authenticate, or there was no way to ask. */
    fun promptFailed(prompt: VaultGate.Prompt) {
        release(prompt)
        if (asked !== prompt) return
        asked = null
        promptWasStopped = false
        promptEnded()
    }

    /** The user is back in the app after a stop that took away the prompt. */
    fun returned() {
        if (!askOnReturn) return
        askOnReturn = false
        val recovered = unfinishedKeys
        if (recovered == null) requestUnlock() else prepareOr({ recoveryFailed() }) { ask(recovered.file) }
    }

    /** The user authenticated, but the Keystore had dropped the operation: the vault and its keys are fine. */
    private fun askAgain() {
        event = VaultEvent(R.string.vault_prompt_expired)
        val pending = unfinishedKeys
        prepareOr({
            event = VaultEvent(R.string.vault_open_failed)
            promptEnded()
        }) {
            ask(pending?.file ?: withContext(io) { vault.keys.load() } ?: throw IOException("The vault keys are missing"))
        }
    }

    /** Blocking. */
    private fun open(cipher: Cipher): VaultSession {
        val keys = unfinishedKeys ?: return vault.keys.open(cipher)
        return vault.keys.commit(keys, cipher)
    }

    /**
     * Back to where the prompt came from: the code of a setup, which may be written down already, or the code
     * that was typed to recover the vault.
     */
    private fun promptEnded(@StringRes error: Int? = null) {
        val keys = unfinishedKeys ?: return
        if (keys.code != null) return showCode(keys, error)
        discardNewKeys()
        gate = VaultGate.Lost(recoverable = true)
    }

    private fun recoveryFailed() {
        discardNewKeys()
        gate = VaultGate.Lost(recoverable = true, error = R.string.vault_recover_failed)
    }

    /** After a doubt the dialog stays as it was, so without the event the button would seem to do nothing. */
    private fun codeNotSaved(keys: VaultNewKeys, @StringRes error: Int) {
        if (codeError == R.string.vault_code_unsure) event = VaultEvent(R.string.vault_code_unsure)
        showCode(keys, error)
    }

    private fun showCode(keys: VaultNewKeys, @StringRes error: Int? = null) {
        // Once a code may be saved, no later failure makes it certain that it is not.
        if (codeError != R.string.vault_code_unsure) codeError = error
        // The code of an open vault waits for the next unlock.
        if (replacingCode && session == null) return
        gate = VaultGate.SaveCode(requireNotNull(keys.code).grouped(), replacingCode, codeError)
    }

    private suspend fun newVaultGate(): VaultGate {
        // Only decides whether there is one more thing to explain.
        val hasFiles = withContext(io) { runCatching { vault.hasEntries() }.getOrDefault(false) }
        return VaultGate.SetUp(if (hasFiles) VaultSetUp.Upgrade else VaultSetUp.Empty)
    }

    private suspend fun ask(file: VaultKeyFile) {
        val cipher = withContext(io) { vault.keys.cipher(file) }
        gate = VaultGate.Prompt(cipher, promptWasStopped) { vault.keys.release(cipher) }
    }

    private fun release(prompt: VaultGate.Prompt) {
        CoroutineScope(io).launch { runCatching(prompt.release) }
    }

    private fun discardNewKeys() {
        val unused = newKeys ?: return
        newKeys = null
        // A new code uses the pair that the vault already has.
        if (!replacingCode) CoroutineScope(io).launch { runCatching { vault.keys.discard(unused) } }
    }

    /** This device cannot create the new keys, but whoever has files in the old vault must still reach them. */
    private suspend fun openWithTheOldKey() {
        val hasOldFiles = try {
            withContext(io) { vault.status() == VaultStatus.New && vault.hasEntries() }
        } catch (_: Exception) {
            false
        }
        gate = if (hasOldFiles) VaultGate.Prompt(null, promptWasStopped) {} else null
        event = VaultEvent(R.string.vault_setup_failed)
    }

    private fun isDeviceSecure(): Boolean =
        getApplication<Application>().getSystemService(KeyguardManager::class.java).isDeviceSecure

    private fun prepare(@StringRes failure: Int, onFailure: suspend (Exception) -> Unit = {}, block: suspend () -> Unit) =
        prepareOr({
            event = VaultEvent(failure)
            onFailure(it)
        }, block)

    private fun prepareOr(onFailure: suspend (Exception) -> Unit, block: suspend () -> Unit) {
        if (preparing) return
        preparing = true
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                onFailure(error)
            } finally {
                preparing = false
            }
        }
    }

    /** The user has authenticated and [opened] is the result, or null if there is only the old key. */
    internal fun opened(opened: VaultSession?) {
        session = opened
        unlocked = true
        promptWasStopped = false
        typedCode = ""
        newKeys?.takeIf { replacingCode }?.let {
            if (it.file.vaultId == opened?.sealingKey?.vaultId) showCode(it, codeError) else newKeys = null
        }
        deleteStalePreviews()
        viewModelScope.launch {
            loadEntries()
            if (opened != null && session === opened && content is VaultContent.Loaded) {
                migrate(opened)
                adoptExtras(opened)
            }
        }
    }

    private suspend fun adoptExtras(open: VaultSession) {
        if (session !== open) return
        val adopted = try {
            withContext(io) { vault.adoptExtras(open) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // It is tried again the next time the vault opens.
            false
        }
        if (!adopted) return
        extrasVersion++
        if (session === open) refresh()
    }

    /** Goes on with what is left from the old formats. After a lock, only until the file it is on is done. */
    private suspend fun migrate(open: VaultSession) {
        // The end may get here before the progress that was posted on the way to it.
        var worked = false
        var ended = false
        val result = try {
            withContext(io) {
                vault.migrate(open, goOn = { session === open }) { number, total ->
                    worked = true
                    viewModelScope.launch { if (session === open && !ended) migration = VaultProgress(number, total) }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // It goes on the next time the vault opens.
            null
        }
        ended = true
        if (session !== open) return
        migration = null
        if (!worked) return
        refresh()
        if (result == null || !result.finished) {
            event = VaultEvent(R.string.vault_migration_paused)
        } else if (result.unreadable > 0) {
            event = VaultEvent(R.string.vault_migration_no_key)
        } else if (result.kept > 0) {
            event = VaultEvent(R.string.vault_migration_kept)
        }
    }

    /**
     * Once the prompt is answered, a lock wins over the unlock. Before that it cancels the prompt, which is asked
     * again on return, or from the code of a setup.
     *
     * If it is the prompt that stops the activity on some device, cancelling it every time would never let the
     * vault open. So the next prompt after a cancelled one stays, and its answer waits until the app is back on
     * the screen (see GalleryApp).
     *
     * The code of a setup stays on the screen, as going on from it takes a prompt anyway.
     */
    fun lock() {
        opening = null
        asked?.stopped = true
        asked?.takeUnless { it.survivesStop }?.let {
            asked = null
            promptWasStopped = true
            it.cancellation.cancel()
            val setUp = unfinishedKeys?.takeIf { keys -> keys.code != null }
            if (setUp != null) showCode(setUp) else askOnReturn = true
        }
        (gate as? VaultGate.Prompt)?.let {
            gate = null
            release(it)
            promptEnded()
        }
        if ((gate as? VaultGate.SaveCode)?.replacing == true) gate = null
        session = null
        migration = null
        unlocked = false
        preview = null
        content = VaultContent.Loading
        orphans = emptyList()
        thumbnails.evictAll()
    }

    override fun onCleared() {
        session = null
    }

    fun refresh() {
        viewModelScope.launch { loadEntries() }
    }

    private suspend fun loadEntries() {
        val open = session
        val loaded = try {
            val listing = withContext(io) { vault.listing(open) }
            Pair(VaultContent.Loaded(listing.entries), listing.orphans)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Pair(VaultContent.Failed, emptyList())
        }
        if (unlocked) {
            content = loaded.first
            orphans = loaded.second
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
            if (unlocked) vaultThumbnail(isVideo) { openReader(entry) } else null
        }?.releasedIfLocked()
        (picture as? VaultPicture.Ready)?.bitmap?.let { thumbnails.put(entry.fileName, it) }
        return picture
    }

    suspend fun image(entry: VaultEntry, screenSide: Int): VaultPicture =
        withContext(io) { vaultImage(screenSide) { openReader(entry) } }.releasedIfLocked()

    /** The vault may have been locked during the work, and nothing decrypted stays behind then. */
    private fun VaultPicture.releasedIfLocked() = also { if (!unlocked && it is VaultPicture.Ready) it.release() }

    /** Blocking. The caller closes the reader. */
    fun openReader(entry: VaultEntry): VaultReader {
        val open = session
        if (!unlocked) throw IOException("Vault is locked")
        return vault.openReader(entry, open)
    }

    /** Closes [resource] off the main thread, even if this ViewModel is already cleared. */
    fun closeInBackground(resource: Closeable) {
        CoroutineScope(io).launch { resource.close() }
    }

    /** A lock does not stop it, so it keeps the session until it ends. */
    fun restore(entry: VaultEntry) = start(VaultOperation.Restoring) {
        val open = session
        val message = try {
            val kept = withContext(io) {
                vault.restore(entry, open)
                vault.entries(open).any { it.fileName == entry.fileName }
            }
            extrasVersion++
            if (preview?.entry?.fileName == entry.fileName) preview = null
            if (kept) R.string.vault_restored_kept else R.string.vault_item_restored
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: VaultEarlierVaultException) {
            R.string.vault_item_earlier_vault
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

    fun deleteOrphan(fileName: String) = start(VaultOperation.Deleting) {
        val deleted = try {
            withContext(io) { vault.deleteOrphan(fileName) }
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

    /**
     * Copies [items] into the vault, all or none, and leaves them in [pendingImport]. It works while locked.
     * That the vault can still be opened is checked at the start and again at the end, as the originals are
     * deleted next.
     */
    fun import(items: List<MediaItem>) = start(VaultOperation.Importing(1, items.size)) {
        val imported = mutableListOf<VaultEntry>()
        try {
            val target = withContext(io) { vault.sealingKey() }
            items.forEachIndexed { index, item ->
                operation = VaultOperation.Importing(index + 1, items.size)
                // Added inside the block: a cancellation discards the result, but not the vault copy.
                withContext(io) { imported += vault.importItem(item, target) }
            }
            withContext(io) {
                if (vault.sealingKey().vaultId != target.vaultId) throw IOException("The vault keys have changed")
            }
            pendingImport = VaultImport(items, imported)
            null
        } catch (error: Throwable) {
            withContext(NonCancellable + io) { imported.forEach { vault.rollback(it) } }
            if (error is CancellationException) throw error
            when (error) {
                is VaultNotSetUpException -> {
                    val explained = newVaultGate()
                    if (gate == null && asked == null && !preparing) gate = explained
                    null
                }
                is VaultKeyLostException -> VaultEvent(R.string.vault_import_lost)
                else -> VaultEvent(R.string.import_vault_failed)
            }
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
        if (!confirmed) {
            rollBack(finished, R.string.operation_cancelled_no_move)
            return
        }
        viewModelScope.launch {
            withContext(NonCancellable + io) { vault.forgetExtras(finished.items) }
            extrasVersion++
        }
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
