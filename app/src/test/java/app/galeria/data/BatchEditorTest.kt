package app.galeria.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BatchEditorTest {
    private val items = (1L..4L).map { MediaItem(it, "content://media/$it", "photo-$it.jpg", "image/jpeg", it) }
    private val saved = mutableListOf<Long>()
    private val progress = mutableListOf<BatchProgress>()

    @Test
    fun savesEveryPhotoInOrderAndCountsThem() {
        run { saved += it.id }

        assertEquals(listOf(1L, 2L, 3L, 4L), saved)
        assertEquals(listOf(0, 1, 2, 3, 4, 4), progress.map { it.done })
        assertEquals(BatchProgress(total = 4, saved = 4, finished = true), progress.last())
        assertTrue(progress.dropLast(1).none { it.finished })
    }

    @Test
    fun aFailureDoesNotStopTheRestAndIsNamed() {
        run {
            when (it.id) {
                2L -> error("unreadable")
                // A huge photo runs out of memory, which is not an Exception.
                3L -> throw OutOfMemoryError()
            }
            saved += it.id
        }

        assertEquals(listOf(1L, 4L), saved)
        assertEquals(BatchProgress(4, saved = 2, failed = listOf("photo-2.jpg", "photo-3.jpg"), finished = true), progress.last())
    }

    @Test
    fun cancellingLetsTheCurrentPhotoEndAndLeavesTheRest() {
        var cancelled = false

        BatchEditor.run(items, { cancelled }, progress::add) {
            if (it.id == 2L) cancelled = true
            saved += it.id
        }

        assertEquals(listOf(1L, 2L), saved)
        assertEquals(BatchProgress(4, saved = 2, cancelled = true, finished = true), progress.last())
    }

    @Test
    fun cancellingDuringTheLastPhotoLeavesNothingOut() {
        var cancelled = false

        BatchEditor.run(items, { cancelled }, progress::add) { if (it.id == 4L) cancelled = true }

        assertFalse(progress.last().cancelled)
        assertEquals(4, progress.last().saved)
    }

    private fun run(save: (MediaItem) -> Unit) = BatchEditor.run(items, { false }, progress::add, save)
}
