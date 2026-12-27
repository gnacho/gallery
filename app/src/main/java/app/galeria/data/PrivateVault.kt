package app.galeria.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import java.io.IOException
import java.io.InputStream

/** Files can only be added once the vault has keys. */
class VaultNotSetUpException : IOException("The vault has no keys yet")

sealed interface VaultStatus {
    /** No keys yet. There may be files in the old formats. */
    data object New : VaultStatus

    /** Waiting for the user to authenticate. */
    class Ready(val file: VaultKeyFile) : VaultStatus

    /** The device can no longer open the vault. The recovery code can, unless the key file is lost too. */
    class Lost(val file: VaultKeyFile?) : VaultStatus
}

/**
 * The files of the vault, their index and their keys. Reading a file needs the session that authenticating
 * gives, and adding one does not.
 */
class PrivateVault(
    private val context: Context,
    private val files: VaultFileStore,
    private val index: VaultIndexStore,
    val keys: VaultKeyring,
    private val keystore: VaultKeystore,
) {
    constructor(context: Context, keystore: VaultKeystore = AndroidVaultKeystore()) : this(
        context,
        VaultFileStore(context, keystore::oldKey),
        VaultIndexStore(context),
        VaultKeyring(context, keystore),
        keystore,
    )

    private val resolver: ContentResolver = context.contentResolver

    init {
        files.recoverTemps(index::mentions)
    }

    fun entries(): List<VaultEntry> = index.load()

    /** Passing failures are thrown, so [VaultStatus.Lost] means that the keys are gone and not just out of reach. */
    fun status(): VaultStatus {
        val file = try {
            keys.load()
        } catch (_: VaultDamagedException) {
            return VaultStatus.Lost(null)
        }
        return when {
            file != null -> if (keys.isAlive(file)) VaultStatus.Ready(file) else VaultStatus.Lost(file)
            files.hasSealedFiles() || index.load().any { it.format == VaultFormat.Sealed } -> VaultStatus.Lost(null)
            else -> VaultStatus.New
        }
    }

    /**
     * What it takes to add files, after checking that they could be read again later. Throws
     * [VaultNotSetUpException] or [VaultKeyLostException].
     */
    fun sealingKey(): VaultSealingKey = when (val status = status()) {
        VaultStatus.New -> throw VaultNotSetUpException()
        is VaultStatus.Ready -> status.file.sealingKey
        is VaultStatus.Lost -> throw VaultKeyLostException()
    }

    fun importItem(item: MediaItem, target: VaultSealingKey = sealingKey()): VaultEntry {
        val entry = openSource(Uri.parse(item.uri)).use { files.write(item, it, target) }
        var saved = false
        try {
            saved = updateIndex { listOf(entry) + it }
        } finally {
            if (!saved) files.delete(entry)
        }
        if (!saved) throw IOException("Unable to save the vault index")
        return entry
    }

    /** Random access to the content, in any format. The caller closes it. [session] is null only for old files. */
    fun openReader(entry: VaultEntry, session: VaultSession?): VaultReader =
        try {
            files.openReader(entry, session)
        } catch (error: IOException) {
            // A migration may have moved it since the caller read the list, and even deleted the old key.
            val current = index.load().find { it.fileName == entry.fileName && it.format != entry.format } ?: throw error
            files.openReader(current, session)
        }

    /** Sequential access to the content, in any format. The caller closes it. */
    fun openStream(entry: VaultEntry, session: VaultSession?): InputStream = VaultInputStream(openReader(entry, session))

    /**
     * Removes the entry and then its file. Returns false, with both untouched, if the index cannot be saved.
     */
    fun rollback(entry: VaultEntry): Boolean {
        if (!updateIndex { entries -> entries.filterNot { it.fileName == entry.fileName } }) return false
        VaultFormat.entries.forEach { files.delete(entry.stored(it)) }
        return true
    }

    /**
     * Copies the entry back to MediaStore and then removes it from the vault. If only the removal fails,
     * the entry stays listed: the item is then in both places, never in none.
     */
    fun restore(entry: VaultEntry, session: VaultSession?): Uri {
        val restored = openStream(entry, session).use { MediaStoreOperations.importStream(resolver, entry.item, it) }
        rollback(entry)
        return restored
    }

    fun deletePermanent(entry: VaultEntry): Boolean = rollback(entry)

    /**
     * Moves the files in the old formats to the current one, each with its own key, and at the end deletes
     * the old key. It can stop between any two files, or die at any point, and go on another day.
     */
    fun migrate(session: VaultSession, goOn: () -> Boolean, onFile: (Int, Int) -> Unit = { _, _ -> }): VaultMigrationResult =
        synchronized(MigrationLock) {
            VaultMigration(files, ::entries, ::updateIndex, keystore, ::sealingKey).run(session, goOn, onFile)
        }

    /** The source is deleted after the import, so it is read with its GPS tags when the app may see them. */
    private fun openSource(uri: Uri): InputStream {
        val original = OriginalMedia.uri(uri, OriginalMedia.canReadLocation(context))
        val source = try {
            resolver.openInputStream(original)
        } catch (error: Exception) {
            // Other providers may not know about originals. MediaStore does, and its item is deleted after the
            // import: settling for the redacted copy would lose the GPS tags for good.
            if (original == uri || uri.authority == MediaStore.AUTHORITY) throw error
            resolver.openInputStream(uri)
        }
        return requireNotNull(source) { "Unable to open the source" }
    }

    private fun updateIndex(change: (List<VaultEntry>) -> List<VaultEntry>): Boolean =
        synchronized(IndexLock) { index.replace(change(index.load())) }

    private companion object {
        // Shared by all instances: they write the same preferences.
        val IndexLock = Any()
        val MigrationLock = Any()
    }
}
