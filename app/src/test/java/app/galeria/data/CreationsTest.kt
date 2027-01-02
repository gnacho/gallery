package app.galeria.data

import kotlin.test.Test
import kotlin.test.assertEquals

class CreationsTest {
    @Test
    fun onlyWhatTheAppMadeIsACreation() {
        val made = listOf(
            "Collage_1790000000000.jpg", "Edicion_1790000000000.jpg", "Pelicula_1790000000000.mp4",
            "Instantanea_20270102_101500.jpg",
            "clip-recorte.mp4", "clip-recorte (1).mp4", "IMG_1-hdr.jpg",
        )
        // Copies, restored and received files go to the same folder.
        val others = listOf("IMG_1.jpg", "IMG_1-copia.jpg", "Collage.jpg")

        val items = (made + others).map { item(it, "Galeria") } + item("Collage_1790000000000.jpg", "Camera")

        assertEquals(made, Creations.of(items).map { it.displayName })
    }

    private fun item(name: String, folder: String) = MediaItem(
        id = name.hashCode().toLong(), uri = "content://$folder/$name", displayName = name, mimeType = "image/jpeg",
        dateTakenMillis = null, bucketName = folder,
    )
}
