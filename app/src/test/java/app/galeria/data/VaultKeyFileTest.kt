package app.galeria.data

import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.spec.PKCS8EncodedKeySpec
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultKeyFileTest {
    private val file = TestVault.file
    private val bytes = file.encoded()
    private val headerSize = 28 + ByteBuffer.wrap(bytes).getInt(24)
    private val sealed = file.sealingKey.newFileKey()

    /** Reads the file from its documented layout, with nothing from VaultKeyFile. */
    @Test
    fun followsItsDocumentedLayout() {
        val fields = ByteBuffer.wrap(bytes)
        assertEquals(0x47564B46, fields.getInt())
        assertEquals(1, fields.getInt())
        assertEquals(file.vaultId, UUID(fields.getLong(), fields.getLong()))
        fields.position(headerSize)
        val header = bytes.copyOf(headerSize)

        assertEquals(1, fields.getInt())
        val device = ByteArray(fields.getInt()).also(fields::get)
        assertEquals(file.keyId, ByteBuffer.wrap(device).run { UUID(getLong(), getLong()) }.toString())
        val deviceKey = cipher().doFinal(device, 16, 384)
        val fromDevice = open(deviceKey, header + byteArrayOf(0, 0, 0, 1), device, 400)

        assertEquals(2, fields.getInt())
        val recovery = ByteArray(fields.getInt()).also(fields::get)
        val iterations = ByteBuffer.wrap(recovery).getInt(16)
        assertEquals(100_000, iterations)
        val codeKey = TestVault.code.key(recovery.copyOf(16), iterations).encoded
        val fromCode = open(codeKey, header + byteArrayOf(0, 0, 0, 2), recovery, 20)

        assertContentEquals(fromDevice, fromCode)
        KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(fromDevice))
        assertEquals(32, fields.remaining())
        assertContentEquals(sha256(bytes.copyOf(bytes.size - 32)), bytes.copyOfRange(bytes.size - 32, bytes.size))
    }

    @Test
    fun opensWithEitherLockAfterBeingStored() {
        val stored = VaultKeyFile.parse(bytes)

        assertContentEquals(bytes, stored.encoded())
        for (session in listOf(stored.open(cipher()), stored.open(TestVault.code))) {
            assertContentEquals(sealed.key.encoded, session.fileKey(sealed.wrapped).encoded)
        }
        assertFailsWith<VaultWrongCodeException> { stored.open(VaultRecoveryCode.random()) }
    }

    @Test
    fun damageIsNoticedAnywhere() {
        for (index in bytes.indices step 7) {
            assertFailsWith<VaultDamagedException>("byte $index") { VaultKeyFile.parse(bytes.flip(index)) }
        }
        for (size in listOf(0, 31, 32, 33, 60, headerSize, bytes.size - 1)) {
            assertFailsWith<VaultDamagedException>("$size bytes") { VaultKeyFile.parse(bytes.copyOf(size)) }
        }
        // Well signed, but not what this version writes.
        val device = headerSize + 8
        val recovery = ByteBuffer.wrap(bytes).getInt(headerSize + 4) + device
        val content = bytes.copyOf(bytes.size - 32)
        val changes = mapOf(
            "magic" to content.flip(0),
            "version" to content.flip(7),
            "key length" to content.flip(24),
            "device type" to content.flip(headerSize + 3),
            "device length" to content.flip(headerSize + 4),
            "recovery type" to content.flip(recovery + 3),
            "no recovery record" to content.copyOf(recovery),
            "extra content" to content + 0,
        )
        for ((name, change) in changes) {
            assertFailsWith<VaultDamagedException>(name) { VaultKeyFile.parse(change + sha256(change)) }
        }
    }

    /** The digest at the end is no protection against a deliberate change, so everything else has to be. */
    @Test
    fun forgedFilesDoNotOpen() {
        val content = bytes.copyOf(bytes.size - 32)
        val device = headerSize + 8
        val recovery = ByteBuffer.wrap(bytes).getInt(headerSize + 4) + device + 8
        fun forged(index: Int) = content.flip(index).let { VaultKeyFile.parse(it + sha256(it)) }

        // The vault id, which only the additional data protects, and then each field of each record.
        for (index in listOf(8, device, device + 400, device + 412, recovery - 9)) {
            assertFailsWith<Exception>("byte $index") { forged(index).open(cipher()) }
        }
        for (index in listOf(8, recovery, recovery + 19, recovery + 20, recovery + 32, content.size - 1)) {
            assertFailsWith<VaultWrongCodeException>("byte $index") { forged(index).open(TestVault.code) }
        }
    }

    @Test
    fun eachLockIsReplacedWithoutTheOther() {
        val otherId = UUID.randomUUID().toString()
        val keystore = TestVault.ownKeystore()
        val moved = file.withDevice(TestVault.session, otherId, keystore.create(otherId))
        val newCode = VaultRecoveryCode.random()
        val recoded = file.withRecovery(TestVault.session, newCode)

        assertEquals(otherId, moved.keyId)
        assertEquals(file.vaultId, moved.vaultId)
        for (session in listOf(
            moved.open(SoftwareVaultKeystore.authenticate(keystore.decryptCipher(otherId))),
            moved.open(TestVault.code),
            recoded.open(cipher()),
            recoded.open(newCode),
        )) {
            assertContentEquals(sealed.key.encoded, session.fileKey(sealed.wrapped).encoded)
        }
        assertFailsWith<VaultWrongCodeException> { recoded.open(TestVault.code) }
    }

    /** With another public key, new files would be written for whoever has its private half. */
    @Test
    fun anotherPublicKeyOpensNothing() {
        val other = VaultKeyFile.create(file.keyId, TestVault.keystore.pairs.getValue(file.keyId).public, TestVault.code).encoded()
        assertEquals(headerSize, 28 + ByteBuffer.wrap(other).getInt(24))
        val content = bytes.copyOf(28) + other.copyOfRange(28, headerSize) + bytes.copyOfRange(headerSize, bytes.size - 32)
        val replaced = VaultKeyFile.parse(content + sha256(content))

        assertFailsWith<VaultDamagedException> { replaced.open(cipher()) }
        assertFailsWith<VaultWrongCodeException> { replaced.open(TestVault.code) }
    }

    @Test
    fun nothingRandomIsUsedTwice() {
        val public = TestVault.keystore.pairs.getValue(file.keyId).public
        val written = List(2) { file.withDevice(TestVault.session, file.keyId, public).withRecovery(TestVault.session, TestVault.code) }
        val parts = written.map { it.encoded() }.map { stored ->
            val device = headerSize + 8
            val recovery = ByteBuffer.wrap(stored).getInt(headerSize + 4) + device + 8
            mapOf(
                "key of the device record" to cipher().doFinal(stored, device + 16, 384),
                "IV of the device record" to stored.copyOfRange(device + 400, device + 412),
                "salt" to stored.copyOfRange(recovery, recovery + 16),
                "IV of the recovery record" to stored.copyOfRange(recovery + 20, recovery + 32),
            )
        }

        for ((name, first) in parts[0]) {
            assertFalse(first.contentEquals(parts[1].getValue(name)), name)
            assertFalse(first.all { it == 0.toByte() }, name)
        }
    }

    @Test
    fun holdsNoKeyInClear() {
        val text = String(bytes, Charsets.ISO_8859_1)
        val code = TestVault.code.grouped()

        assertFalse(code in text)
        assertFalse(code.replace("-", "") in text)
        // The start of every PKCS #8 RSA private key of this size, after its lengths.
        assertFalse(String(byteArrayOf(0x02, 0x01, 0x00, 0x30, 0x0D, 0x06, 0x09), Charsets.ISO_8859_1) in text)
    }

    private fun cipher() = SoftwareVaultKeystore.authenticate(TestVault.keystore.decryptCipher(file.keyId))

    private fun open(key: ByteArray, aad: ByteArray, record: ByteArray, iv: Int) =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, record, iv, 12))
            updateAAD(aad + record.copyOf(iv))
            doFinal(record, iv + 12, record.size - iv - 12)
        }

    private fun sha256(content: ByteArray) = MessageDigest.getInstance("SHA-256").digest(content)

    private fun ByteArray.flip(index: Int) = copyOf().also { it[index] = (it[index].toInt() xor 1).toByte() }
}
