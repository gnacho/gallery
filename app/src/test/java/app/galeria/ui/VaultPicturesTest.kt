package app.galeria.ui

import android.graphics.Bitmap
import android.util.Size
import androidx.media3.common.PlaybackException
import app.galeria.data.VaultDamagedException
import app.galeria.data.VaultEarlierVaultException
import app.galeria.data.VaultReader
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VaultPicturesTest {
    @Test
    fun thumbnailIsBounded() {
        assertEquals(683 to 512, sizeOf(vaultThumbnail(isVideo = false) { BytesReader(jpeg(2000, 1500)) }))
    }

    @Test
    fun previewIsBoundedToScreen() {
        assertEquals(1000 to 750, sizeOf(vaultImage(1000) { BytesReader(jpeg(2000, 1500)) }))
        assertEquals(90 to 60, sizeOf(vaultImage(1000) { BytesReader(jpeg(90, 60)) }))
    }

    @Test
    fun boundsKeepTheShapeOfExtremeImages() {
        assertEquals(Size(2048, 205), boundedSize(10_000, 1_000, 512, 2048))
        assertEquals(Size(1, 2048), boundedSize(1, 30_000, 512, 2048))
    }

    @Test
    fun damagedAndUnreadableAreDifferent() {
        assertEquals(VaultFailure.Damaged, failureOf(vaultImage(100) { throw VaultDamagedException("bad tag") }))
        assertEquals(VaultFailure.EarlierVault, failureOf(vaultImage(100) { throw VaultEarlierVaultException() }))
        assertEquals(VaultFailure.Unreadable, failureOf(vaultImage(100) { throw IOException("Keystore busy") }))
        assertEquals(VaultFailure.Unreadable, failureOf(vaultImage(100) { throw OutOfMemoryError() }))
        assertEquals(VaultFailure.Unsupported, failureOf(vaultImage(100) { BytesReader(ByteArray(300) { 7 }) }))
    }

    @Test
    fun readerIsClosedWhenDecodingFails() {
        val reader = BytesReader(ByteArray(300))

        vaultImage(100) { reader }

        assertEquals(1, reader.closes)
    }

    @Test
    fun playerErrorsAreClassified() {
        fun error(code: Int, cause: Throwable?) = PlaybackException("failed", cause, code)

        assertEquals(
            VaultFailure.Damaged,
            vaultFailure(error(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, IOException(VaultDamagedException("bad tag")))),
        )
        assertEquals(
            VaultFailure.Unreadable,
            vaultFailure(error(PlaybackException.ERROR_CODE_IO_UNSPECIFIED, IOException("Keystore busy"))),
        )
        for (code in listOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        )) {
            assertEquals(VaultFailure.Unsupported, vaultFailure(error(code, IOException("content"))), "code $code")
            assertEquals(VaultFailure.Damaged, vaultFailure(error(code, VaultDamagedException("bad tag"))), "code $code")
        }
        for (code in listOf(
            PlaybackException.ERROR_CODE_UNSPECIFIED,
            PlaybackException.ERROR_CODE_TIMEOUT,
            PlaybackException.ERROR_CODE_FAILED_RUNTIME_CHECK,
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED,
            PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
        )) {
            assertEquals(VaultFailure.Unreadable, vaultFailure(error(code, null)), "code $code")
        }
    }

    @Test
    fun mediaDataSourceRemembersItsFailure() {
        val first = VaultDamagedException("bad tag")
        var next: IOException = first
        val source = VaultMediaDataSource(object : VaultReader {
            override val length = 10L
            override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int = throw next
            override fun close() = Unit
        })
        assertNull(source.failure)

        assertFailsWith<IOException> { source.readAt(0, ByteArray(4), 0, 4) }
        next = IOException("later")
        assertFailsWith<IOException> { source.readAt(0, ByteArray(4), 0, 4) }

        assertSame(first, source.failure)
    }

    private fun sizeOf(picture: VaultPicture) = requireNotNull(assertIs<VaultPicture.Ready>(picture).bitmap).let { it.width to it.height }

    private fun failureOf(picture: VaultPicture) = assertIs<VaultPicture.Failed>(picture).failure

    private fun jpeg(width: Int, height: Int): ByteArray = ByteArrayOutputStream().also {
        Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.JPEG, 90, it)
    }.toByteArray()

    private class BytesReader(private val bytes: ByteArray) : VaultReader {
        var closes = 0
        override val length = bytes.size.toLong()

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= length) return -1
            val count = minOf(size, bytes.size - position.toInt())
            bytes.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            return count
        }

        override fun close() {
            closes++
        }
    }
}
