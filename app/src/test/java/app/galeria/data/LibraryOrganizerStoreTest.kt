package app.galeria.data

import android.content.Context
import kotlin.test.Test
import kotlin.test.assertEquals
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LibraryOrganizerStoreTest {
    @Test
    fun restoresTheCompleteOrganization() {
        val context = RuntimeEnvironment.getApplication()
        val expected = LibraryOrganizer(
            hiddenBuckets = setOf(10L, 20L),
            privateUris = setOf("content://media/1"),
            customAlbums = mapOf("content://media/1" to "Viajes"),
            pinnedBuckets = listOf(30L, -5L, 12L),
        )

        LibraryOrganizerStore(context).save(expected)

        assertEquals(expected, LibraryOrganizerStore(context).load())
    }

    @Test
    fun keepsThePinsOfTheVersionThatHadNoOrder() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("library_organization", Context.MODE_PRIVATE).edit().clear()
            .putStringSet("pinned_buckets", setOf("30", "-5", "12"))
            .putStringSet("hidden_buckets", setOf("7"))
            .commit()

        val migrated = LibraryOrganizerStore(context).load()

        assertEquals(setOf(30L, -5L, 12L), migrated.pinnedBuckets.toSet())
        assertEquals(setOf(7L), migrated.hiddenBuckets)
        assertEquals(false, migrated.pinsOrdered)
        // Saving something else meanwhile does not take their lack of order for an order.
        LibraryOrganizerStore(context).save(migrated)
        assertEquals(migrated, LibraryOrganizerStore(context).load())

        val ordered = migrated.orderPins(listOf(12, 30, -5))
        LibraryOrganizerStore(context).save(ordered)
        assertEquals(ordered, LibraryOrganizerStore(context).load())
    }

    @Test
    fun noPinsIsAlsoRemembered() {
        val context = RuntimeEnvironment.getApplication()
        LibraryOrganizerStore(context).save(LibraryOrganizer(pinnedBuckets = listOf(1, 2)))
        LibraryOrganizerStore(context).save(LibraryOrganizer())

        assertEquals(LibraryOrganizer(), LibraryOrganizerStore(context).load())
    }
}
