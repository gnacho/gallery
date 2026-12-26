package app.galeria.ui

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import app.galeria.data.MediaItem
import app.galeria.data.VaultFileStore
import app.galeria.data.VaultReader
import java.io.IOException
import javax.crypto.spec.SecretKeySpec
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class VaultDataSourceTest {
    private val clear = ByteArray(2 * Chunk + 77) { (it * 31 + it / 251).toByte() }
    private val store = VaultFileStore(RuntimeEnvironment.getApplication(), SecretKeySpec(ByteArray(32) { it.toByte() }, "AES"))
    private val entry = store.write(MediaItem(1, "content://media/1", "v.mp4", "video/mp4", 1L), clear.inputStream())
    private val readers = mutableListOf<CountingReader>()
    private val playback = VaultPlayback { CountingReader(store.openReader(entry)).also { readers += it } }

    @Test
    fun readsFromPositionAcrossChunks() {
        val source = playback.createDataSource()
        val from = Chunk - 10

        assertEquals((clear.size - from).toLong(), source.open(spec(from.toLong())))

        assertContentEquals(clear.copyOfRange(from, clear.size), readAll(source))
        assertEquals(C.RESULT_END_OF_INPUT, source.read(ByteArray(8), 0, 8))
    }

    @Test
    fun honoursRequestedLength() {
        val source = playback.createDataSource()

        assertEquals(50, source.open(spec(Chunk - 20L, 50)))

        assertContentEquals(clear.copyOfRange(Chunk - 20, Chunk + 30), readAll(source))
    }

    @Test
    fun rejectsPositionBeyondTheEnd() {
        val source = playback.createDataSource()

        val error = assertFailsWith<DataSourceException> { source.open(spec(clear.size + 1L)) }

        assertTrue(DataSourceException.isCausedByPositionOutOfRange(error))
        assertEquals(0, source.open(spec(clear.size.toLong())))
        assertEquals(C.RESULT_END_OF_INPUT, source.read(ByteArray(8), 0, 8))
    }

    @Test
    fun closeIsIdempotentAndKeepsTheSharedReader() {
        val source = playback.createDataSource()
        var ended = 0
        source.addTransferListener(object : TransferListener {
            override fun onTransferInitializing(source: DataSource, spec: DataSpec, isNetwork: Boolean) = Unit
            override fun onTransferStart(source: DataSource, spec: DataSpec, isNetwork: Boolean) = Unit
            override fun onBytesTransferred(source: DataSource, spec: DataSpec, isNetwork: Boolean, count: Int) = Unit
            override fun onTransferEnd(source: DataSource, spec: DataSpec, isNetwork: Boolean) { ended++ }
        })
        source.open(spec(0))

        source.close()
        source.close()

        assertEquals(1, ended)
        assertNull(source.uri)
        assertEquals(0, readers.single().closes)
        source.open(spec(5, 3))
        assertContentEquals(clear.copyOfRange(5, 8), readAll(source))
    }

    @Test
    fun playbackOpensOneReaderAndClosesIt() {
        playback.createDataSource().open(spec(0))
        playback.createDataSource().open(spec(Chunk.toLong()))

        playback.close()

        assertEquals(1, readers.single().closes)
    }

    @Test
    fun openAfterCloseFails() {
        val source = playback.createDataSource()
        playback.close()

        assertFailsWith<IOException> { source.open(spec(0)) }

        assertTrue(readers.isEmpty())
    }

    private fun spec(position: Long, length: Long = C.LENGTH_UNSET.toLong()) =
        DataSpec.Builder().setUri(Uri.parse("vault:test")).setPosition(position).setLength(length).build()

    private fun readAll(source: DataSource): ByteArray {
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = source.read(buffer, 0, buffer.size)
            if (count == C.RESULT_END_OF_INPUT) return output.toByteArray()
            output.write(buffer, 0, count)
        }
    }

    private class CountingReader(private val real: VaultReader) : VaultReader by real {
        var closes = 0

        override fun close() {
            closes++
            real.close()
        }
    }

    private companion object {
        const val Chunk = 1024 * 1024
    }
}
