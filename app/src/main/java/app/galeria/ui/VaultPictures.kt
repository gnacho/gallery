package app.galeria.ui

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.util.Size
import androidx.annotation.StringRes
import androidx.media3.common.PlaybackException
import app.galeria.R
import app.galeria.data.VaultDamagedException
import app.galeria.data.VaultEarlierVaultException
import app.galeria.data.VaultOldKeyMissingException
import app.galeria.data.VaultReader
import java.io.IOException
import kotlin.math.roundToInt

/** Why something in the vault cannot be shown. Only [Damaged] is a statement about the file, and only [KeyMissing] about its key. */
internal enum class VaultFailure(@param:StringRes val message: Int) {
    Damaged(R.string.vault_item_damaged),

    /** Possibly temporary, as when the Keystore fails: worth another try. */
    Unreadable(R.string.vault_item_unreadable),
    Unsupported(R.string.vault_item_unsupported),
    KeyMissing(R.string.vault_item_no_key),
    EarlierVault(R.string.vault_item_earlier_vault),
}

internal sealed interface VaultPicture {
    /** The only reference to the bitmap that the screen keeps, so that it can be dropped without recomposing. */
    class Ready(bitmap: Bitmap) : VaultPicture {
        var bitmap: Bitmap? = bitmap
            private set

        fun release() {
            bitmap = null
        }
    }

    class Failed(val failure: VaultFailure) : VaultPicture
}

private class UnsupportedVaultMediaException(cause: Throwable?) : IOException("Vault content cannot be decoded", cause)

private const val ThumbnailShortSide = 512
private const val ThumbnailLongSide = 2048
private const val VideoFrameBox = 1024

/** A thumbnail for the grid. Blocking. */
internal fun vaultThumbnail(isVideo: Boolean, openReader: () -> VaultReader): VaultPicture = loadPicture(openReader) {
    if (isVideo) videoFrame(it) else decodeImage(it, ThumbnailShortSide, ThumbnailLongSide)
}

/** The image, no larger than a screen whose longest side is [screenSide]. Blocking. */
internal fun vaultImage(screenSide: Int, openReader: () -> VaultReader): VaultPicture =
    loadPicture(openReader) { decodeImage(it, screenSide, screenSide) }

private fun loadPicture(openReader: () -> VaultReader, decode: (VaultReader) -> Bitmap): VaultPicture =
    try {
        VaultPicture.Ready(openReader().use(decode))
    } catch (error: Exception) {
        VaultPicture.Failed(vaultFailure(error))
    } catch (_: OutOfMemoryError) {
        // The legacy format decrypts the whole file at once.
        VaultPicture.Failed(VaultFailure.Unreadable)
    }

internal fun vaultFailure(error: Throwable): VaultFailure {
    val causes = generateSequence(error) { it.cause }
    return when {
        causes.any { it is VaultEarlierVaultException } -> VaultFailure.EarlierVault
        causes.any { it is VaultDamagedException } -> VaultFailure.Damaged
        causes.any { it is VaultOldKeyMissingException } -> VaultFailure.KeyMissing
        error is ImageDecoder.DecodeException || error is UnsupportedVaultMediaException -> VaultFailure.Unsupported
        error is PlaybackException && error.errorCode in UndecodableErrorCodes -> VaultFailure.Unsupported
        else -> VaultFailure.Unreadable
    }
}

/** The errors that are about the content. A decoder that fails to start or stops working may just be busy. */
private val UndecodableErrorCodes = setOf(
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
)

/** [width] x [height] reduced, never enlarged, until it fits both limits or its short side reaches [shortSide]. */
internal fun boundedSize(width: Int, height: Int, shortSide: Int, longSide: Int): Size {
    val scale = minOf(
        1f,
        shortSide.toFloat() / minOf(width, height),
        longSide.toFloat() / maxOf(width, height),
    )
    return Size((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
}

private fun decodeImage(reader: VaultReader, shortSide: Int, longSide: Int): Bitmap {
    val bytes = ByteArray(Math.toIntExact(reader.length))
    reader.readAt(0, bytes, 0, bytes.size)
    return ImageDecoder.decodeBitmap(ImageDecoder.createSource(bytes)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val target = boundedSize(info.size.width, info.size.height, shortSide, longSide)
        decoder.setTargetSize(target.width, target.height)
    }
}

private fun videoFrame(reader: VaultReader): Bitmap {
    val source = VaultMediaDataSource(reader)
    val frame = try {
        MediaMetadataRetriever().use { retriever ->
            retriever.setDataSource(source)
            retriever.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, VideoFrameBox, VideoFrameBox)
        }
    } catch (error: RuntimeException) {
        throw source.failure ?: UnsupportedVaultMediaException(error)
    }
    return frame ?: throw source.failure ?: UnsupportedVaultMediaException(null)
}

/** The framework drops the exceptions of a source, so the first one is kept in [failure]. */
internal class VaultMediaDataSource(private val reader: VaultReader) : MediaDataSource() {
    @Volatile
    var failure: IOException? = null
        private set

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int =
        try {
            reader.readAt(position, buffer, offset, size)
        } catch (error: IOException) {
            if (failure == null) failure = error
            throw error
        }

    override fun getSize(): Long = reader.length

    override fun close() = reader.close()
}
