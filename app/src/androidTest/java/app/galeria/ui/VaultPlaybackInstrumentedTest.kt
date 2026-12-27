package app.galeria.ui

import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import android.view.Surface
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.galeria.data.InstrumentedVault
import app.galeria.data.MediaItem
import app.galeria.data.VaultEntry
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Vault videos with the ciphers of the device. Touches neither MediaStore nor its permissions. */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class VaultPlaybackInstrumentedTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val file = File(context.cacheDir, "vault-playback-test.mp4")
    private val testVault = InstrumentedVault()
    private val vault = testVault.vault
    private var stored: VaultEntry? = null
    private val entry get() = requireNotNull(stored)
    private val playback = VaultPlayback { vault.openReader(entry, testVault.session) }
    private var player: ExoPlayer? = null
    private var texture: SurfaceTexture? = null
    private var surface: Surface? = null

    @Before
    fun storeVideo() {
        writeNoiseVideo(file)
        assertTrue(file.length() > 2 * Chunk, "The video has only ${file.length()} bytes")
        stored = vault.importItem(MediaItem(0, Uri.fromFile(file).toString(), file.name, "video/mp4", null))
    }

    @After
    fun cleanUp() {
        instrumentation.runOnMainSync {
            player?.release()
            surface?.release()
            texture?.release()
        }
        playback.close()
        stored?.let(vault::rollback)
        testVault.delete()
        file.delete()
    }

    @Test
    fun dataSourceReturnsTheOriginalBytesFromStartToEndAndAfterASeek() {
        val clear = file.readBytes()
        val source = playback.createDataSource()

        assertContentEquals(clear, read(source, 0))
        val middle = Chunk + Chunk / 2
        assertContentEquals(clear.copyOfRange(middle, clear.size), read(source, middle.toLong()))
    }

    @Test
    fun logsTheCostOfEachChunk() {
        val buffer = ByteArray(Chunk)
        vault.openReader(entry, testVault.session).use { reader ->
            val chunks = ((reader.length + Chunk - 1) / Chunk).toInt()
            val millis = (0 until chunks).map { chunk ->
                val start = System.nanoTime()
                assertTrue(reader.readAt(chunk.toLong() * Chunk, buffer, 0, buffer.size) > 0)
                (System.nanoTime() - start) / 1e6
            }
            millis.forEachIndexed { chunk, time -> Log.i(Tag, "chunk ${chunk + 1}/$chunks: $time ms") }
            // The last chunk was decrypted when the reader opened.
            Log.i(Tag, "average of the full chunks: ${millis.dropLast(1).average()} ms per MiB")
        }
    }

    @Test
    fun playerReachesTheEndAndPlaysAgainAfterASeek() {
        val error = AtomicReference<PlaybackException?>()
        val firstFrame = CountDownLatch(1)
        val ends = List(2) { CountDownLatch(1) }
        instrumentation.runOnMainSync {
            texture = SurfaceTexture(0)
            surface = Surface(texture)
            player = ExoPlayer.Builder(context).build().apply {
                setVideoSurface(surface)
                addListener(object : Player.Listener {
                    override fun onRenderedFirstFrame() = firstFrame.countDown()

                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_ENDED) ends.first { it.count > 0 }.countDown()
                    }

                    override fun onPlayerError(failure: PlaybackException) {
                        error.set(failure)
                        firstFrame.countDown()
                        ends.forEach { it.countDown() }
                    }
                })
                val media = androidx.media3.common.MediaItem.fromUri("vault:test")
                setMediaSource(ProgressiveMediaSource.Factory(playback).createMediaSource(media))
                prepare()
                play()
            }
        }

        assertTrue(firstFrame.await(20, TimeUnit.SECONDS), "No frame was rendered")
        assertTrue(ends[0].await(30, TimeUnit.SECONDS), "The end was not reached")
        assertNull(error.get())
        instrumentation.runOnMainSync { player!!.seekTo(DurationMillis / 2) }
        assertTrue(ends[1].await(30, TimeUnit.SECONDS), "The end was not reached after the seek")
        assertNull(error.get())
    }

    @Test
    fun thumbnailComesFromAFrame() {
        val picture = vaultThumbnail(isVideo = true) { vault.openReader(entry, testVault.session) }

        val bitmap = requireNotNull(assertIs<VaultPicture.Ready>(picture).bitmap)
        assertEquals(Width.toFloat() / Height, bitmap.width.toFloat() / bitmap.height, 0.05f)
    }

    private fun read(source: DataSource, position: Long): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        source.open(DataSpec.Builder().setUri("vault:test").setPosition(position).build())
        try {
            while (true) {
                val count = source.read(buffer, 0, buffer.size)
                if (count == C.RESULT_END_OF_INPUT) return output.toByteArray()
                output.write(buffer, 0, count)
            }
        } finally {
            source.close()
        }
    }

    /** Noise does not compress, so a short video fills several chunks. */
    private fun writeNoiseVideo(target: File) {
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, Width, Height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
            setInteger(MediaFormat.KEY_BIT_RATE, 14_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FrameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val muxer = MediaMuxer(target.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        try {
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            encode(codec, muxer)
            codec.stop()
            muxer.stop()
        } finally {
            codec.release()
            muxer.release()
        }
    }

    private fun encode(codec: MediaCodec, muxer: MediaMuxer) {
        val random = Random(1)
        val info = MediaCodec.BufferInfo()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60)
        var frame = 0
        var track = -1
        while (true) {
            check(System.nanoTime() < deadline) { "The encoder did not finish" }
            val input = if (frame <= FrameCount) codec.dequeueInputBuffer(10_000) else -1
            if (input >= 0) {
                val time = frame * 1_000_000L / FrameRate
                if (frame == FrameCount) {
                    codec.queueInputBuffer(input, 0, 0, time, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                } else {
                    val size = requireNotNull(codec.getInputBuffer(input)).capacity()
                    requireNotNull(codec.getInputImage(input)).planes.forEach { plane ->
                        plane.buffer.put(random.nextBytes(plane.buffer.remaining()))
                    }
                    codec.queueInputBuffer(input, 0, minOf(size, Width * Height * 3 / 2), time, 0)
                }
                frame++
            }
            val output = codec.dequeueOutputBuffer(info, 10_000)
            if (output == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = muxer.addTrack(codec.outputFormat)
                muxer.start()
            } else if (output >= 0) {
                val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
                if (info.size > 0 && !isConfig) muxer.writeSampleData(track, requireNotNull(codec.getOutputBuffer(output)), info)
                codec.releaseOutputBuffer(output, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
    }

    private companion object {
        const val Tag = "VaultPlayback"
        const val Chunk = 1024 * 1024
        const val Width = 640
        const val Height = 480
        const val FrameRate = 15
        const val FrameCount = 45
        const val DurationMillis = FrameCount * 1000L / FrameRate
    }
}
