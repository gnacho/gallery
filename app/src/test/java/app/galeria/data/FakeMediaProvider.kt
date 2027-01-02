package app.galeria.data

import android.content.ContentProvider
import android.content.ContentUris
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.SyncFailedException
import java.nio.file.Files
import org.junit.Assume.assumeTrue
import org.robolectric.Robolectric

/** MediaStore stand-in whose inserted items are written to [target] and read from [readTarget], real files or devices. */
internal class FakeMediaProvider : ContentProvider() {
    lateinit var target: File
    var readTarget: File? = null
    var publishedRows = 1
    var publishError: RuntimeException? = null

    /** What the provider was asked to do, in order. */
    val events = mutableListOf<String>()
    val rows = mutableSetOf<Long>()
    /** How many times the provider was queried, by the loads on the IO threads. */
    @Volatile
    var queries = 0
        private set
    private var lastId = 0L

    override fun onCreate(): Boolean = true

    override fun insert(uri: Uri, values: ContentValues?): Uri {
        rows += ++lastId
        return ContentUris.withAppendedId(uri, lastId)
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        events += "open $mode"
        val file = if (mode == "r") readTarget ?: target else target
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?): Int {
        events += "update ${MediaStore.MediaColumns.IS_PENDING}=${values?.get(MediaStore.MediaColumns.IS_PENDING)}"
        publishError?.let { throw it }
        return publishedRows
    }

    override fun delete(uri: Uri, selection: String?, args: Array<String>?): Int {
        events += "delete"
        return if (rows.remove(ContentUris.parseId(uri))) 1 else 0
    }

    override fun getType(uri: Uri): String? = null

    override fun query(uri: Uri, columns: Array<String>?, selection: String?, args: Array<String>?, order: String?): Cursor? {
        synchronized(this) { queries++ }
        if (columns?.singleOrNull() != MediaStore.MediaColumns.DATA) return null
        return MatrixCursor(columns).apply { addRow(arrayOf(target.path)) }
    }

    companion object {
        /** Every write fails with "No space left on device". */
        val FullDisk = File("/dev/full")

        /** Accepts writes but cannot be synced. */
        val Unsyncable = File("/dev/null")

        fun install(target: File): FakeMediaProvider =
            Robolectric.setupContentProvider(FakeMediaProvider::class.java, MediaStore.AUTHORITY).also { it.target = target }

        /** Skips the test where the devices are missing or do not fail as described above. */
        fun assumeFailingDevices() {
            assumeTrue("No usable $FullDisk", FullDisk.canWrite() && failure(FullDisk) { it.write(1) } is IOException)
            assumeTrue("No usable $Unsyncable", Unsyncable.canWrite() && failure(Unsyncable) { it.fd.sync() } is SyncFailedException)
        }

        private fun failure(device: File, action: (FileOutputStream) -> Unit): Throwable? =
            runCatching { FileOutputStream(device).use(action) }.exceptionOrNull()
    }
}

/** Whether this process holds a descriptor on [file]. */
internal fun isOpen(file: File): Boolean = File("/proc/self/fd").listFiles().orEmpty().any {
    runCatching { Files.readSymbolicLink(it.toPath()).toString() == file.canonicalPath }.getOrDefault(false)
}
