package app.galeria.data

import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class VaultRecoveryCodeTest {
    private val secret = ByteArray(16) { it.toByte() }

    /** Both expected values were calculated outside the app, with Python's hashlib. */
    @OptIn(ExperimentalStdlibApi::class)
    @Test
    fun followsItsDocumentedFormatAndDerivation() {
        val code = VaultRecoveryCode.of(secret)

        assertEquals("000G-40R4-0M30-E209-185G-R38E-1YZ4", code.grouped())
        assertEquals(
            "0b539324b1292448befe3b3cce4884b03e63bc5f36ea766ff56bdd5749733bce",
            code.key(ByteArray(16) { (100 + it).toByte() }, 100_000).encoded.toHexString(),
        )
    }

    @Test
    fun acceptsWhatPeopleType() {
        val expected = VaultRecoveryCode.of(secret).grouped()

        for (typed in listOf(
            "000G40R40M30E209185GR38E1YZ4",
            " 000g 40r4 0m30 e209 185g r38e 1yz4\n",
            "OOOg-4oR4-0M30-E2O9-I85G-R38E-lYZ4",
        )) {
            assertEquals(expected, assertNotNull(VaultRecoveryCode.parse(typed), typed).grouped())
        }
        for (first in listOf(0, 1, 0x7F, 0x80, 0xFF)) {
            val code = VaultRecoveryCode.of(ByteArray(16).also { it[0] = first.toByte() }).grouped()
            assertEquals(code, assertNotNull(VaultRecoveryCode.parse(code), code).grouped())
        }
    }

    @Test
    fun noticesTypingMistakes() {
        val typed = "000G40R40M30E209185GR38E1YZ4"

        for (wrong in listOf("", typed.dropLast(1), typed + "0", typed.replace('G', 'U'), typed.replace('G', '*'))) {
            assertNull(VaultRecoveryCode.parse(wrong), wrong)
        }
        // One wrong character passes the 12-bit check once in 4096 times.
        var missed = 0
        for (index in typed.indices) for (other in "0123456789ABCDEFGHJKMNPQRSTVWXYZ") {
            if (other != typed[index] && VaultRecoveryCode.parse(typed.replaceRange(index, index + 1, "$other")) != null) missed++
        }
        assertTrue(missed <= 3, "$missed mistakes of 868 went unnoticed")
    }

    @Test
    fun codesAreRandom() {
        assertEquals(50, List(50) { VaultRecoveryCode.random().grouped() }.toSet().size)
    }
}
