package app.galeria.data

import java.security.AlgorithmParameters
import java.security.InvalidAlgorithmParameterException
import java.security.Key
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Provider
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.AlgorithmParameterSpec
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.CipherSpi
import javax.crypto.IllegalBlockSizeException
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Software keys whose ciphers, as those of the real ones, decrypt only after [authenticate] gets that very
 * instance, and only once.
 *
 * They hold no operation of the system, so no test with them can tell whether a release really ends one, or
 * whether too many are open. Only VaultKeyInstrumentedTest can.
 */
internal class SoftwareVaultKeystore : VaultKeystore {
    val pairs = ConcurrentHashMap<String, KeyPair>()

    /** The key of the fixtures in the old formats: 00 01 02 .. 1f. */
    @Volatile
    var old: SecretKey? = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")

    /** False as without a secure lock screen. */
    @Volatile
    var canCreate = true

    /** The next ciphers fail as those whose operation the Keystore has ended. */
    @Volatile
    var dropsOperations = false

    /** The ciphers given and not released, whether or not they were used. */
    val unreleased: MutableSet<Cipher> = ConcurrentHashMap.newKeySet()

    override fun create(keyId: String): PublicKey {
        if (!canCreate) throw InvalidAlgorithmParameterException("Secure lock screen must be enabled")
        // Generating one takes long, and consecutive ones only have to be different.
        val pair = Pool[Next.getAndIncrement() % Pool.size]
        pairs[keyId] = pair
        return pair.public
    }

    override fun decryptCipher(keyId: String): Cipher {
        val pair = pairs[keyId] ?: throw VaultKeyLostException()
        val cipher = PromptCipher(PromptSpi(pair.private, dropsOperations), Cipher.getInstance(VaultKeystore.TRANSFORMATION).provider)
        cipher.init(Cipher.DECRYPT_MODE, pair.private)
        return cipher.also(unreleased::add)
    }

    /** Takes note, and makes the cipher useless. See the class comment for what this cannot check. */
    override fun release(cipher: Cipher) {
        (cipher as PromptCipher).prompt.ended = true
        unreleased -= cipher
    }

    override fun isOperationGone(error: Exception) = generateSequence<Throwable>(error) { it.cause }.any { it is Dropped }

    override fun delete(keyId: String) {
        pairs.remove(keyId)
    }

    override fun keyIds(): Set<String> = pairs.keys.toSet()

    override fun oldKey() = old

    override fun deleteOldKey() {
        old = null
    }

    private class Dropped : IllegalBlockSizeException()

    private class PromptCipher(val prompt: PromptSpi, provider: Provider) : Cipher(prompt, provider, VaultKeystore.TRANSFORMATION)

    private class PromptSpi(private val key: PrivateKey, private val dropped: Boolean) : CipherSpi() {
        @Volatile
        var authenticated = false

        @Volatile
        var ended = false

        /** As in the Keystore, an attempt that is refused is an attempt all the same. */
        private fun decrypt(input: ByteArray, offset: Int, length: Int): ByteArray {
            if (dropped) throw Dropped()
            if (ended) throw IllegalBlockSizeException("The cipher has already been used")
            ended = true
            if (!authenticated) throw IllegalBlockSizeException("The user has not authenticated this cipher")
            return Cipher.getInstance(VaultKeystore.TRANSFORMATION).run {
                init(Cipher.DECRYPT_MODE, key, VaultKeystore.OAEP)
                doFinal(input, offset, length)
            }
        }

        override fun engineSetMode(mode: String) = Unit
        override fun engineSetPadding(padding: String) = Unit
        override fun engineGetBlockSize() = 0
        override fun engineGetOutputSize(inputLength: Int) = 0
        override fun engineGetIV(): ByteArray? = null
        override fun engineGetParameters(): AlgorithmParameters? = null
        override fun engineInit(mode: Int, key: Key, random: SecureRandom?) = Unit
        override fun engineInit(mode: Int, key: Key, spec: AlgorithmParameterSpec?, random: SecureRandom?) = Unit
        override fun engineInit(mode: Int, key: Key, parameters: AlgorithmParameters?, random: SecureRandom?) = Unit
        override fun engineUpdate(input: ByteArray, offset: Int, length: Int) = throw UnsupportedOperationException()
        override fun engineUpdate(input: ByteArray, offset: Int, length: Int, output: ByteArray, outputOffset: Int) =
            throw UnsupportedOperationException()
        override fun engineDoFinal(input: ByteArray?, offset: Int, length: Int) = decrypt(input ?: ByteArray(0), offset, length)
        override fun engineDoFinal(input: ByteArray?, offset: Int, length: Int, output: ByteArray, outputOffset: Int): Int =
            engineDoFinal(input, offset, length).also { it.copyInto(output, outputOffset) }.size
    }

    companion object {
        /** What the system does to the cipher of a prompt when the user answers it. */
        fun authenticate(cipher: Cipher): Cipher = cipher.also {
            val prompt = (it as PromptCipher).prompt
            check(!prompt.authenticated) { "One prompt authenticates one cipher" }
            prompt.authenticated = true
        }

        private val Next = AtomicInteger()
        private val Pool = List(3) { KeyPairGenerator.getInstance("RSA").apply { initialize(3072) }.generateKeyPair() }
    }
}
