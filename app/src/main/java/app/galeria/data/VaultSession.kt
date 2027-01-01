package app.galeria.data

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.PublicKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

// Both sides are software here, so unlike in the Keystore SHA-256 can be used throughout.
private val FileKeyOaep = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)

/** The key of one file, also encrypted for its vault. */
internal class VaultFileKey(val key: SecretKey, val wrapped: ByteArray)

/** All it takes to add files to a vault, and not enough to read any. */
class VaultSealingKey(val vaultId: UUID, private val publicKey: PublicKey) {
    internal fun newFileKey(): VaultFileKey {
        val secret = randomKey()
        val cipher = Cipher.getInstance(VaultKeystore.TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, publicKey, FileKeyOaep)
        return VaultFileKey(SecretKeySpec(secret, "AES"), cipher.doFinal(secret)).also { secret.fill(0) }
    }
}

/**
 * An open vault. Whoever holds it can read every file, so it is dropped when the vault locks. Java offers no
 * way to erase a private key from memory: once dropped, it goes when it is collected.
 */
class VaultSession internal constructor(val sealingKey: VaultSealingKey, encodedPrivateKey: ByteArray) {
    private val privateKey: PrivateKey =
        KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(encodedPrivateKey))

    // Decrypted index entries, keyed by the bytes of their record. Listing runs after every change, and from
    // several IO threads, so this must be safe to share. The cache dies with the session, as the entries do.
    private val indexCache = ConcurrentHashMap<ByteBuffer, VaultEntry>()

    /**
     * The entry of the record named [fileName], decrypting it once and then remembering it. A cached entry is
     * trusted only while the record that produced it is unchanged: a different one gets a different key.
     */
    internal fun indexEntry(recordBytes: ByteArray, fileName: String, decrypt: (ByteArray, String) -> VaultEntry): VaultEntry {
        val key = ByteBuffer.wrap(recordBytes)
        indexCache[key]?.let { cached ->
            if (cached.fileName != fileName) throw VaultDamagedException("Vault record belongs to another entry")
            return cached
        }
        val entry = decrypt(recordBytes, fileName)
        indexCache[key] = entry
        return entry
    }

    /** Not kept: it takes a few milliseconds, and each file is opened once and then read through its reader. */
    internal fun fileKey(wrapped: ByteArray): SecretKey {
        val cipher = Cipher.getInstance(VaultKeystore.TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, privateKey, FileKeyOaep)
        val secret = try {
            cipher.doFinal(wrapped)
        } catch (error: BadPaddingException) {
            throw VaultDamagedException("Vault file failed authentication", error)
        }
        return SecretKeySpec(secret, "AES").also { secret.fill(0) }
    }

    internal fun encryptPrivateKey(cipher: Cipher): ByteArray {
        val encoded = privateKey.encoded
        return cipher.doFinal(encoded).also { encoded.fill(0) }
    }
}
