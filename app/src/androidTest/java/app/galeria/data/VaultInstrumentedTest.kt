package app.galeria.data

import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VaultInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val resolver = context.contentResolver
    private val created = mutableListOf<Uri>()
    private val testVault = InstrumentedVault()

    @After
    fun cleanUp() {
        created.forEach { resolver.delete(it, null, null) }
        testVault.delete()
    }

    @Test
    fun encryptsAndRestoresOriginalBytes() {
        val clear = SyntheticMedia.jpegBytes()
        val (source, item) = SyntheticMedia.importImage(resolver, clear)
        created += source
        val vault = testVault.vault
        var entry: VaultEntry? = null

        try {
            val imported = vault.importItem(item)
            entry = imported
            val encryptedFile = File(testVault.context.filesDir, "vault2/${imported.fileName}")
            val encrypted = encryptedFile.readBytes()
            assertEquals(clear.size + 456, encrypted.size)
            assertFalse(encrypted.copyOfRange(440, 440 + clear.size).contentEquals(clear))
            assertContentEquals(clear, vault.openStream(imported, testVault.session).use { it.readBytes() })
            assertEquals(imported.fileName, vault.entries(testVault.session).single().fileName)

            val restored = vault.restore(imported, testVault.session)
            created += restored
            entry = null
            assertContentEquals(clear, resolver.openInputStream(restored)!!.use { it.readBytes() })
            assertTrue(vault.entries(testVault.session).isEmpty())
            assertFalse(encryptedFile.exists())
        } finally {
            entry?.let(vault::rollback)
        }
    }

    /** With a real key of the old vault, in the Android Keystore, and files written as the old versions did. */
    @Test
    fun migratesFilesOfTheOldKeystoreKey() {
        val oldKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(OLD_KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generateKey()
        }
        val android = AndroidVaultKeystore(OLD_KEY)
        try {
            val software = testVault.keystore
            val keystore = object : VaultKeystore by software {
                override fun oldKey() = android.oldKey()
                override fun deleteOldKey() = android.deleteOldKey()
            }
            val vault = PrivateVault(testVault.context, keystore)
            val clear = Random.nextBytes(1024 * 1024 + 9)
            val folder = File(testVault.context.filesDir, "vault").apply { mkdirs() }
            val entries = listOf(VaultFormat.Legacy, VaultFormat.Chunked).map { format ->
                val id = UUID.randomUUID()
                File(folder, "$id").outputStream().use { output ->
                    if (format == VaultFormat.Chunked) {
                        VaultCodec().encrypt(clear.inputStream(), output, oldKey, id)
                    } else {
                        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, oldKey) }
                        output.write(cipher.iv + cipher.doFinal(clear))
                    }
                }
                VaultEntry(MediaItem(1, "content://media/$id", "$id.jpg", "image/jpeg", 1L), "$id", 1L, format)
            }
            assertTrue(VaultIndexStore(testVault.context).replace(entries))
            assertContentEquals(clear, vault.openStream(entries[1], null).use { it.readBytes() })

            val result = vault.migrate(testVault.session, { true })

            assertTrue(result.finished)
            assertEquals(0, result.kept)
            assertTrue(vault.entries(testVault.session).all { it.format == VaultFormat.Sealed })
            assertTrue(folder.list()!!.isEmpty())
            assertNull(android.oldKey())
            for (entry in vault.entries(testVault.session)) {
                assertContentEquals(clear, vault.openStream(entry, testVault.session).use { it.readBytes() })
            }
        } finally {
            android.deleteOldKey()
        }
    }

    private companion object {
        /** Not the name of a real vault. */
        const val OLD_KEY = "instrumented_test_only_old_vault"
    }
}
