package app.galeria.data

import kotlin.test.Test
import kotlin.test.assertEquals

class RenamePlanTest {
    @Test
    fun preservesTheOriginalExtension() {
        assertEquals("after.jpg", RenamePlan.fileName("before.jpg", "after.png"))
        assertEquals("after.jpg", RenamePlan.fileName("before.jpg", "after"))
        assertEquals("after.jpg", RenamePlan.fileName("before.jpg", "after.jpg"))
        assertEquals("after.jpg", RenamePlan.fileName("before.jpg", "after.JPEG"))
        assertEquals("after.mp4", RenamePlan.fileName("before.mp4", "after.mov"))
    }

    @Test
    fun keepsDotsThatAreNotAnExtension() {
        assertEquals("Trip 12.05.2026.jpg", RenamePlan.fileName("before.jpg", "Trip 12.05.2026"))
        assertEquals("v1.2 final.mp4", RenamePlan.fileName("before.mp4", "v1.2 final"))
    }
}
