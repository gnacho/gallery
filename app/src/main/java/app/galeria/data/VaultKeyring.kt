package app.galeria.data

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.GeneralSecurityException
import java.security.PublicKey
import java.util.UUID
import javax.crypto.Cipher

/** The user authenticated too late, when the Keystore had already dropped the operation. Asking again is enough. */
class VaultPromptExpiredException(cause: Throwable) : GeneralSecurityException("The prompt has expired", cause)

/** The keys on disk are not those that the new ones were made to replace: another screen has changed them since. */
class VaultKeysChangedException : IOException("The vault keys have changed")

/** Writing the keys failed so late that either the new ones or the previous ones may be what is left. */
class VaultSaveUnsureException(cause: Throwable) : IOException("The vault keys may or may not be saved", cause)

/** Which keys are on disk. Both are null if there are none, or none that can be read. */
internal data class VaultKeysOnDisk(val vaultId: UUID?, val keyId: String?, val damaged: Boolean = false)

/**
 * Keys that no file holds yet. They are written only when the user authenticates with the new pair, so a
 * vault never depends on a pair that has not been seen to work. If the process dies before that, nothing
 * has changed on disk.
 */
class VaultNewKeys internal constructor(
    internal val file: VaultKeyFile,
    /** The code to show, or null if the vault keeps the one it had. */
    val code: VaultRecoveryCode?,
    /** What was on disk when they were made, which is all that they may replace. */
    internal val madeAgainst: VaultKeysOnDisk,
)

/**
 * The key file of the vault, `vault_keys/keys`, and its copy `keys.bak`. `keys` decides: the copy is only read
 * when `keys` is missing or cannot be read, and is brought up to date the next time both are read.
 */
class VaultKeyring(context: Context, private val keystore: VaultKeystore) {
    private val directory = File(context.filesDir, "vault_keys")
    private val main = File(directory, "keys")
    private val copy = File(directory, "keys.bak")

    /** Null if there is no key file. Throws [VaultDamagedException] if there is but no copy of it is good. */
    fun load(): VaultKeyFile? = synchronized(Lock) {
        val found = listOf(main, copy).associateWith { file ->
            runCatching { if (file.exists()) file.readBytes().let { it to VaultKeyFile.parse(it) } else null }
        }
        val good = found.values.firstNotNullOfOrNull { it.getOrNull() }
        if (good == null) {
            val failures = found.values.mapNotNull { it.exceptionOrNull() }
            // Only when both are known to be damaged is there nothing to wait for.
            (failures.find { it !is VaultDamagedException } ?: failures.firstOrNull())?.let { throw it }
            return@synchronized null
        }
        val (bytes, file) = good
        try {
            for ((other, content) in found) {
                // One that only failed to be read may be fine, and newer than this one.
                val unknown = content.exceptionOrNull().let { it != null && it !is VaultDamagedException }
                if (!unknown && !bytes.contentEquals(content.getOrNull()?.first)) write(other, bytes)
            }
        } catch (_: IOException) {
            // The good one is enough for now, and the next load tries again.
        }
        file
    }

    /** A cipher for the user to authenticate. Throws [VaultKeyLostException]. */
    fun cipher(file: VaultKeyFile): Cipher = keystore.decryptCipher(file.keyId)

    fun release(cipher: Cipher) = keystore.release(cipher)

    /** Opens the vault with a [cipher] that the user has authenticated. Throws [VaultPromptExpiredException]. */
    fun open(cipher: Cipher): VaultSession = open(load() ?: throw IOException("The vault keys are missing"), cipher)

    /** Whether the pair of [file] still works. Asks the user for nothing. */
    fun isAlive(file: VaultKeyFile): Boolean {
        val cipher = try {
            cipher(file)
        } catch (_: VaultKeyLostException) {
            return false
        }
        release(cipher)
        return true
    }

    /** Keys for a vault that starts empty. */
    fun newVault(): VaultNewKeys {
        val code = VaultRecoveryCode.random()
        val before = synchronized(Lock) { onDisk() }
        return withNewPair { keyId, publicKey -> VaultNewKeys(VaultKeyFile.create(keyId, publicKey, code), code, before) }
    }

    /** The vault of [file] for a new pair. Throws [VaultWrongCodeException] before it creates anything. */
    fun recover(file: VaultKeyFile, code: VaultRecoveryCode): VaultNewKeys {
        val session = file.open(code)
        return withNewPair { keyId, publicKey -> VaultNewKeys(file.withDevice(session, keyId, publicKey), null, file.onDisk()) }
    }

    /**
     * Another recovery code for an open vault. The old one works until [replaceCode]. Throws
     * [VaultKeysChangedException] if the vault on disk is not that of [session] any more.
     */
    fun newCode(session: VaultSession, code: VaultRecoveryCode = VaultRecoveryCode.random()): VaultNewKeys {
        val current = current(session.sealingKey.vaultId)
        return VaultNewKeys(current.withRecovery(session, code), code, current.onDisk())
    }

