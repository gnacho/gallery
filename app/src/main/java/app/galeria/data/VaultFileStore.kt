package app.galeria.data

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKey

/** How a vault file is laid out, and where. The ids are stored in the index; see VaultCodec for the layouts. */
enum class VaultFormat(val id: Int, internal val folder: String) {
    Legacy(1, "vault"),
    Chunked(2, "vault"),
    Sealed(3, "vault2"),
}

class VaultEntry(
    val item: MediaItem,
    val fileName: String,
    val importedAt: Long,
    val format: VaultFormat,
    val extras: ItemExtras = ItemExtras(),
)

/** The old key is gone, and with it the only way to read the files in the old formats. */
class VaultOldKeyMissingException : IOException("The key of the old vault is missing")

/** Writes only [VaultFormat.Sealed] files. The other two need [oldKey] and are only read. */
class VaultFileStore(
    private val context: Context,
    private val oldKey: () -> SecretKey?,
    private val codec: VaultCodec = VaultCodec(),
) {
    private val directory = folderOf(VaultFormat.Sealed)

    @Volatile
    private var parentSynced = false

    /**
     * Deals with the temporary files an interrupted write left behind. [isReferenced] tells whether the
     * index names a file. Such a file was complete, as the index is saved after the rename: if only the
     * temporary name is found, a power loss undid the rename and it is done again. If the final file
     * exists too, it is the good one. Every other temporary file is an unfinished write and is deleted.
     *
     * A migration writes a file whose name the index already has. While the old file is there, the new
     * one is still unfinished.
     */
    fun recoverTemps(isReferenced: (String) -> Boolean) {
        val old = folderOf(VaultFormat.Chunked)
        for (folder in listOf(old, directory)) {
            folder.listFiles { file -> file.name.endsWith(TempSuffix) && file.path !in activeTemps }?.forEach { temp ->
                val name = temp.name.removeSuffix(TempSuffix)
                val final = File(folder, name)
                val migrating = folder == directory && File(old, name).exists()
                // If this rename fails or is lost, the temporary file stays and the next start tries again.
                if (isReferenced(name) && !final.exists() && !migrating) temp.renameTo(final) else temp.delete()
            }
        }
    }

    /** Encrypts [source] into a new file, which exists under its final name only once complete. */
    fun write(item: MediaItem, source: InputStream, target: VaultSealingKey, extras: ItemExtras = ItemExtras()): VaultEntry =
        write(
            VaultEntry(item, UUID.randomUUID().toString(), System.currentTimeMillis(), VaultFormat.Sealed, extras),
            source,
            target,
        )

    /** Encrypts [clear], the content of the old [entry], into the file that replaces it. The old one stays. */
    fun rewrite(entry: VaultEntry, clear: InputStream, target: VaultSealingKey): VaultEntry =
        write(VaultEntry(entry.item, entry.fileName, entry.importedAt, VaultFormat.Sealed, entry.extras), clear, target)

    private fun write(entry: VaultEntry, source: InputStream, target: VaultSealingKey): VaultEntry {
        // mkdirs() also returns false when another import has just created it.
        check(directory.mkdirs() || directory.isDirectory) { "Unable to create the vault directory" }
        if (!parentSynced) {
            // Even if the directory exists: an earlier process may have died before syncing it.
            syncDirectory(directory.parentFile!!)
            parentSynced = true
        }
        val temp = File(directory, entry.fileName + TempSuffix)
        activeTemps += temp.path
        try {
            FileOutputStream(temp).use { output ->
                codec.seal(source, output, target, fileId(entry))
                output.flush()
                output.fd.sync()
            }
            Files.move(temp.toPath(), fileOf(entry).toPath(), StandardCopyOption.ATOMIC_MOVE)
            try {
                syncDirectory(directory)
            } catch (error: Throwable) {
                delete(entry)
                throw error
            }
        } finally {
            temp.delete()
            activeTemps -= temp.path
        }
        return entry
    }

    /** [session] is only needed for [VaultFormat.Sealed]. */
    fun openReader(entry: VaultEntry, session: VaultSession?): VaultReader = when (entry.format) {
        VaultFormat.Sealed ->
            codec.openSealed(fileOf(entry), session ?: throw IOException("Vault is locked"), fileId(entry))
        VaultFormat.Chunked -> codec.openChunked(fileOf(entry), requireOldKey(), fileId(entry))
        VaultFormat.Legacy -> MemoryVaultReader(readLegacy(entry))
    }

    /** Returns whether the file is gone. */
    fun delete(entry: VaultEntry): Boolean = fileOf(entry).let { it.delete() || !it.exists() }

    /** Deletes a file of [fileName] in every format's folder, for an orphan the index no longer lists. */
    fun deleteByName(fileName: String) {
        VaultFormat.entries.forEach { format -> File(folderOf(format), fileName).delete() }
    }

    fun exists(entry: VaultEntry): Boolean = fileOf(entry).exists()

    fun hasSealedFiles(): Boolean = directory.exists() && !isEmpty(directory)

    /** Whether nothing at all is left where the old formats lived, not even files that no entry names. */
    fun oldFolderIsEmpty(): Boolean = folderOf(VaultFormat.Chunked).let { !it.exists() || isEmpty(it) }

    // The listing is null when it cannot be read, which says nothing about the content.
    private fun isEmpty(folder: File) = folder.list()?.isEmpty() ?: false

    private fun readLegacy(entry: VaultEntry): ByteArray {
        val bytes = fileOf(entry).readBytes()
        if (bytes.size <= 12) throw VaultDamagedException("Vault file is too short")
        val key = requireOldKey()
        return cipherOrIoError {
            codec.decrypt(VaultPayload(bytes.copyOfRange(0, 12), bytes.copyOfRange(12, bytes.size)), key)
        }
    }

    private fun requireOldKey(): SecretKey =
        cipherOrIoError { oldKey() } ?: throw VaultOldKeyMissingException()

    private fun fileId(entry: VaultEntry): UUID =
        try {
            UUID.fromString(entry.fileName)
        } catch (error: IllegalArgumentException) {
            throw VaultDamagedException("Vault file name is not a file id", error)
        }

    private fun fileOf(entry: VaultEntry) = File(folderOf(entry.format), entry.fileName)

    private fun folderOf(format: VaultFormat) = File(context.filesDir, format.folder)

    private companion object {
        const val TempSuffix = ".tmp"

        // Shared by all instances: a recreated activity opens a new store while an import may still be running.
        val activeTemps: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
