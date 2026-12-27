package app.galeria.data

import java.io.FilterInputStream
import java.io.IOException
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/**
 * [kept] files stay as they were because they are damaged, missing, or too large to decrypt in memory.
 * [unreadable] ones stay too, but nothing can open them any more because the old key is gone.
 * [finished] is false if there is more to do another time, also because a file could not be read just now.
 */
class VaultMigrationResult(val kept: Int, val unreadable: Int, val finished: Boolean)

/** The old file is missing or could not be read, which says nothing about the others. */
private class VaultReadException(cause: Throwable) : IOException("The old file could not be read", cause)

/** The same item kept in another format. */
internal fun VaultEntry.stored(format: VaultFormat) = VaultEntry(item, fileName, importedAt, format)

/**
 * Each file goes through these steps, and the old copy is deleted only in the last one:
 *  1. it is written again in the new format, under the same name in another directory, and synced;
 *  2. the new file is read back whole and compared;
 *  3. the key that opens the vault is checked to be still there;
 *  4. the index changes to the new file in a single commit;
 *  5. the old file is deleted.
 */
internal class VaultMigration(
    private val files: VaultFileStore,
    private val entries: () -> List<VaultEntry>,
    private val updateIndex: ((List<VaultEntry>) -> List<VaultEntry>) -> Boolean,
    private val keystore: VaultKeystore,
    private val sealingKey: () -> VaultSealingKey,
) {
    fun run(session: VaultSession, goOn: () -> Boolean, onFile: (Int, Int) -> Unit): VaultMigrationResult {
        val old = entries().filter { it.format != VaultFormat.Sealed }
        var kept = 0
        var unreadable = 0
        var skipped = 0
        old.forEachIndexed { index, entry ->
            if (!goOn()) return VaultMigrationResult(kept, unreadable, finished = false)
            onFile(index + 1, old.size)
            try {
                migrate(entry, session)
            } catch (_: VaultDamagedException) {
                kept++
            } catch (_: OutOfMemoryError) {
                kept++
            } catch (_: VaultOldKeyMissingException) {
                unreadable++
            } catch (_: VaultReadException) {
                if (isListed(entry)) if (files.exists(entry)) skipped++ else kept++
            } catch (_: IOException) {
                // A full disk or a busy Keystore would fail for the next file too.
                if (isListed(entry)) return VaultMigrationResult(kept, unreadable, finished = false)
            }
        }
        deleteMigratedLeftovers(session)
        if (files.oldFolderIsEmpty() && entries().none { it.format != VaultFormat.Sealed }) keystore.deleteOldKey()
        return VaultMigrationResult(kept, unreadable, finished = skipped == 0)
    }

    private fun migrate(entry: VaultEntry, session: VaultSession) {
        val source = MessageDigest.getInstance("SHA-256")
        val sealed = DigestInputStream(OldFile(reading { files.openReader(entry, null) }), source).use {
            files.rewrite(entry, it, session.sealingKey)
        }
        val listed = try {
            if (!source.digest().contentEquals(digestOf(sealed, session))) throw IOException("The new file is not equal")
            if (sealingKey().vaultId != session.sealingKey.vaultId) throw IOException("The vault keys have changed")
            isListed(entry)
        } catch (error: Exception) {
            files.delete(sealed)
            // Whatever is wrong is not the old file, so it must not count as damaged.
            throw IOException("The new file could not be verified", error)
        }
        var replaced = false
        if (listed) {
            val saved = updateIndex { current ->
                replaced = current.any { it.isSameAs(entry) }
                current.map { if (it.isSameAs(entry)) sealed else it }
            }
            // It may have reached the disk after all, so both files stay.
            if (!saved) throw IOException("Unable to save the vault index")
        }
        // If it is not in the list any more, the user has restored or deleted it meanwhile.
        files.delete(if (replaced) entry else sealed)
    }

    private class OldFile(reader: VaultReader) : FilterInputStream(VaultInputStream(reader)) {
        override fun read() = reading { super.read() }
        override fun read(buffer: ByteArray, offset: Int, length: Int) = reading { super.read(buffer, offset, length) }
    }

    /** Old files whose new copy is already in the index: the process died just before deleting them. */
    private fun deleteMigratedLeftovers(session: VaultSession) {
        for (entry in entries().filter { it.format == VaultFormat.Sealed }) {
            val old = entry.stored(VaultFormat.Chunked)
            if (!files.exists(old)) continue
            try {
                digestOf(entry, session)
                files.delete(old)
            } catch (_: IOException) {
                // Then the old one could be the only good copy.
            }
        }
    }

    private fun digestOf(entry: VaultEntry, session: VaultSession): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(VaultInputStream(files.openReader(entry, session)), digest).use {
            it.transferTo(OutputStream.nullOutputStream())
        }
        return digest.digest()
    }

    private fun isListed(entry: VaultEntry) = entries().any { it.isSameAs(entry) }

    private fun VaultEntry.isSameAs(other: VaultEntry) = fileName == other.fileName && format == other.format
}

/** Marks the failures of [block] as those of one file, unless their class already says so. */
private inline fun <T> reading(block: () -> T): T =
    try {
        block()
    } catch (error: IOException) {
        throw when (error) {
            is VaultDamagedException, is VaultOldKeyMissingException -> error
            else -> VaultReadException(error)
        }
    }
