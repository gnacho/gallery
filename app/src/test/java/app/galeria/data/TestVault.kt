package app.galeria.data

import android.content.Context
import java.io.File
import java.io.InputStream
import java.util.UUID
import org.robolectric.RuntimeEnvironment

/** A vault that is already set up, with the same keys in every test, as creating them takes long. */
internal object TestVault {
    val keystore = SoftwareVaultKeystore()
    private val keys = VaultKeyring(RuntimeEnvironment.getApplication(), keystore).newVault()
    val code = requireNotNull(keys.code)
    val file = keys.file
    val session = file.open(SoftwareVaultKeystore.authenticate(keystore.decryptCipher(file.keyId)))

    fun open(context: Context, index: VaultIndexStore = VaultIndexStore(context), keystore: VaultKeystore = this.keystore): PrivateVault {
        install(context)
        return PrivateVault(
            context,
            VaultFileStore(context, keystore::oldKey),
            index,
            VaultKeyring(context, keystore),
            keystore,
            VaultIndexRecords(context),
        )
    }

    /** A keystore of its own for a test that changes it. */
    fun ownKeystore() = SoftwareVaultKeystore().apply { pairs += keystore.pairs }

    fun install(context: Context) {
        val folder = File(context.filesDir, "vault_keys").apply { mkdirs() }
        for (name in listOf("keys", "keys.bak")) File(folder, name).apply { if (!exists()) writeBytes(file.encoded()) }
    }

    /** Adds a file as the previous versions left it, first in the list. */
    fun addOld(context: Context, format: VaultFormat, stored: ByteArray, id: UUID = UUID.randomUUID()): VaultEntry {
        val item = MediaItem(id.leastSignificantBits, "content://media/old", "$id.jpg", "image/jpeg", 1L)
        val entry = VaultEntry(item, id.toString(), 7L, format)
        File(context.filesDir, "vault").apply { mkdirs() }.resolve(entry.fileName).writeBytes(stored)
        val index = VaultIndexStore(context)
        check(index.replace(listOf(entry) + index.load()))
        return entry
    }
}

internal fun VaultFileStore.write(item: MediaItem, source: InputStream) = write(item, source, TestVault.session.sealingKey)
internal fun VaultFileStore.openReader(entry: VaultEntry) = openReader(entry, TestVault.session)
internal fun VaultFileStore.openStream(entry: VaultEntry): InputStream = VaultInputStream(openReader(entry))
internal fun PrivateVault.openStream(entry: VaultEntry) = openStream(entry, TestVault.session)
internal fun PrivateVault.restore(entry: VaultEntry) = restore(entry, TestVault.session)
internal fun PrivateVault.entries() = entries(TestVault.session)
internal fun PrivateVault.orphans() = orphans(TestVault.session)
