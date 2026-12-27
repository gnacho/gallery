package app.galeria.data

import java.nio.BufferUnderflowException
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.interfaces.RSAPublicKey
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/*
 * Vault key file, version 1. Integers are big-endian.
 *
 * Header, 28 + p bytes, the same for the whole life of the vault:
 *   offset  size
 *        0     4  magic 47 56 4B 46 ("GVKF")
 *        4     4  version = 1
 *        8    16  vault id, most significant byte first
 *       24     4  p
 *       28     p  public key of the vault, X.509 SubjectPublicKeyInfo, RSA 3072
 *
 * Then two records, in this order. Each has 4 bytes with its type, 4 with the length n of its body, and the
 * body. Both hold the private key of the vault, encrypted under different keys.
 *
 * Type 1, the device record:
 *        0    16  id of the key pair in the Android Keystore
 *       16   384  random AES-256 key, RSA-OAEP under that pair
 *      400    12  IV
 *      412     m  private key (PKCS #8), AES-256-GCM under the random key, with its 16-byte tag
 *
 * Type 2, the recovery record:
 *        0    16  salt
 *       16     4  iterations of PBKDF2-HMAC-SHA256
 *       20    12  IV
 *       32     m  private key (PKCS #8), AES-256-GCM under the key derived from the code, with its tag
 *
 * The additional authenticated data of each record is the header, its type, and the body up to the IV.
 *
 * The last 32 bytes are the SHA-256 of all the previous ones. It only detects damage.
 */

/** Bytes of any value encrypted with RSA 3072. */
internal const val WrappedKeySize = 384

private const val Magic = 0x47564B46
private const val Version = 1
private const val DeviceRecord = 1
private const val RecoveryRecord = 2
private const val IvSize = 12
private const val DigestSize = 32
private const val DevicePrefix = 16 + WrappedKeySize
private const val RecoveryPrefix = 16 + 4
private const val Iterations = 100_000
private const val Transformation = "AES/GCM/NoPadding"

/** A recovery code that is well formed but is not the one of this vault. */
class VaultWrongCodeException : GeneralSecurityException("Not the recovery code of this vault")

