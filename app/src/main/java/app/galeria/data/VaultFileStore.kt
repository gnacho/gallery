package app.galeria.data

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKey

/** How a vault file is laid out. The ids are stored in the index; see VaultCodec for the layouts. */
enum class VaultFormat(val id: Int) {
    Legacy(1),
    Chunked(2),
}

class VaultEntry(
    val item: MediaItem,
    val fileName: String,
    val importedAt: Long,
    val format: VaultFormat,
)

class VaultFileStore(
    context: Context,
    private val key: SecretKey,
    private val codec: VaultCodec = VaultCodec(),
) {
    private val directory = File(context.filesDir, "vault")

    @Volatile
    private var parentSynced = false

    /**
     * Deals with the temporary files an interrupted write left behind. [isReferenced] tells whether the
     * index names a file. Such a file was complete, as the index is saved after the rename: if only the
     * temporary name is found, a power loss undid the rename and it is done again. If the final file
     * exists too, it is the good one. Every other temporary file is an unfinished write and is deleted.
     */
    fun recoverTemps(isReferenced: (String) -> Boolean) {
        directory.listFiles { file -> file.name.endsWith(TempSuffix) && file.path !in activeTemps }?.forEach { temp ->
            val name = temp.name.removeSuffix(TempSuffix)
            val final = File(directory, name)
            // If this rename fails or is lost, the temporary file stays and the next start tries again.
            if (isReferenced(name) && !final.exists()) temp.renameTo(final) else temp.delete()
        }
    }

    /** Encrypts [source] into a new file, which exists under its final name only once complete. */
    fun write(item: MediaItem, source: InputStream): VaultEntry {
        // mkdirs() also returns false when another import has just created it.
        check(directory.mkdirs() || directory.isDirectory) { "Unable to create the vault directory" }
        if (!parentSynced) {
            // Even if the directory exists: an earlier process may have died before syncing it.
            syncDirectory(directory.parentFile!!)
            parentSynced = true
        }
        val id = UUID.randomUUID()
        val entry = VaultEntry(item, id.toString(), System.currentTimeMillis(), VaultFormat.Chunked)
        val temp = File(directory, entry.fileName + TempSuffix)
        activeTemps += temp.path
        try {
            FileOutputStream(temp).use { output ->
                codec.encrypt(source, output, key, id)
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

    fun openReader(entry: VaultEntry): VaultReader = when (entry.format) {
        VaultFormat.Chunked -> codec.openChunked(fileOf(entry), key, fileId(entry))
        VaultFormat.Legacy -> MemoryVaultReader(readLegacy(entry))
    }

    fun openStream(entry: VaultEntry): InputStream = VaultInputStream(openReader(entry))

    /** Returns whether the file is gone. */
    fun delete(entry: VaultEntry): Boolean = fileOf(entry).let { it.delete() || !it.exists() }

    private fun readLegacy(entry: VaultEntry): ByteArray {
        val bytes = fileOf(entry).readBytes()
        if (bytes.size <= 12) throw VaultDamagedException("Vault file is too short")
        return cipherOrIoError {
            codec.decrypt(VaultPayload(bytes.copyOfRange(0, 12), bytes.copyOfRange(12, bytes.size)), key)
        }
    }

    private fun fileId(entry: VaultEntry): UUID =
        try {
            UUID.fromString(entry.fileName)
        } catch (error: IllegalArgumentException) {
            throw VaultDamagedException("Vault file name is not a file id", error)
        }

    /** Makes the names in [folder] durable: syncing a file does not cover its directory entry. */
    private fun syncDirectory(folder: File) =
        FileChannel.open(folder.toPath(), StandardOpenOption.READ).use { it.force(true) }

    private fun fileOf(entry: VaultEntry) = File(directory, entry.fileName)

    private companion object {
        const val TempSuffix = ".tmp"

        // Shared by all instances: a recreated activity opens a new store while an import may still be running.
        val activeTemps: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
