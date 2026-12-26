package app.galeria.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertFailsWith
import kotlin.coroutines.cancellation.CancellationException

class PickerContentTest {
    private fun item(id: Long, mimeType: String) =
        MediaItem(id, "content://media/$id", "item$id", mimeType, null)

    private val jpeg = item(1, "image/jpeg")
    private val png = item(2, "image/png")
    private val mp4 = item(3, "video/mp4")
    private val unknownImage = item(4, "image/*")
    private val all = listOf(jpeg, png, mp4, unknownImage)

    @Test
    fun missingTypeKeepsImagesAndVideos() {
        listOf(null, "  ", "*/*").forEach { assertEquals(all, filterByRequestedTypes(all, it, null)) }
    }

    @Test
    fun wildcardTypeKeepsOnlyThatFamily() {
        assertEquals(listOf(jpeg, png, unknownImage), filterByRequestedTypes(all, "image/*", null))
        assertEquals(listOf(mp4), filterByRequestedTypes(all, "video/*", null))
    }

    @Test
    fun exactTypeMatchesOnlyThatTypeIgnoringCase() {
        assertEquals(listOf(png), filterByRequestedTypes(all, " IMAGE/PNG ", null))
    }

    @Test
    fun extraTypesOverrideTheIntentType() {
        assertEquals(listOf(png, mp4), filterByRequestedTypes(all, "*/*", listOf("image/png", "video/mp4")))
    }

    @Test
    fun blankAndNullExtrasFallBackToTheIntentType() {
        assertEquals(listOf(mp4), filterByRequestedTypes(all, "video/*", listOf(null, " ")))
        assertEquals(listOf(mp4), filterByRequestedTypes(all, "video/*", emptyList()))
    }

    @Test
    fun malformedExtrasDoNotReplaceTheIntentType() {
        assertEquals(listOf(jpeg, png, unknownImage), filterByRequestedTypes(all, "image/*", listOf("image/", "foo")))
    }

    @Test
    fun malformedExtrasAreDroppedNextToValidOnes() {
        assertEquals(listOf(mp4), filterByRequestedTypes(all, "*/*", listOf("image/", "video/mp4")))
    }

    @Test
    fun malformedIntentTypeCountsAsMissing() {
        listOf("image/", "/png", "foo", "a/b/c").forEach { assertEquals(all, filterByRequestedTypes(all, it, null)) }
    }

    @Test
    fun typeTheGalleryNeverHoldsMatchesNothing() {
        assertEquals(emptyList(), filterByRequestedTypes(all, "application/pdf", null))
    }

    @Test
    fun loadedContentIsFilteredByTheRequest() {
        assertEquals(PickerContent.Loaded(listOf(mp4)), loadPickerContent("video/*", null) { all })
    }

    @Test
    fun securityExceptionMapsToDenied() {
        val cause = SecurityException("denied")

        val content = loadPickerContent(null, null) { throw cause }

        assertSame(cause, (content as PickerContent.Denied).cause)
    }

    @Test
    fun otherFailureMapsToFailed() {
        val cause = IllegalStateException("broken")

        val content = loadPickerContent(null, null) { throw cause }

        assertSame(cause, (content as PickerContent.Failed).cause)
    }

    @Test
    fun cancellationIsNotReportedAsFailure() {
        assertFailsWith<CancellationException> {
            loadPickerContent(null, null) { throw CancellationException("cancelled") }
        }
    }
}
