package app.galeria.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.MediaStore
import android.util.Xml
import androidx.exifinterface.media.ExifInterface
import java.io.FileInputStream
import java.nio.ByteBuffer
import org.xmlpull.v1.XmlPullParser

/** Where the video of a motion photo is in its file. It always ends where the file does. */
data class MotionVideo(val offset: Long, val length: Long)

/**
 * Finds the video inside a photo, from the metadata of the Motion Photo format and of MicroVideo, which came
 * before: https://developer.android.com/media/platform/motion-photo-format
 *
 * Editors keep the metadata and drop the video, so what it says counts only if there is a video there.
 */
object MotionPhotoReader {
    /** A row that may be one. A file that changes gets another [modified] or [size]. */
    data class Candidate(val uri: String, val size: Long, val modified: Long)

    /** The latest [limit] images whose metadata, as MediaStore has it, names either format. Opens no file. */
    fun candidates(resolver: ContentResolver, limit: Int): List<Candidate> = resolver.query(
        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
        arrayOf("_id", "_size", "date_modified"),
        "xmp LIKE '%MotionPhoto%' OR xmp LIKE '%MicroVideo%'",
        null,
        "date_modified DESC",
    )?.use { cursor ->
        buildList {
            while (size < limit && cursor.moveToNext()) {
                val uri = "${MediaStore.Images.Media.EXTERNAL_CONTENT_URI}/${cursor.getLong(0)}"
                add(Candidate(uri, cursor.getLong(1), cursor.getLong(2)))
            }
        }
    }.orEmpty()

    /** None for anything that is not a motion photo, or that cannot be read. */
    fun read(resolver: ContentResolver, uri: Uri): MotionVideo? = runCatching {
        resolver.openFileDescriptor(uri, "r")?.use { file ->
            FileInputStream(file.fileDescriptor).use { read(it) }
        }
    }.getOrNull()

    internal fun read(file: FileInputStream): MotionVideo? {
        val size = file.channel.size()
        val xmp = ExifInterface(file).getAttributeBytes(ExifInterface.TAG_XMP) ?: return null
        val length = videoLength(xmp) ?: return null
        val offset = size - length
        if (length < FILE_TYPE_BOX || offset <= 0) return null
        // Both MP4 and QuickTime start with the size of this box and its name.
        val start = ByteBuffer.allocate(FILE_TYPE_BOX)
        while (start.hasRemaining()) if (file.channel.read(start, offset + start.position()) < 0) return null
        return MotionVideo(offset, length).takeIf { String(start.array(), 4, 4, Charsets.US_ASCII) == "ftyp" }
    }

    /** How long the metadata says that the video is. */
    internal fun videoLength(xmp: ByteArray): Long? {
        val camera = mutableMapOf<String, String>()
        var item = mutableMapOf<String, String>()
        var video: String? = null
        fun found(namespace: String?, name: String, value: String) {
            when (namespace) {
                CAMERA -> camera[name] = value.trim()
                ITEM -> {
                    item[name] = value.trim()
                    if (item["Semantic"] == "MotionPhoto") item["Length"]?.let { video = it }
                }
            }
        }
        // Each property can be an attribute or an element of its own.
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(xmp.inputStream(), null)
        var element: Pair<String?, String>? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    element = parser.namespace to parser.name
                    if (parser.name == "li" || parser.namespace == CONTAINER && parser.name == "Item") item = mutableMapOf()
                    for (i in 0 until parser.attributeCount) {
                        found(parser.getAttributeNamespace(i), parser.getAttributeName(i), parser.getAttributeValue(i))
                    }
                }
                XmlPullParser.TEXT -> element?.let { (namespace, name) -> found(namespace, name, parser.text) }
                XmlPullParser.END_TAG -> element = null
            }
        }
        val isMotion = camera["MotionPhoto"]
        if (isMotion != null && isMotion != "1") return null
        val length = video.takeIf { isMotion != null } ?: camera["MicroVideoOffset"].takeIf { camera["MicroVideo"] == "1" }
        return length?.toLongOrNull()
    }

    private const val CAMERA = "http://ns.google.com/photos/1.0/camera/"
    private const val CONTAINER = "http://ns.google.com/photos/1.0/container/"
    private const val ITEM = "http://ns.google.com/photos/1.0/container/item/"
    private const val FILE_TYPE_BOX = 8
}
