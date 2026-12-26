package app.galeria.data

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.IOException
import java.io.InputStream
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

class PrivateVault(
    private val context: Context,
    private val files: VaultFileStore,
    private val index: VaultIndexStore,
) {
    constructor(context: Context) : this(
        context,
        VaultFileStore(context, VaultKeys.getOrCreate()),
        VaultIndexStore(context),
    )

    private val resolver: ContentResolver = context.contentResolver

    init {
        files.recoverTemps(index::mentions)
    }

    fun entries(): List<VaultEntry> = index.load()

    fun importItem(item: MediaItem): VaultEntry {
        val entry = openSource(Uri.parse(item.uri)).use { files.write(item, it) }
        var saved = false
        try {
            saved = updateIndex { listOf(entry) + it }
        } finally {
            if (!saved) files.delete(entry)
        }
        if (!saved) throw IOException("Unable to save the vault index")
        return entry
    }

    /** Random access to the content, for both file formats. The caller closes it. */
    fun openReader(entry: VaultEntry): VaultReader = files.openReader(entry)

    /** Sequential access to the content, for both file formats. The caller closes it. */
    fun openStream(entry: VaultEntry): InputStream = files.openStream(entry)

    /**
     * Removes the entry and then its file. Returns false, with both untouched, if the index cannot be saved.
     */
    fun rollback(entry: VaultEntry): Boolean {
        if (!updateIndex { entries -> entries.filterNot { it.fileName == entry.fileName } }) return false
        files.delete(entry)
        return true
    }

    /**
     * Copies the entry back to MediaStore and then removes it from the vault. If only the removal fails,
     * the entry stays listed: the item is then in both places, never in none.
     */
    fun restore(entry: VaultEntry): Uri {
        val restored = files.openStream(entry).use { MediaStoreOperations.importStream(resolver, entry.item, it) }
        rollback(entry)
        return restored
    }

    fun deletePermanent(entry: VaultEntry): Boolean = rollback(entry)

    /** The source is deleted after the import, so it is read with its GPS tags when the app may see them. */
    private fun openSource(uri: Uri): InputStream {
        val original = OriginalMedia.uri(uri, OriginalMedia.canReadLocation(context))
        val source = try {
            resolver.openInputStream(original)
        } catch (error: Exception) {
            // Other providers may not know about originals. MediaStore does, and its item is deleted after the
            // import: settling for the redacted copy would lose the GPS tags for good.
            if (original == uri || uri.authority == MediaStore.AUTHORITY) throw error
            resolver.openInputStream(uri)
        }
        return requireNotNull(source) { "Unable to open the source" }
    }

    private fun updateIndex(change: (List<VaultEntry>) -> List<VaultEntry>): Boolean =
        synchronized(IndexLock) { index.replace(change(index.load())) }

    private companion object {
        // Shared by all instances: they write the same preferences.
        val IndexLock = Any()
    }
}

private object VaultKeys {
    private const val Alias = "galeria_private_vault"

    fun getOrCreate(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(Alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(Alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }
}
