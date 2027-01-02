package app.galeria.data

import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class EditHistoryTest {
    private fun warm(value: Int) = ImageEditState(warmth = value / 2f)

    @Test
    fun aWholeDragIsOneStep() {
        val dragged = (1..30).fold(EditHistory()) { history, value -> history.drag(warm(value)) }
        assertEquals(warm(30), dragged.state)
        assertEquals(ImageEditState(), dragged.settle().undo().state)
        assertEquals(warm(30), dragged.settle().undo().redo().state)
    }

    @Test
    fun undoingWhileDraggingGoesBackToItsStart() {
        val history = EditHistory().change(warm(1)).drag(warm(9))
        assertFalse(history.canRedo)
        assertEquals(warm(1), history.undo().state)
        assertEquals(warm(9), history.undo().redo().state)
    }

    @Test
    fun aChangeAfterUndoingForgetsWhatWasUndone() {
        val history = EditHistory().change(warm(1)).change(warm(2)).undo().change(warm(3))
        assertFalse(history.canRedo)
        assertEquals(listOf(ImageEditState(), warm(1), warm(3)), history.steps)
    }

    @Test
    fun nothingIsAddedWithoutAChange() {
        val history = EditHistory().change(ImageEditState()).drag(warm(1)).drag(ImageEditState()).settle()
        assertEquals(EditHistory(), history)
        assertFalse(history.canUndo)
        assertEquals(history, history.undo())
        assertEquals(history, history.redo())
    }

    @Test
    fun onlyTheLatestStepsAreKept() {
        var history = (1..200).fold(EditHistory()) { all, value -> all.change(warm(value)) }
        assertEquals(EditHistory.MAX_STEPS + 1, history.steps.size)
        while (history.canUndo) history = history.undo()
        assertEquals(warm(200 - EditHistory.MAX_STEPS), history.state)
    }

    @Test
    fun whatIsSavedGivesUpOldStepsBeforeTheEdit() {
        val stroke = { color: Int -> DrawingStroke(List(1000) { NormalizedPoint(it / 1000f, 0f) }, color) }
        val history = (1..10).fold(EditHistory()) { all, color -> all.change(all.state.copy(drawings = all.state.drawings + stroke(color))) }

        assertEquals(history, history.fitting(100_000))
        val tight = history.fitting(11_500)
        assertEquals(history.state, tight.state)
        assertTrue(tight.steps.size < history.steps.size)

        val thin = history.fitting(3_000)
        assertEquals(10, thin.state.drawings.size)
        thin.state.drawings.forEach {
            assertEquals(stroke(it.color).points.first(), it.points.first())
            assertEquals(stroke(it.color).points.last(), it.points.last())
        }
    }

    @Test
    fun undoneStepsAreGivenUpFromTheEnd() {
        val stroke = { color: Int -> DrawingStroke(List(1000) { NormalizedPoint(it / 1000f, 0f) }, color) }
        val history = (1..5).fold(EditHistory()) { all, color -> all.change(all.state.copy(drawings = all.state.drawings + stroke(color))) }
        val undone = EditHistory(history.steps, 0).fitting(3_000)
        assertEquals(ImageEditState(), undone.state)
        assertTrue(undone.canRedo)
    }
}
