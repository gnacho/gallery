package app.galeria.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.galeria.data.Coordinates
import app.galeria.data.MediaItem
import app.galeria.data.MediaLocation
import app.galeria.data.MediaLocationReader
import app.galeria.data.OriginalMedia
import app.galeria.data.PhotoFile
import app.galeria.data.PhotoLocationStore
import app.galeria.data.Place
import app.galeria.data.PlaceNames
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Where the photos were taken, for the albums, the search and the map. Each file has to be opened to know, which takes
 * minutes in a large library: it is done once, the latest ones first, and what is read is kept for the next time.
 */
internal class PlacesViewModel(application: Application) : AndroidViewModel(application) {
    var found by mutableStateOf<List<MediaLocation>>(emptyList())
        private set

    /** How much is read, in percent. None when there was nothing new to read, or it is over. */
    var progress by mutableStateOf<Int?>(null)
        private set

    /** Whether [found] may still grow, also while it is only put together from what is known. */
    var finding by mutableStateOf(false)
        private set

    private class Known(val coordinates: Coordinates?) {
        // The names change with the language.
        var names: PlaceNames? = null
        var place: Place? = null
    }

    private val store = PhotoLocationStore(application)
    private val known = ConcurrentHashMap<PhotoFile, Known>()
    private var knownWithLocation: Boolean? = null
    private var job: Job? = null

    fun find(items: List<MediaItem>) {
        // An empty library is one that is not loaded yet.
        if (items.isEmpty()) return
        val previous = job
        finding = true
        job = viewModelScope.launch {
            previous?.cancelAndJoin()
            // The one before has just said that it is over.
            finding = true
            try {
                read(items, OriginalMedia.canReadLocation(getApplication()))
            } finally {
                progress = null
                finding = false
            }
        }
    }

    private suspend fun read(items: List<MediaItem>, withLocation: Boolean) {
        val photos = withContext(Dispatchers.IO) {
            val latest = items.filter { it.mimeType.startsWith("image/") }
                .sortedByDescending { it.dateTakenMillis ?: Long.MIN_VALUE }
                .map { PhotoFile(it.uri, it.sizeBytes) to it }
            // Without the permission no photo has a location, which is not true once it is granted.
            if (withLocation != knownWithLocation) {
                known.clear()
                store.load(withLocation).forEach { (photo, coordinates) -> known[photo] = Known(coordinates) }
                knownWithLocation = withLocation
            }
            known.keys.retainAll(latest.mapTo(HashSet()) { it.first })
            latest
        }
        val unread = photos.count { !known.containsKey(it.first) }
        val names = withContext(Dispatchers.IO) { runCatching { PlaceNames.get(getApplication()) }.getOrNull() }
        val reader = MediaLocationReader(getApplication<Application>().contentResolver, withLocation)
        val locations = mutableListOf<MediaLocation>()
        var done = 0
        var unsaved = 0
        var nextShown = FIRST_SHOWN
        photos.chunked(CHUNK * READERS).forEachIndexed { index, block ->
            val before = known.size
            locations += coroutineScope {
                block.chunked(CHUNK).map { chunk ->
                    async(Dispatchers.IO) { chunk.mapNotNull { (photo, item) -> locate(photo, item, reader, names) } }
                }.awaitAll().flatten()
            }
            val read = known.size - before
            done += read
            unsaved += read
            if (unread > 0) progress = (done * 100 / unread).coerceAtMost(99)
            if (unsaved >= SAVED_EVERY) {
                save(withLocation)
                unsaved = 0
            }
            if ((index + 1) * CHUNK * READERS >= nextShown) {
                if (locations.size > found.size) found = locations.toList()
                nextShown += SHOWN_EVERY
            }
        }
        found = locations
        if (unsaved > 0) save(withLocation)
    }

    private fun locate(photo: PhotoFile, item: MediaItem, reader: MediaLocationReader, names: PlaceNames?): MediaLocation? {
        // A photo that cannot be opened now is tried again the next time.
        val about = known[photo]
            ?: runCatching { Known(reader.locate(item)) }.getOrNull()?.also { known[photo] = it }
            ?: return null
        val coordinates = about.coordinates ?: return null
        if (about.names !== names) {
            about.place = names?.nearest(coordinates.latitude, coordinates.longitude)
            about.names = names
        }
        return MediaLocation(item, coordinates.latitude, coordinates.longitude, about.place)
    }

    private suspend fun save(withLocation: Boolean) = withContext(Dispatchers.IO) {
        store.save(known.mapValues { it.value.coordinates }, withLocation)
    }

    private companion object {
        const val CHUNK = 25
        const val READERS = 4
        const val SAVED_EVERY = 1_000
        // Showing them groups them all again, so it is not done for each block.
        const val FIRST_SHOWN = 500
        const val SHOWN_EVERY = 3_000
    }
}
