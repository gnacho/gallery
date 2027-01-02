package app.galeria.data

import java.util.IdentityHashMap

/**
 * The steps of an edit. [state] is what is on screen, which goes ahead of its step while something is dragged,
 * so that a whole drag is undone at once.
 */
internal data class EditHistory(
    val steps: List<ImageEditState> = listOf(ImageEditState()),
    val index: Int = 0,
    val state: ImageEditState = steps[index],
) {
    /** The last finished step. */
    val settled: ImageEditState get() = steps[index]
    val canUndo: Boolean get() = index > 0 || state != settled
    val canRedo: Boolean get() = index < steps.lastIndex && state == settled

    /** Something that is still going on. */
    fun drag(next: ImageEditState): EditHistory = copy(state = next)

    /** The end of it, which becomes a step. */
    fun settle(): EditHistory {
        if (state == settled) return this
        val kept = (steps.take(index + 1) + state).takeLast(MAX_STEPS + 1)
        return EditHistory(kept, kept.lastIndex)
    }

    fun change(next: ImageEditState): EditHistory = settle().drag(next).settle()

    fun undo(): EditHistory = settle().run { if (index == 0) this else EditHistory(steps, index - 1) }

    fun redo(): EditHistory = if (canRedo) EditHistory(steps, index + 1) else this

    /**
     * What can be saved in about 4 x [budget] bytes: the system stops an app that saves too much. It gives up the
     * oldest steps first, then the undone ones and, for an edit that is too large by itself, detail of its strokes.
     */
    fun fitting(budget: Int): EditHistory {
        var kept = settle()
        while (kept.steps.size > 1 && kept.cost() > budget) {
            kept = if (kept.index > 0) EditHistory(kept.steps.drop(1), kept.index - 1) else EditHistory(kept.steps.dropLast(1))
        }
        while (kept.cost() > budget && kept.state.drawings.any { it.points.size > MIN_POINTS }) {
            kept = EditHistory(listOf(kept.state.copy(drawings = kept.state.drawings.map(::thinned))))
        }
        return kept
    }

    /** In numbers of four bytes, and rather too many than too few. Steps share their strokes. */
    private fun cost(): Int {
        val strokes = IdentityHashMap<DrawingStroke, Unit>()
        return steps.sumOf { step ->
            step.drawings.forEach { strokes[it] = Unit }
            STEP_COST + step.drawings.size + step.mosaics.size * ITEM_COST + step.texts.sumOf { ITEM_COST + it.text.length }
        } + strokes.keys.sumOf { ITEM_COST + it.points.size }
    }

    private fun thinned(stroke: DrawingStroke): DrawingStroke = if (stroke.points.size <= MIN_POINTS) stroke else stroke.copy(
        points = stroke.points.filterIndexed { index, _ -> index % 2 == 0 || index == stroke.points.lastIndex },
    )

    companion object {
        const val MAX_STEPS = 50
        private const val MIN_POINTS = 4
        private const val STEP_COST = 150
        private const val ITEM_COST = 60
    }
}
