package app.galeria.data

import android.content.ContentResolver
import android.net.Uri
import java.security.MessageDigest

/** What could be deleted. Each list of [duplicates] is the same file more than once, the one to keep first. */
data class CleanupResult(
    val duplicates: List<List<MediaItem>> = emptyList(),
    val large: List<MediaItem> = emptyList(),
    val screenshots: List<MediaItem> = emptyList(),
) {
    /** What is left of it among [items], the ones the library shows now. A file with another size is another file. */
    fun within(items: List<MediaItem>): CleanupResult {
        val current = items.associateBy { it.uri }
        fun List<MediaItem>.left() = mapNotNull { found -> current[found.uri]?.takeIf { it.sizeBytes == found.sizeBytes } }
        return CleanupResult(duplicates.map { it.left() }.filter { it.size > 1 }, large.left(), screenshots.left())
    }
}

object Cleanup {
    const val LARGE_BYTES = 50L * 1024 * 1024
    const val SCREENSHOT_DAYS = 30

    /** How many files go in one request: the system refuses one that is too long. */
    const val MAX_REQUEST = 1_000

    private const val DAY_MILLIS = 24L * 60 * 60 * 1000

    fun large(items: List<MediaItem>): List<MediaItem> =
        items.filter { it.sizeBytes >= LARGE_BYTES }.sortedByDescending { it.sizeBytes }

    /** Oldest first. Without a date there is no telling, and favorites are there to stay. */
    fun oldScreenshots(items: List<MediaItem>, nowMillis: Long): List<MediaItem> = items.filter {
        val taken = it.dateTakenMillis
        it.mimeType.startsWith("image/") && !it.isFavorite && taken != null &&
            taken < nowMillis - SCREENSHOT_DAYS * DAY_MILLIS &&
            "screenshots" in it.relativePath.orEmpty().lowercase().split('/')
    }.sortedBy { it.dateTakenMillis }

    /** The only ones worth reading: two files of different sizes are not the same. */
    fun sameSize(items: List<MediaItem>): List<List<MediaItem>> =
        items.filter { it.sizeBytes > 0 }.groupBy { it.sizeBytes }.values.filter { it.size > 1 }

    /** Out of [sameSize], by what [digest] says of the content. None for a file that cannot be read, which stays out. */
    fun duplicates(sameSize: List<List<MediaItem>>, digest: (MediaItem) -> String?): List<List<MediaItem>> =
        sameSize.flatMap { files ->
            files.mapNotNull { item -> digest(item)?.let { it to item } }
                .groupBy({ it.first }, { it.second }).values
                .filter { it.size > 1 }
                .map { copies ->
                    copies.sortedWith(compareBy({ !it.isFavorite }, { it.dateTakenMillis ?: Long.MAX_VALUE }, { it.id }))
                }
        }.sortedByDescending { it.first().sizeBytes * (it.size - 1) }

    /** All but one of each, and never a favorite. */
    fun suggested(duplicates: List<List<MediaItem>>): Set<String> =
        duplicates.flatMap { it.drop(1) }.filterNot { it.isFavorite }.mapTo(HashSet()) { it.uri }

    /** What of [selected] can go: in each of the [duplicates], one always stays. */
    fun deletable(items: List<MediaItem>, duplicates: List<List<MediaItem>>, selected: Set<String>): List<MediaItem> {
        val kept = duplicates.filter { copies -> copies.all { it.uri in selected } }.mapTo(HashSet()) { it.first().uri }
        return items.filter { it.uri in selected && it.uri !in kept }.take(MAX_REQUEST)
    }

    /**
     * The hash of everything in the file. Of the original: MediaStore blanks the location in any other, and two
     * photos that differ only in that would look the same. [onRead] gets the bytes of each step, and can throw to stop.
     */
    fun digest(resolver: ContentResolver, item: MediaItem, onRead: (Int) -> Unit): String? {
        val input = runCatching { resolver.openInputStream(OriginalMedia.uri(Uri.parse(item.uri), withLocation = true)) }
            .getOrNull() ?: return null
        val sha = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER)
        input.use {
            while (true) {
                val count = runCatching { it.read(buffer) }.getOrElse { return null }
                if (count < 0) break
                sha.update(buffer, 0, count)
                onRead(count)
            }
        }
        return sha.digest().joinToString("") { "%02x".format(it) }
    }

    private const val BUFFER = 256 * 1024
}
