package app.galeria.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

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

    @Test
    fun theOfferedNameGivesTheSameFile() {
        for (name in listOf("photo.jpg", "scan.png.jpg", "no extension", ".hidden", "a.b.mp4")) {
            assertEquals(name, RenamePlan.fileName(name, RenamePlan.baseName(name)))
        }
        assertEquals("scan.png", RenamePlan.baseName("scan.png.jpg"))
    }

    @Test
    fun rejectsNamesThatTheSystemWouldChange() {
        for (name in listOf("", "  ", ".jpg", ".hidden", "a/b", "a\\b", "a:b", "what?", "a\nb", "x".repeat(252))) {
            assertFalse(RenamePlan.isValid("before.jpg", name), name)
        }
        for (name in listOf("after", "after.png", "Niño 12.05.2026", "x".repeat(251))) {
            assertTrue(RenamePlan.isValid("before.jpg", name), name)
        }
    }
}
