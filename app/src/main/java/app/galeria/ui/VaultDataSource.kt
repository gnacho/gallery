package app.galeria.ui

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import app.galeria.data.VaultReader
import java.io.Closeable
import java.io.IOException

/**
 * Feeds one player from one vault file. The reader is opened on the first load and shared by every source
 * the player creates: opening it decrypts a chunk, or the whole file in the legacy format, and the player
 * reopens its source on every seek.
 */
@OptIn(UnstableApi::class)
internal class VaultPlayback(private val openReader: () -> VaultReader) : DataSource.Factory, Closeable {
    private var reader: VaultReader? = null
    private var closed = false

    override fun createDataSource(): DataSource = VaultDataSource(::sharedReader)

    @Synchronized
    private fun sharedReader(): VaultReader {
        if (closed) throw IOException("Vault playback is closed")
        return reader ?: openReader().also { reader = it }
    }

    /** Waits for a read in progress, so not for the main thread. */
    @Synchronized
    override fun close() {
        closed = true
        reader?.close()
        reader = null
    }
}

@OptIn(UnstableApi::class)
private class VaultDataSource(private val sharedReader: () -> VaultReader) : BaseDataSource(false) {
    private var reader: VaultReader? = null
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = 0L

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val opened = sharedReader()
        val available = opened.length - dataSpec.position
        if (available < 0) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        val unbounded = dataSpec.length == C.LENGTH_UNSET.toLong()
        reader = opened
        uri = dataSpec.uri
        position = dataSpec.position
        remaining = if (unbounded) available else minOf(available, dataSpec.length)
        transferStarted(dataSpec)
        return if (unbounded) remaining else dataSpec.length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val current = reader ?: throw IOException("Vault source is not open")
        val count = current.readAt(position, buffer, offset, minOf(length.toLong(), remaining).toInt())
        if (count < 0) return C.RESULT_END_OF_INPUT
        position += count
        remaining -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        if (reader == null) return
        reader = null
        uri = null
        remaining = 0
        transferEnded()
    }
}