/** What the vault needs to be written and, with one of its two locks open, read. Holds nothing secret in clear. */
class VaultKeyFile private constructor(
    private val header: ByteArray,
    val sealingKey: VaultSealingKey,
    /** Names the pair in the Android Keystore. A new one each time, so a lost pair is never written over. */
    val keyId: String,
    private val device: ByteArray,
    private val recovery: ByteArray,
) {
    val vaultId: UUID get() = sealingKey.vaultId

    /** Opens the vault with a [cipher] of the pair [keyId] that the user has authenticated. */
    fun open(cipher: Cipher): VaultSession {
        val secret = cipher.doFinal(device, 16, WrappedKeySize)
        try {
            return session(decrypt(DeviceRecord, device, DevicePrefix, SecretKeySpec(secret, "AES")))
        } finally {
            secret.fill(0)
        }
    }

    /** Opens the vault without the device. Throws [VaultWrongCodeException]. */
    fun open(code: VaultRecoveryCode): VaultSession {
        val prefix = ByteBuffer.wrap(recovery)
        val key = code.key(ByteArray(16).also(prefix::get), prefix.getInt())
        return try {
            session(decrypt(RecoveryRecord, recovery, RecoveryPrefix, key))
        } catch (_: VaultDamagedException) {
            // The checksum was right, so it is the code that does not match.
            throw VaultWrongCodeException()
        }
    }

    /** The same vault for another pair of the Keystore. The recovery code does not change. */
    fun withDevice(session: VaultSession, keyId: String, publicKey: PublicKey): VaultKeyFile =
        VaultKeyFile(header, sealingKey, keyId, deviceRecord(header, session, keyId, publicKey), recovery)

    /** The same vault with another recovery code. The previous one does not open the result. */
    fun withRecovery(session: VaultSession, code: VaultRecoveryCode): VaultKeyFile =
        VaultKeyFile(header, sealingKey, keyId, device, recoveryRecord(header, session, code))

    fun encoded(): ByteArray {
        val content = ByteBuffer.allocate(header.size + 16 + device.size + recovery.size)
            .put(header)
            .putInt(DeviceRecord).putInt(device.size).put(device)
            .putInt(RecoveryRecord).putInt(recovery.size).put(recovery)
            .array()
        return content + sha256(content)
    }

    private fun session(privateKey: ByteArray): VaultSession = try {
        VaultSession(sealingKey, privateKey)
    } finally {
        privateKey.fill(0)
    }

    private fun decrypt(type: Int, record: ByteArray, prefix: Int, key: SecretKey): ByteArray = cipherOrIoError {
        Cipher.getInstance(Transformation).run {
            init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, record, prefix, IvSize))
            updateAAD(recordAad(header, type, record.copyOf(prefix)))
            doFinal(record, prefix + IvSize, record.size - prefix - IvSize)
        }
    }

    companion object {
        /** A new vault that the pair [keyId] and [code] can open. */
        fun create(keyId: String, publicKey: PublicKey, code: VaultRecoveryCode): VaultKeyFile {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair()
            val id = UUID.randomUUID()
            val encoded = pair.public.encoded
            val header = ByteBuffer.allocate(28 + encoded.size)
                .putInt(Magic).putInt(Version)
                .putLong(id.mostSignificantBits).putLong(id.leastSignificantBits)
                .putInt(encoded.size).put(encoded)
                .array()
            val session = VaultSession(VaultSealingKey(id, pair.public), pair.private.encoded)
            return VaultKeyFile(
                header,
                session.sealingKey,
                keyId,
                deviceRecord(header, session, keyId, publicKey),
                recoveryRecord(header, session, code),
            )
        }

        /** Throws [VaultDamagedException] unless [bytes] are a whole key file. */
        fun parse(bytes: ByteArray): VaultKeyFile {
            if (bytes.size <= DigestSize) throw VaultDamagedException("Vault key file is too short")
            val content = bytes.copyOf(bytes.size - DigestSize)
            if (!sha256(content).contentEquals(bytes.copyOfRange(content.size, bytes.size))) {
                throw VaultDamagedException("Vault key file is damaged")
            }
            try {
                val fields = ByteBuffer.wrap(content)
                if (fields.getInt() != Magic) throw VaultDamagedException("Not a vault key file")
                if (fields.getInt() != Version) throw VaultDamagedException("Unsupported vault key file version")
                val id = UUID(fields.getLong(), fields.getLong())
                val encoded = fields.bytes(fields.getInt())
                val publicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(encoded))
                if ((publicKey as RSAPublicKey).modulus.bitLength() != WrappedKeySize * 8) {
                    throw VaultDamagedException("Unsupported vault key size")
                }
                val header = content.copyOf(fields.position())
                val device = fields.record(DeviceRecord, DevicePrefix)
                val recovery = fields.record(RecoveryRecord, RecoveryPrefix)
                if (fields.hasRemaining()) throw VaultDamagedException("Unknown content in the vault key file")
                val keyId = ByteBuffer.wrap(device).run { UUID(getLong(), getLong()) }.toString()
                return VaultKeyFile(header, VaultSealingKey(id, publicKey), keyId, device, recovery)
            } catch (error: BufferUnderflowException) {
                throw VaultDamagedException("Vault key file is too short", error)
            } catch (error: GeneralSecurityException) {
                throw VaultDamagedException("The public key of the vault is not valid", error)
            }
        }

        private fun ByteBuffer.bytes(size: Int): ByteArray {
            if (size !in 0..remaining()) throw VaultDamagedException("Wrong length in the vault key file")
            return ByteArray(size).also(::get)
        }

        private fun ByteBuffer.record(type: Int, prefix: Int): ByteArray {
            if (getInt() != type) throw VaultDamagedException("Unknown record in the vault key file")
            val body = bytes(getInt())
            if (body.size <= prefix + IvSize + 16) throw VaultDamagedException("Vault key record is too short")
            return body
        }

        private fun deviceRecord(header: ByteArray, session: VaultSession, keyId: String, publicKey: PublicKey): ByteArray {
            val secret = randomKey()
            try {
                val id = UUID.fromString(keyId)
                val prefix = ByteBuffer.allocate(DevicePrefix)
                    .putLong(id.mostSignificantBits).putLong(id.leastSignificantBits)
                    .put(VaultKeystore.wrap(publicKey, secret))
                    .array()
                return record(header, DeviceRecord, prefix, session, SecretKeySpec(secret, "AES"))
            } finally {
                secret.fill(0)
            }
        }

        private fun recoveryRecord(header: ByteArray, session: VaultSession, code: VaultRecoveryCode): ByteArray {
            val salt = ByteArray(16).also(SecureRandom()::nextBytes)
            val prefix = ByteBuffer.allocate(RecoveryPrefix).put(salt).putInt(Iterations).array()
            return record(header, RecoveryRecord, prefix, session, code.key(salt, Iterations))
        }

        private fun record(header: ByteArray, type: Int, prefix: ByteArray, session: VaultSession, key: SecretKey): ByteArray {
            val cipher = Cipher.getInstance(Transformation)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            check(cipher.iv.size == IvSize) { "Unexpected IV size ${cipher.iv.size}" }
            cipher.updateAAD(recordAad(header, type, prefix))
            return prefix + cipher.iv + session.encryptPrivateKey(cipher)
        }

        private fun recordAad(header: ByteArray, type: Int, prefix: ByteArray): ByteArray =
            ByteBuffer.allocate(header.size + 4 + prefix.size).put(header).putInt(type).put(prefix).array()

        private fun sha256(content: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(content)
    }
}

internal fun randomKey(): ByteArray = ByteArray(32).also(SecureRandom()::nextBytes)
