package app.galeria.data

import kotlin.test.Test
import kotlin.test.assertEquals

class RenamePlanTest {
    @Test
    fun preservesTheOriginalExtension() {
        assertEquals("after.jpg", RenamePlan.fileName("before.jpg", "after.png"))
        assertEquals("after.jpg", RenamePlan.fileName("before.jpg", "after"))
        assertEquals("after.jpg", RenamePlan.fileName("before.jpg", "after.jpg"))
    }

    @Test
    fun keepsTheDotsOfTheName() {
        assertEquals("Trip 12.05.2026.jpg", RenamePlan.fileName("before.jpg", "Trip 12.05.2026"))
        assertEquals("v1.2.JPG", RenamePlan.fileName("before.JPG", "v1.2.jpg"))
        assertEquals("St. John.mp4", RenamePlan.fileName("before.mp4", "St. John"))
    }
}
