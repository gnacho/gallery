package app.galeria.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.galeria.data.MediaItem
import app.galeria.data.MediaLocation
import app.galeria.data.MediaLocationReader
import app.galeria.data.OriginalMedia
import app.galeria.data.PlaceNames
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Where the latest photos were taken, for the albums. Each file has to be opened to know, so only the latest ones
 * are read, once while the app is running. The map reads them all.
 */
internal class PlacesViewModel(application: Application) : AndroidViewModel(application) {
    var found by mutableStateOf<List<MediaLocation>>(emptyList())
        private set

    // By uri and size, so that an overwritten file is read again. Empty for a photo without a location.
    private val known = ConcurrentHashMap<Pair<String, Long>, List<MediaLocation>>()
    private var knownWithLocation = false
    private var job: Job? = null

    fun find(items: List<MediaItem>) {
        job?.cancel()
        val withLocation = OriginalMedia.canReadLocation(getApplication())
        // Without the permission no photo has a location, which is not true once it is granted.
        if (withLocation != knownWithLocation) known.clear()
        knownWithLocation = withLocation
        val latest = items.filter { it.mimeType.startsWith("image/") }
            .sortedByDescending { it.dateTakenMillis ?: Long.MIN_VALUE }
            .take(LATEST)
        val reader = MediaLocationReader(getApplication<Application>().contentResolver, withLocation)
        job = viewModelScope.launch {
            val locations = mutableListOf<MediaLocation>()
            latest.chunked(CHUNK).forEach { chunk ->
                locations += withContext(Dispatchers.IO) {
                    val read = chunk.flatMap { item -> known.getOrPut(item.uri to item.sizeBytes) { reader.read(listOf(item)) } }
                    // Not kept with the rest: the names change with the language.
                    if (read.isEmpty()) return@withContext read
                    val names = runCatching { PlaceNames.get(getApplication()) }.getOrNull()
                    read.map { it.copy(place = names?.nearest(it.latitude, it.longitude)) }
                }
                if (locations.size > found.size) found = locations.toList()
            }
            found = locations
        }
    }

    private companion object {
        const val LATEST = 500
        const val CHUNK = 50
    }
}
