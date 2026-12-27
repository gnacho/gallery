package app.galeria.data

import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * 128 random bits the user writes down, plus 12 bits that tell a typing mistake from a wrong code. Shown as
 * 28 characters of Crockford's base 32, which has no I, L, O or U.
 *
 * It exists only in memory: never store it, log it or put it in saved state.
 */
class VaultRecoveryCode private constructor(private val characters: String) {
    /** In groups of four, for reading and copying by hand. */
    fun grouped(): String = characters.chunked(4).joinToString("-")

    /**
     * PBKDF2-HMAC-SHA256, the standard derivation the platform provides. The code already has the full
     * strength of a 128-bit key, so guessing it is hopeless even with one iteration; they are only a margin.
     */
    internal fun key(salt: ByteArray, iterations: Int): SecretKey {
        val spec = PBEKeySpec(characters.toCharArray(), salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        private const val Alphabet = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
        private const val Length = 28
        private const val SecretBytes = 16
        private const val CheckBits = 12

        fun random(): VaultRecoveryCode = of(ByteArray(SecretBytes).also(SecureRandom()::nextBytes))

        /** Null if [text] is not a code, which is almost certainly a typing mistake. */
        fun parse(text: String): VaultRecoveryCode? {
            val characters = text.uppercase().filterNot { it == '-' || it.isWhitespace() }
                .map { if (it == 'O') '0' else if (it == 'I' || it == 'L') '1' else it }
            if (characters.size != Length || characters.any { it !in Alphabet }) return null
            val value = characters.fold(BigInteger.ZERO) { sum, next ->
                sum.shiftLeft(5).or(BigInteger.valueOf(Alphabet.indexOf(next).toLong()))
            }
            val bytes = value.shiftRight(CheckBits).toByteArray()
            // BigInteger adds a sign byte or drops leading zeros.
            val secret = ByteArray(SecretBytes) { bytes.getOrElse(bytes.size - SecretBytes + it) { 0 } }
            return of(secret).takeIf { it.characters == characters.joinToString("") }
        }

        internal fun of(secret: ByteArray): VaultRecoveryCode {
            val digest = MessageDigest.getInstance("SHA-256").digest(secret)
            val check = (digest[0].toLong() and 0xFF shl 4) or (digest[1].toLong() and 0xFF shr 4)
            val value = BigInteger(1, secret).shiftLeft(CheckBits).or(BigInteger.valueOf(check))
            return VaultRecoveryCode(
                String(CharArray(Length) { Alphabet[value.shiftRight(5 * (Length - 1 - it)).toInt() and 31] }),
            )
        }
    }
}
