package app.galeria.data

/** How a batch goes. [failed] has the names of the photos without a copy. */
data class BatchProgress(
    val total: Int,
    val saved: Int = 0,
    val failed: List<String> = emptyList(),
    val cancelled: Boolean = false,
    val finished: Boolean = false,
) {
    val done: Int get() = saved + failed.size
}

object BatchEditor {
    /** More would take so long that the system could close the app in the meantime. */
    const val MAX_PHOTOS = 200

    /**
     * One at a time, because a photo at full size takes a large part of the memory of the app. One that fails does
     * not stop the rest, and a cancellation lets the current one end, so that no half-written copy is left.
     */
    fun run(
        items: List<MediaItem>,
        isCancelled: () -> Boolean,
        onProgress: (BatchProgress) -> Unit,
        save: (MediaItem) -> Unit,
    ) {
        var progress = BatchProgress(items.size)
        onProgress(progress)
        for (item in items) {
            if (isCancelled()) {
                progress = progress.copy(cancelled = true)
                break
            }
            progress = if (runCatching { save(item) }.isSuccess) {
                progress.copy(saved = progress.saved + 1)
            } else {
                progress.copy(failed = progress.failed + item.displayName)
            }
            onProgress(progress)
        }
        onProgress(progress.copy(finished = true))
    }
}
