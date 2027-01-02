package app.galeria.data

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** The index that an Ultra HDR JPEG has of the pictures in it. */
internal object MultiPictureFormat {
    private const val PICTURES = 0xB002
    private const val PICTURE_BYTES = 16
    private const val HEADER = 65_536 * 4

    /** Where the index starts, where its list of pictures is, and how it is written. */
    private class Index(val start: Int, val pictures: Int, val count: Int, val order: ByteOrder)

    /**
     * Keeps the index right while [write] changes the metadata, which makes the first picture longer and can move the
     * index itself: the other pictures are found by their distance to it. A JPEG without an index is only written.
     */
    fun keepingIndex(file: File, write: () -> Unit) {
        val length = file.length()
        val before = find(header(file))
        write()
        if (before == null) return
        val bytes = header(file)
        val after = find(bytes) ?: return
        val added = (file.length() - length).toInt()
        val moved = added - (after.start - before.start)
        val index = ByteBuffer.wrap(bytes).order(after.order)
        for (picture in 0 until after.count) {
            // The attributes of a picture come first, then its size and its position.
            val entry = after.pictures + picture * PICTURE_BYTES
            val at = if (picture == 0) entry + 4 else entry + 8
            index.putInt(at, index.getInt(at) + if (picture == 0) added else moved)
        }
        RandomAccessFile(file, "rw").use { jpeg ->
            jpeg.seek(after.pictures.toLong())
            jpeg.write(bytes, after.pictures, after.count * PICTURE_BYTES)
        }
    }

    private fun header(file: File): ByteArray = file.inputStream().use { it.readNBytes(HEADER) }

    private fun find(bytes: ByteArray): Index? {
        var at = 2
        while (at + 8 <= bytes.size && bytes[at] == 0xFF.toByte()) {
            val marker = bytes[at + 1].toInt() and 0xFF
            // The pixels: there is no index after them.
            if (marker == 0xDA) return null
            val length = ((bytes[at + 2].toInt() and 0xFF) shl 8) or (bytes[at + 3].toInt() and 0xFF)
            if (marker == 0xE2 && String(bytes, at + 4, 4, Charsets.ISO_8859_1) == "MPF\u0000") {
                return runCatching { read(bytes, at + 8) }.getOrNull()
            }
            at += 2 + length
        }
        return null
    }

    private fun read(bytes: ByteArray, start: Int): Index? {
        val order = if (bytes[start] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN
        val buffer = ByteBuffer.wrap(bytes).order(order)
        val table = start + buffer.getInt(start + 4)
        for (index in 0 until (buffer.getShort(table).toInt() and 0xFFFF)) {
            val entry = table + 2 + index * 12
            if (buffer.getShort(entry).toInt() and 0xFFFF != PICTURES) continue
            val pictures = start + buffer.getInt(entry + 8)
            val count = buffer.getInt(entry + 4) / PICTURE_BYTES
            return Index(start, pictures, count, order).takeIf { pictures + count * PICTURE_BYTES <= bytes.size }
        }
        return null
    }
}
