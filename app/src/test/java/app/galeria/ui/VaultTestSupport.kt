package app.galeria.ui

import android.app.Application
import android.net.Uri
import android.os.Looper
import android.provider.MediaStore
import app.galeria.data.MediaItem
import app.galeria.data.PrivateVault
import app.galeria.data.VaultEntry
import app.galeria.data.VaultFileStore
import app.galeria.data.VaultIndexStore
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.LockSupport
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.Dispatchers
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** A vault with a software key, as Robolectric has no Android Keystore. */
internal object VaultTestSupport {
    val application: Application get() = RuntimeEnvironment.getApplication()
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")

    fun openVault(index: VaultIndexStore = VaultIndexStore(application)) =
        PrivateVault(application, VaultFileStore(application, key), index)

    fun viewModel(open: () -> PrivateVault = ::openVault) = VaultViewModel(application, Dispatchers.IO, open)

    fun item(name: String, mimeType: String = "image/jpeg", open: () -> InputStream): MediaItem {
        val uri = Uri.parse("content://incoming/$name")
        // With the location permission, the import asks for the original instead.
        for (source in listOf(uri, MediaStore.setRequireOriginal(uri))) {
            shadowOf(application.contentResolver).registerInputStreamSupplier(source, open)
        }
        return MediaItem(name.hashCode().toLong(), uri.toString(), name, mimeType, 1L)
    }

    fun stored(name: String, mimeType: String = "image/jpeg", bytes: ByteArray = byteArrayOf(1, 2, 3)): VaultEntry =
        openVault().importItem(item(name, mimeType) { bytes.inputStream() })

    fun fileOf(entry: VaultEntry) = File(application.filesDir, "vault/${entry.fileName}")

    fun files(): Set<String> = File(application.filesDir, "vault").list().orEmpty().toSet()

    /** Runs the main looper until [condition] holds. */
    fun waitUntil(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
        while (true) {
            shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            check(System.nanoTime() < deadline) { "Timed out waiting for $what" }
            LockSupport.parkNanos(1_000_000)
        }
    }
}
