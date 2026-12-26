package app.galeria.data

object PlaybackSpeed {
    val supported: List<Float> = listOf(0.5f, 1f, 1.5f, 2f)

    /** The next higher speed, or the lowest after the highest. The player's own menu can set values that are not listed. */
    fun next(current: Float): Float = supported.firstOrNull { it > current } ?: supported.first()
}
