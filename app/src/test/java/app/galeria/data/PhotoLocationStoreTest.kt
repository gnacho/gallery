package app.galeria.data

import java.io.File
import kotlin.test.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PhotoLocationStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "locations") }
    private val locations = mapOf(
        PhotoFile("content://media/1", 10) to Coordinates(37.3861, -5.9926),
        PhotoFile("content://media/2", 20) to null,
    )

    @Test
    fun remembersAlsoThePhotosWithoutALocation() {
        PhotoLocationStore(file).save(locations, withLocation = true)

        assertEquals(locations, PhotoLocationStore(file).load(withLocation = true))
        assertEquals(listOf(file.name), folder.root.list()!!.toList())
    }

    @Test
    fun startsAgainWithAnotherPermissionOrADamagedFile() {
        assertEquals(emptyMap(), PhotoLocationStore(file).load(withLocation = true))
        PhotoLocationStore(file).save(locations, withLocation = false)
        assertEquals(emptyMap(), PhotoLocationStore(file).load(withLocation = true))

        file.writeBytes(file.readBytes().copyOf(30))
        assertEquals(emptyMap(), PhotoLocationStore(file).load(withLocation = false))
    }
}
