package app.galeria.data

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParserException

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MotionPhotoReaderTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val video = byteArrayOf(0, 0, 0, 24) + "ftypmp42".toByteArray() + ByteArray(500) { it.toByte() }

    private fun xmp(attributes: String, contents: String = "") =
        """<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
        <rdf:Description xmlns:GCamera="http://ns.google.com/photos/1.0/camera/"
        xmlns:Container="http://ns.google.com/photos/1.0/container/"
        xmlns:Item="http://ns.google.com/photos/1.0/container/item/" $attributes>$contents</rdf:Description></rdf:RDF></x:xmpmeta>"""

    private fun directory(vararg items: String) = items.joinToString(
        "", "<Container:Directory><rdf:Seq>", "</rdf:Seq></Container:Directory>",
    ) { "<rdf:li rdf:parseType=\"Resource\"><Container:Item $it/></rdf:li>" }

    private fun motion(length: Any, flag: String = "1") = xmp(
        "GCamera:MotionPhoto=\"$flag\"",
        directory(
            "Item:Mime=\"image/jpeg\" Item:Semantic=\"Primary\" Item:Length=\"0\"",
            "Item:Mime=\"image/jpeg\" Item:Semantic=\"GainMap\" Item:Length=\"77\"",
            "Item:Mime=\"video/mp4\" Item:Semantic=\"MotionPhoto\" Item:Length=\"$length\"",
        ),
    )

    private fun micro(length: Any) = xmp("GCamera:MicroVideo=\"1\" GCamera:MicroVideoOffset=\"$length\"")

    private fun jpeg(xmp: String?): ByteArray {
        fun segment(marker: Int, body: ByteArray) = byteArrayOf(
            0xFF.toByte(), marker.toByte(), ((body.size + 2) shr 8).toByte(), (body.size + 2).toByte(),
        ) + body
        val metadata = xmp?.let { segment(0xE1, "http://ns.adobe.com/xap/1.0/\u0000".toByteArray() + it.toByteArray()) }
        return byteArrayOf(0xFF.toByte(), 0xD8.toByte()) + (metadata ?: ByteArray(0)) +
            segment(0xDA, byteArrayOf(1, 1, 0, 0, 63, 0)) + ByteArray(300) { 1 } + byteArrayOf(0xFF.toByte(), 0xD9.toByte())
    }

    private fun read(bytes: ByteArray): MotionVideo? {
        val file = File(folder.root, "photo.jpg").apply { writeBytes(bytes) }
        // As the reader of a uri does with what it cannot read.
        return try {
            FileInputStream(file).use { MotionPhotoReader.read(it) }
        } catch (_: IOException) {
            null
        } catch (_: XmlPullParserException) {
            null
        }
    }

    @Test
    fun theVideoOfAMotionPhotoIsAtTheEnd() {
        val photo = jpeg(motion(video.size))
        assertEquals(MotionVideo(photo.size.toLong(), video.size.toLong()), read(photo + video))
    }

    @Test
    fun theOlderFormatIsReadToo() {
        val photo = jpeg(micro(video.size))
        assertEquals(MotionVideo(photo.size.toLong(), video.size.toLong()), read(photo + video))
    }

    @Test
    fun propertiesCanBeElements() {
        val photo = jpeg(
            xmp(
                "",
                "<GCamera:MotionPhoto>1</GCamera:MotionPhoto><Container:Directory><rdf:Seq>" +
                    "<rdf:li><Item:Semantic>Primary</Item:Semantic><Item:Length>9</Item:Length></rdf:li>" +
                    "<rdf:li><Item:Length>${video.size}</Item:Length><Item:Semantic>MotionPhoto</Item:Semantic></rdf:li>" +
                    "</rdf:Seq></Container:Directory>",
            ),
        )
        assertEquals(MotionVideo(photo.size.toLong(), video.size.toLong()), read(photo + video))
    }

    @Test
    fun aFlagThatIsNotOneMeansItIsNot() {
        assertNull(read(jpeg(motion(video.size, flag = "0")) + video))
        assertNull(read(jpeg(motion(video.size, flag = "2")) + video))
    }

    @Test
    fun metadataWithoutItsVideoDoesNotCount() {
        assertNull(read(jpeg(motion(video.size))))
        assertNull(read(jpeg(motion(200))))
    }

    @Test
    fun falseLengthsNeverReadOutsideTheFile() {
        for (length in listOf<Any>(0, -1, 4, 1_000_000, Long.MAX_VALUE, Long.MIN_VALUE, "99999999999999999999", "", "abc")) {
            assertNull("$length", read(jpeg(motion(length)) + video))
            assertNull("$length", read(jpeg(micro(length)) + video))
        }
    }

    @Test
    fun truncatedFilesAreNotMotionPhotos() {
        val whole = jpeg(motion(video.size)) + video
        for (size in 0 until whole.size) assertNull("$size", read(whole.copyOf(size)))
    }

    @Test
    fun otherPhotosAndBrokenMetadataAreNotMotionPhotos() {
        assertNull(read(jpeg(null) + video))
        assertNull(read(jpeg(xmp("")) + video))
        assertNull(read(jpeg(motion(video.size).take(300)) + video))
        assertNull(read(jpeg("MotionPhoto") + video))
        assertNull(read("not a photo".toByteArray()))
    }
}