    /**
     * From here on only the new code opens the vault. If it throws, only the previous one does, except with
     * [VaultSaveUnsureException].
     */
    fun replaceCode(keys: VaultNewKeys) = synchronized(Lock) {
        // The pair could have been replaced since the code was made.
        if (onDisk() != keys.madeAgainst) throw VaultKeysChangedException()
        save(keys.file)
    }

    /** Opens the vault that new [keys] describe and, as that proves that they work, writes them. Throws as [open]. */
    fun commit(keys: VaultNewKeys, cipher: Cipher): VaultSession {
        val session = open(keys.file, cipher)
        synchronized(Lock) {
            // They may be there already, from an attempt that could not tell.
            if (onDisk().let { it != keys.madeAgainst && it != keys.file.onDisk() }) throw VaultKeysChangedException()
            archiveOtherVault(keys.file.vaultId)
            save(keys.file)
        }
        // The new keys are in place. What this leaves behind is only clutter.
        runCatching { deleteUnusedPairs() }
        return session
    }

    /** Forgets [keys], unless they were written after all. */
    fun discard(keys: VaultNewKeys) = synchronized(Lock) {
        // Both are looked at, and must be readable: the copy may be behind.
        load()
        val used = listOf(main, copy).filter { it.exists() }.map { VaultKeyFile.parse(it.readBytes()).keyId }
        if (keys.file.keyId !in used) keystore.delete(keys.file.keyId)
    }

    private fun open(file: VaultKeyFile, cipher: Cipher): VaultSession =
        try {
            file.open(cipher)
        } catch (error: Exception) {
            throw if (keystore.isOperationGone(error)) VaultPromptExpiredException(error) else error
        }

    private fun current(vaultId: UUID): VaultKeyFile =
        load()?.takeIf { it.vaultId == vaultId } ?: throw VaultKeysChangedException()

    private fun onDisk(): VaultKeysOnDisk = try {
        load()?.onDisk() ?: VaultKeysOnDisk(null, null)
    } catch (_: VaultDamagedException) {
        VaultKeysOnDisk(null, null, damaged = true)
    }

    private fun VaultKeyFile.onDisk() = VaultKeysOnDisk(vaultId, keyId)

    private fun <T> withNewPair(use: (String, PublicKey) -> T): T {
        val keyId = UUID.randomUUID().toString()
        return try {
            use(keyId, keystore.create(keyId))
        } catch (error: Throwable) {
            runCatching { keystore.delete(keyId) }
            throw error
        }
    }

    /**
     * [file] is saved once `keys` has it. A copy that cannot be written now is brought up to date by [load].
     * Throws [VaultSaveUnsureException] unless a failure has certainly left `keys` as it was.
     */
    private fun save(file: VaultKeyFile) {
        val bytes = file.encoded()
        fun content() = runCatching { if (main.exists()) main.readBytes().toList() else null }
        val before = content()
        try {
            write(main, bytes)
        } catch (error: IOException) {
            // It can come after the rename, when the new content is there but a power loss may still undo it.
            val untouched = before.isSuccess && before == content() && before.getOrNull() != bytes.toList()
            throw if (untouched) error else VaultSaveUnsureException(error)
        }
        runCatching { write(copy, bytes) }
    }

    /** Whatever the user gives up when starting a new vault, its keys stay: the old recovery code still opens them. */
    private fun archiveOtherVault(vaultId: UUID) {
        // Both may be of the same vault, and `keys` goes last because the copy may be behind.
        for (file in listOf(copy, main).filter { it.exists() }) {
            val bytes = file.readBytes()
            val id = runCatching { VaultKeyFile.parse(bytes).vaultId }.getOrNull()
            if (id != vaultId) write(File(directory, ArchivePrefix + (id ?: UUID.nameUUIDFromBytes(bytes))), bytes)
        }
    }

    /** Pairs replaced by a recovery, or created by a setup that never finished. */
    private fun deleteUnusedPairs() = synchronized(Lock) {
        val files = directory.listFiles { file -> !file.name.endsWith(TempSuffix) }.orEmpty()
        // A damaged file may name any of them, so then none is deleted, not even once it is archived. Deleting a
        // key cannot be undone, and nothing depends on this: an unused pair only takes up room.
        check(files.isNotEmpty()) { "Unable to list the key files" }
        val used = files.map { VaultKeyFile.parse(it.readBytes()).keyId }.toSet()
        (keystore.keyIds() - used).forEach(keystore::delete)
    }

    /** The file has its old content or the new one, whatever happens. */
    private fun write(target: File, bytes: ByteArray) {
        if (!directory.mkdirs() && !directory.isDirectory) throw IOException("Unable to create the key directory")
        syncDirectory(directory.parentFile!!)
        val temp = File(directory, target.name + TempSuffix)
        FileOutputStream(temp).use {
            it.write(bytes)
            it.fd.sync()
        }
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        syncDirectory(directory)
    }

    private companion object {
        const val TempSuffix = ".tmp"
        const val ArchivePrefix = "old-"

        // Shared by all instances: they write the same files.
        val Lock = Any()
    }
}

/** Makes the names in [folder] durable: syncing a file does not cover its directory entry. */
internal fun syncDirectory(folder: File) =
    FileChannel.open(folder.toPath(), StandardOpenOption.READ).use { it.force(true) }
