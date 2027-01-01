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
 * The files of the vault, their index and their keys. Reading the index needs the session that authenticating
 * gives, and adding a file does not.
 */
class PrivateVault(
    private val context: Context,
    private val files: VaultFileStore,
    private val index: VaultIndexStore,
    val keys: VaultKeyring,
    private val keystore: VaultKeystore,
    private val records: VaultIndexRecords,
) {
    constructor(context: Context, keystore: VaultKeystore = AndroidVaultKeystore()) : this(
        context,
        VaultFileStore(context, keystore::oldKey),
        VaultIndexStore(context),
        VaultKeyring(context, keystore),
        keystore,
        VaultIndexRecords(context),
    )

    private val resolver: ContentResolver = context.contentResolver
    private val extras = ItemExtrasStore(context)

    init {
        records.recoverTemps()
        files.recoverTemps(::mentions)
    }

    /** The entries of the vault. Without a session, only the plaintext ones, which need no key to read. */
    fun entries(session: VaultSession?): List<VaultEntry> = listing(session).entries

    /** What cannot be decrypted, of an earlier vault or damaged, that the user may still delete. */
    fun orphans(session: VaultSession?): List<VaultOrphan> = listing(session).orphans

    fun listing(session: VaultSession?): VaultListing {
        val plaintext = index.load()
        if (session == null) return VaultListing(plaintext, emptyList(), complete = true)
        val sealed = records.list(session)
        val byName = LinkedHashMap<String, VaultEntry>()
        sealed.entries.forEach { byName[it.fileName] = it }
        for (entry in plaintext) {
            // A non-sealed entry has not been converted yet: it wins over a record, which could be a leftover of
            // a write whose directory sync failed. A sealed plaintext entry is stale, so its record wins.
            if (entry.format != VaultFormat.Sealed || entry.fileName !in byName) byName[entry.fileName] = entry
        }
        val entries = byName.values.sortedWith(compareByDescending<VaultEntry> { it.importedAt }.thenBy { it.fileName })
        // An orphan whose name a listed entry uses would be a second row with the same key.
        val orphans = sealed.orphans.filter { orphan -> orphan.fileName !in byName }
        return VaultListing(entries, orphans, sealed.complete)
    }

    /** Whether anything at all is kept, in any form. Used by the gates, which run before there is a session. */
    fun hasEntries(): Boolean = index.load().isNotEmpty() || records.hasRecords()

    /** Whether [fileName] names anything, in the plaintext document or in a record. No session. */
    fun mentions(fileName: String): Boolean = index.mentions(fileName) || records.byName(fileName)

    /** Passing failures are thrown, so [VaultStatus.Lost] means that the keys are gone and not just out of reach. */
    fun status(): VaultStatus {
        val file = try {
            keys.load()
        } catch (_: VaultDamagedException) {
            return VaultStatus.Lost(null)
        }
        return when {
            file != null -> if (keys.isAlive(file)) VaultStatus.Ready(file) else VaultStatus.Lost(file)
            hasSealedEntries() -> VaultStatus.Lost(null)
            else -> VaultStatus.New
        }
    }

    private fun hasSealedEntries(): Boolean =
        files.hasSealedFiles() || records.hasRecords() || index.hasSealed()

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
        val entry = openSource(Uri.parse(item.uri)).use { files.write(item, it, target, extras.read(item.uri)) }
        var saved = false
        try {
            synchronized(IndexLock) { records.write(entry, target) }
            saved = true
        } catch (_: Exception) {
            // The record did not reach the disk, so the file alone must not stay.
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
            val current = entries(session).find { it.fileName == entry.fileName && it.format != entry.format } ?: throw error
            files.openReader(current, session)
        }

    /** Sequential access to the content, in any format. The caller closes it. */
    fun openStream(entry: VaultEntry, session: VaultSession?): InputStream = VaultInputStream(openReader(entry, session))

    /**
     * Removes the entry and then its file. Returns false, with both untouched, if the index cannot be saved.
     * The plaintext entry goes first, so what is left still names the file until the record is gone too.
     */
    fun rollback(entry: VaultEntry): Boolean {
        val removed = synchronized(IndexLock) {
            val plaintext = index.load()
            val plaintextRemoved = if (plaintext.any { it.fileName == entry.fileName }) {
                index.replace(plaintext.filterNot { it.fileName == entry.fileName })
            } else {
                true
            }
            // If the record is still there, its file must stay too.
            if (!plaintextRemoved) false else records.delete(entry.fileName)
        }
        if (!removed) return false
        VaultFormat.entries.forEach { files.delete(entry.stored(it)) }
        return true
    }

    /** Removes an orphan the index no longer lists, together with its file. */
    fun deleteOrphan(fileName: String): Boolean = synchronized(IndexLock) {
        if (!records.delete(fileName)) false
        else {
            // The file of a listed entry must stay, whatever a redundant record of that name held.
            if (index.load().none { it.fileName == fileName }) files.deleteByName(fileName)
            true
        }
    }

    /**
     * Copies the entry back to MediaStore and then removes it from the vault. If only the removal fails,
     * the entry stays listed: the item is then in both places, never in none.
     */
    fun restore(entry: VaultEntry, session: VaultSession?): Uri {
        val restored = openStream(entry, session).use { MediaStoreOperations.importStream(resolver, entry.item, it) }
        extras.write(restored.toString(), entry.extras)
        rollback(entry)
        return restored
    }

    fun deletePermanent(entry: VaultEntry): Boolean = rollback(entry)

    /** Once the originals are gone, what was kept about them is only in their records. */
    fun forgetExtras(items: List<MediaItem>) = items.forEach { extras.remove(it.uri) }

    /**
     * Moves into the records what is still kept outside about items whose original is gone: those moved by an
     * earlier version, or by a process that died before the delete request was answered. Returns whether any was.
     */
    fun adoptExtras(session: VaultSession): Boolean {
        var adopted = false
        for (entry in entries(session)) {
            if (entry.format != VaultFormat.Sealed) continue
            val left = extras.read(entry.item.uri)
            if (left.isEmpty || !isGone(Uri.parse(entry.item.uri))) continue
            val merged = ItemExtras(
                note = left.note ?: entry.extras.note,
                people = entry.extras.people + left.people,
                album = left.album ?: entry.extras.album,
            )
            synchronized(IndexLock) {
                // A concurrent restore or delete must not come back.
                if (records.byName(entry.fileName)) {
                    val updated = VaultEntry(entry.item, entry.fileName, entry.importedAt, entry.format, merged)
                    records.write(updated, session.sealingKey)
                    val reread = records.read(entry.fileName, session)
                    if (reread != null && sameEntry(reread, updated)) {
                        extras.remove(entry.item.uri)
                        adopted = true
                    }
                }
            }
        }
        return adopted
    }

    /** Only an answer without rows says so. No answer at all leaves things as they are. */
    private fun isGone(uri: Uri): Boolean =
        runCatching { resolver.query(uri, arrayOf(MediaStore.MediaColumns._ID), null, null, null)?.use { it.count == 0 } }
            .getOrNull() == true

    /**
     * Moves the plaintext index into sealed records, then the files in the old formats into the current one.
     * The second half needs a whole, migrated index, so it runs only once the first has finished. Both stop
     * between two steps, or die at any point, and go on another day.
     */
    fun migrate(session: VaultSession, goOn: () -> Boolean, onFile: (Int, Int) -> Unit = { _, _ -> }): VaultMigrationResult =
        synchronized(MigrationLock) {
            val indexMigration = VaultIndexMigration(
                plaintextEntries = { index.load().filter { it.format == VaultFormat.Sealed } },
                damagedDocuments = index::damagedDocuments,
                unreadableDocument = index::unreadableDocument,
                migrateEntry = { entry -> migrateIndexEntry(entry, session) },
                removeEntries = { verified -> removeIndexEntries(verified) },
                migrateDocument = { document -> migrateIndexDocument(document, session) },
                migrateUnreadable = { document -> migrateUnreadableDocument(document, session) },
            )
            if (!indexMigration.run(goOn).finished) {
                return VaultMigrationResult(kept = 0, unreadable = 0, finished = false)
            }
            VaultMigration(
                files,
                listing = { listing(session) },
                isListed = { entry -> isListed(entry, session) },
                updateIndex = { entry, sealed -> replaceFormat(entry, sealed, session) },
                keystore,
                ::sealingKey,
            ).run(session, goOn, onFile)
        }

    /** Writes and verifies the record of [entry]; false if a concurrent delete took the entry away. */
    private fun migrateIndexEntry(entry: VaultEntry, session: VaultSession): Boolean {
        synchronized(IndexLock) {
            // Re-check under the lock: a concurrent restore or delete must never come back.
            if (index.load().none { it.fileName == entry.fileName }) return false
            val existing = try {
                records.read(entry.fileName, session)
            } catch (_: VaultDamagedException) {
                null // Damaged or of an earlier vault: rewrite it from the plaintext entry.
            }
            if (existing == null || !sameEntry(existing, entry)) {
                records.write(entry, session.sealingKey)
                val reread = records.read(entry.fileName, session) ?: throw IOException("Unable to read back the vault index record")
                if (!sameEntry(reread, entry)) {
                    records.delete(entry.fileName)
                    throw IOException("The vault index record does not match")
                }
            }
            return true
        }
    }

    /** Removes the verified entries from the plaintext document in one commit, only if they are still there. */
    private fun removeIndexEntries(verified: Set<String>) = synchronized(IndexLock) {
        if (!index.replace(index.load().filterNot { it.fileName in verified })) {
            throw IOException("Unable to save the vault index")
        }
    }

    private fun migrateIndexDocument(document: String, session: VaultSession) = synchronized(IndexLock) {
        records.writeOpaque(document, session.sealingKey)
        if (!index.removeDamagedDocuments(setOf(document))) throw IOException("Unable to save the vault index")
    }

    private fun migrateUnreadableDocument(document: String, session: VaultSession) = synchronized(IndexLock) {
        records.writeOpaque(document, session.sealingKey)
        if (!index.clearEntries()) throw IOException("Unable to save the vault index")
    }

    /** Whether [entry] is still in the plaintext document, as a non-sealed entry awaiting conversion. */
    private fun isListed(entry: VaultEntry, session: VaultSession): Boolean =
        index.load().any { it.fileName == entry.fileName && it.format == entry.format }

    /**
     * Replaces a non-sealed plaintext entry with its sealed copy: the record is written and read back before the
     * plaintext entry goes, so a file never loses its index entry. Returns whether it was still listed.
     */
    private fun replaceFormat(entry: VaultEntry, sealed: VaultEntry, session: VaultSession): Boolean = synchronized(IndexLock) {
        val plaintext = index.load()
        if (plaintext.none { it.fileName == entry.fileName && it.format == entry.format }) {
            false
        } else {
            records.write(sealed, session.sealingKey)
            val reread = records.read(entry.fileName, session) ?: throw IOException("Unable to read back the vault index record")
            if (!sameEntry(reread, sealed)) {
                records.delete(entry.fileName)
                throw IOException("The vault index record does not match")
            }
            if (!index.replace(plaintext.filterNot { it.fileName == entry.fileName })) {
                throw IOException("Unable to save the vault index")
            }
            true
        }
    }

    private fun sameEntry(a: VaultEntry, b: VaultEntry): Boolean =
        a.item == b.item && a.fileName == b.fileName && a.importedAt == b.importedAt && a.format == b.format &&
            a.extras == b.extras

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

    private companion object {
        // Shared by all instances: they write the same preferences and the same records.
        val IndexLock = Any()
        val MigrationLock = Any()
    }
}
