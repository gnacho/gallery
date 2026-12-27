package app.galeria.data

import android.security.KeyStoreException
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.UnrecoverableKeyException
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/** The key that opens the vault is gone for good, as when the screen lock is removed. */
class VaultKeyLostException(cause: Throwable? = null) : GeneralSecurityException("The vault key is gone", cause)

/**
 * The key pairs whose private half only works after the user authenticates, once per use, and the one key
 * of the old vault, which asks for nothing. Every call can take a while, so none belongs on the main thread.
 */
interface VaultKeystore {
    /** Creates the pair named [keyId] and returns its public half. Fails without a secure lock screen. */
    fun create(keyId: String): PublicKey

    /**
     * A cipher ready to decrypt one value, which it refuses to do until the user authenticates it. It holds
     * one of the few operations the Keystore allows: use it or pass it to [release].
     * Throws [VaultKeyLostException] if the pair is gone or no longer valid.
     */
    fun decryptCipher(keyId: String): Cipher

    /**
     * Ends the operation of a [cipher] that will not be used, and with it any authentication it got. Harmless if
     * the operation has already ended.
     */
    fun release(cipher: Cipher)

    /** Whether using a cipher failed with [error] only because the Keystore had ended its operation to make room. */
    fun isOperationGone(error: Exception): Boolean

    fun delete(keyId: String)

    /** Every pair, whether or not a key file still names it. */
    fun keyIds(): Set<String>

    /** The key of the files from before the pairs, or null if there is none. Never creates it. */
    fun oldKey(): SecretKey?

    fun deleteOldKey()

    companion object {
        const val TRANSFORMATION = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"

        /** Always passed explicitly: providers do not agree on the MGF1 digest, and Keystore defaults to SHA-1. */
        val OAEP = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)

        /** Encrypts [value] for the pair. Needs no authentication. */
        fun wrap(publicKey: PublicKey, value: ByteArray): ByteArray =
            Cipher.getInstance(TRANSFORMATION).run {
                init(Cipher.ENCRYPT_MODE, publicKey, OAEP)
                doFinal(value)
            }
    }
}

/** Tests pass another [name], so that they can never reach the keys of a real vault. */
class AndroidVaultKeystore(private val name: String = "galeria_private_vault") : VaultKeystore {
    override fun create(keyId: String): PublicKey {
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, PROVIDER)
        generator.initialize(
            KeyGenParameterSpec.Builder(alias(keyId), KeyProperties.PURPOSE_DECRYPT)
                .setKeySize(3072)
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(
                    0,
                    KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
                )
                .setInvalidatedByBiometricEnrollment(false)
                .build(),
        )
        // Rebuilt from its encoding so that wrapping runs outside the Keystore.
        val encoded = generator.generateKeyPair().public.encoded
        return KeyFactory.getInstance(KeyProperties.KEY_ALGORITHM_RSA).generatePublic(X509EncodedKeySpec(encoded))
    }

    override fun decryptCipher(keyId: String): Cipher {
        try {
            val key = keyStore().getKey(alias(keyId), null) as? PrivateKey ?: throw VaultKeyLostException()
            return Cipher.getInstance(VaultKeystore.TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key, VaultKeystore.OAEP)
            }
        } catch (error: KeyPermanentlyInvalidatedException) {
            throw VaultKeyLostException(error)
        } catch (error: UnrecoverableKeyException) {
            // The Keystore turns an invalidated key into this one without a cause, and passing failures into
            // this one with their cause.
            throw if (error.cause == null) VaultKeyLostException(error) else error
        }
    }

    /**
     * Cipher has no method for this, and preparing it again is not one: it takes a new implementation and leaves
     * the operation of the old one open until that is collected. Finishing does it, as the Keystore drops the
     * operation whether or not that works. Here it never works: there is nothing to decrypt.
     */
    override fun release(cipher: Cipher) {
        runCatching { cipher.doFinal() }
    }

    override fun isOperationGone(error: Exception): Boolean =
        generateSequence<Throwable>(error) { it.cause }.filterIsInstance<KeyStoreException>()
            .any { it.numericErrorCode == KeyStoreException.ERROR_KEY_OPERATION_EXPIRED }

    override fun delete(keyId: String) = keyStore().deleteEntry(alias(keyId))

    override fun keyIds(): Set<String> =
        keyStore().aliases().asSequence().filter { it.startsWith(alias("")) }.map { it.removePrefix(alias("")) }.toSet()

    override fun oldKey(): SecretKey? = keyStore().getKey(name, null) as? SecretKey

    override fun deleteOldKey() = keyStore().run { if (containsAlias(name)) deleteEntry(name) }

    private fun alias(keyId: String) = "${name}_$keyId"

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
    }
}
