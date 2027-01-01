package app.galeria.ui

import androidx.compose.runtime.saveable.SaverScope
import app.galeria.data.MediaSelection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MediaSelectionSaverTest {
    private val scope = SaverScope { true }

    private fun save(selection: MediaSelection) = with(MediaSelectionSaver) { scope.save(selection) }

    @Test
    fun aSelectionSurvivesRecreation() {
        val selection = MediaSelection(setOf(3L, 7L))

        assertEquals(selection, MediaSelectionSaver.restore(save(selection)!!))
    }

    @Test
    fun aHugeSelectionIsNotSaved() {
        assertNull(save(MediaSelection((1L..10_001L).toSet())))
    }
}
