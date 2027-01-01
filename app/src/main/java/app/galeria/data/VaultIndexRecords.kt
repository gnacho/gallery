package app.galeria.data

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONException
import org.json.JSONObject

/** The entries of an open vault, and the records that cannot be read but must not hide the rest. */
class VaultListing(
    val entries: List<VaultEntry>,
    val orphans: List<VaultOrphan>,
    /** False when a record of this vault could not be read, so nothing may assume every entry is known. */
    val complete: Boolean,
)

/** A record that can be deleted but not listed: of an earlier vault, or damaged. */
data class VaultOrphan(val fileName: String, val earlierVault: Boolean)

/**
 * The sealed index: one record per entry, in `vault_index/`, named after the entry's file name. Reading a
 * record needs the session, but knowing one is there, or that it belongs to an earlier vault, does not.
 */
class VaultIndexRecords(
    private val context: Context,
    private val codec: VaultCodec = VaultCodec(),
) {
    private val directory = File(context.filesDir, "vault_index")

    @Volatile
    private var parentSynced = false

    /** Seals [entry] into the record named after it, replacing any previous record of that name. */
    fun write(entry: VaultEntry, target: VaultSealingKey) =
        writeRecord(vaultEntryToJson(entry).toString().encodeToByteArray(), entry.fileName, target, opaque = false)

    /** Seals an unparseable document verbatim, so its bytes survive and no plaintext stays behind. */
    fun writeOpaque(document: String, target: VaultSealingKey) {
        val body = JSONObject().put("damaged", true).put("document", document).toString().encodeToByteArray()
        writeRecord(body, UUID.randomUUID().toString(), target, opaque = true)
    }

    /** Lists the open vault. A record that fails transiently is skipped, never offered for deletion. */
    fun list(session: VaultSession): VaultListing {
        val entries = mutableListOf<VaultEntry>()
        val orphans = mutableListOf<VaultOrphan>()
        var complete = true
        for (file in records()) {
            val bytes = try {
                file.readBytes()
            } catch (_: IOException) {
                complete = false // Not damage, but the record was not read either.
                continue
            }
            val header = try {
                codec.recordHeader(bytes)
            } catch (_: VaultDamagedException) {
                orphans += VaultOrphan(file.name, earlierVault = false)
                complete = false
                continue
            }
            if (header.opaque) continue
            if (header.vaultId != session.sealingKey.vaultId) {
                orphans += VaultOrphan(file.name, earlierVault = true)
                continue
            }
            try {
                entries += session.indexEntry(bytes, file.name) { record, name -> decryptEntry(record, session, name) }
            } catch (_: VaultEarlierVaultException) {
                orphans += VaultOrphan(file.name, earlierVault = true)
            } catch (_: VaultDamagedException) {
                orphans += VaultOrphan(file.name, earlierVault = false)
                complete = false
            } catch (_: IOException) {
                // A transient failure, as a busy Keystore: the record is neither listed nor deletable now.
                complete = false
            }
        }
        return VaultListing(entries, orphans, complete)
    }

    /** The record named [fileName], if it can be read; null if it is not there. Throws as [list] on failure. */
    fun read(fileName: String, session: VaultSession): VaultEntry? {
        val file = File(directory, fileName)
        if (!file.exists()) return null
        val bytes = file.readBytes()
        return session.indexEntry(bytes, fileName) { record, name -> decryptEntry(record, session, name) }
    }

    /** A record that authenticates but holds invalid JSON counts as damaged, so it never breaks the listing. */
    private fun decryptEntry(record: ByteArray, session: VaultSession, fileName: String): VaultEntry {
        val body = codec.openRecord(record, session, fileName)
        return try {
            parseVaultEntry(JSONObject(String(body)))
        } catch (error: JSONException) {
            throw VaultDamagedException("Vault index record is not an entry", error)
        }
    }

    /** Whether a record named [fileName] is on disk. No session, and no decryption. */
    fun byName(fileName: String): Boolean = File(directory, fileName).exists()

    fun hasRecords(): Boolean = directory.exists() && directory.list().orEmpty().isNotEmpty()

    fun delete(fileName: String): Boolean = File(directory, fileName).let { it.delete() || !it.exists() }

    /** An interrupted write leaves a temporary record whose entry is still wherever it was before. */
    fun recoverTemps() {
        files().forEach { file ->
            if (file.name.endsWith(TempSuffix) && file.path !in activeTemps) file.delete()
        }
    }

    private fun files(): List<File> =
        directory.listFiles { file -> file.name != "." && file.name != ".." }.orEmpty().toList()

    /** The records, without the temporary files an interrupted write left behind. */
    private fun records(): List<File> = files().filterNot { it.name.endsWith(TempSuffix) }

    private fun writeRecord(body: ByteArray, fileName: String, target: VaultSealingKey, opaque: Boolean) {
        // mkdirs() also returns false when another import has just created it.
        if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Unable to create the vault index directory")
        if (!parentSynced) {
            syncDirectory(directory.parentFile!!)
            parentSynced = true
        }
        val temp = File(directory, fileName + TempSuffix)
        val final = File(directory, fileName)
        // A record that already exists is being replaced: on a sync failure it must never be deleted, as the
        // rename has already put the only copy under its final name.
        val existedBefore = final.exists()
        activeTemps += temp.path
        try {
            FileOutputStream(temp).use { output ->
                codec.sealRecord(body, output, target, fileName, opaque)
                output.flush()
                output.fd.sync()
            }
            Files.move(temp.toPath(), final.toPath(), StandardCopyOption.ATOMIC_MOVE)
            try {
                syncDirectory(directory)
            } catch (error: Throwable) {
                if (!existedBefore) final.delete()
                throw error
            }
        } finally {
            temp.delete()
            activeTemps -= temp.path
        }
    }

    internal companion object {
        const val TempSuffix = ".tmp"

        // Shared by all instances: a recreated activity opens a new store while a write may still be running.
        val activeTemps: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
