package app.galeria.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.galeria.data.Cleanup
import app.galeria.data.CleanupResult
import app.galeria.data.MediaItem
import app.galeria.data.OriginalMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The search for what could be deleted, only when asked for. It goes on when the activity is recreated. */
internal class CleanupViewModel(application: Application) : AndroidViewModel(application) {
    /** From 0 to 1, while it is searching. */
    var progress by mutableStateOf<Float?>(null)
        private set
    var result by mutableStateOf<CleanupResult?>(null)
        private set

    /** The files could not be compared: without the location permission, their content is not what it seems. */
    var duplicatesSkipped by mutableStateOf(false)
        private set
    var opened by mutableStateOf<CleanupKind?>(null)
        private set

    /** What is marked in [opened], by uri. Here and not in the saved state, which has a size limit. */
    var selected by mutableStateOf<Set<String>>(emptySet())

    private var job: Job? = null

    fun analyze(items: List<MediaItem>) {
        if (progress != null) return
        result = null
        progress = 0f
        val resolver = getApplication<Application>().contentResolver
        duplicatesSkipped = !OriginalMedia.canReadLocation(getApplication())
        job = viewModelScope.launch {
            try {
                result = withContext(Dispatchers.IO) {
                    val sameSize = if (duplicatesSkipped) emptyList() else Cleanup.sameSize(items)
                    val total = sameSize.sumOf { files -> files.sumOf { it.sizeBytes } }
                    var read = 0L
                    CleanupResult(
                        duplicates = Cleanup.duplicates(sameSize) { item ->
                            Cleanup.digest(resolver, item) { count ->
                                ensureActive()
                                read += count
                                // In steps of 1%, as each one is drawn.
                                val percent = (read * 100 / total).coerceAtMost(100) / 100f
                                if (percent != progress) progress = percent
                            }
                        },
                        large = Cleanup.large(items),
                        screenshots = Cleanup.oldScreenshots(items, System.currentTimeMillis()),
                    )
                }
            } finally {
                progress = null
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun open(kind: CleanupKind?) {
        opened = kind
        selected = if (kind == CleanupKind.DUPLICATES) Cleanup.suggested(result?.duplicates.orEmpty()) else emptySet()
    }
}
