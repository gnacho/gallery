package app.galeria.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.galeria.data.MotionPhotoReader
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Which photos have a video inside, for the albums. MediaStore already knows which ones may, so only those are
 * opened, once while the app is running and do not change.
 */
internal class MotionPhotosViewModel(application: Application) : AndroidViewModel(application) {
    /** By uri. */
    var found by mutableStateOf<Set<String>>(emptySet())
        private set

    private val known = ConcurrentHashMap<MotionPhotoReader.Candidate, Boolean>()
    private var job: Job? = null

    fun find() {
        job?.cancel()
        val resolver = getApplication<Application>().contentResolver
        job = viewModelScope.launch {
            val candidates = withContext(Dispatchers.IO) {
                runCatching { MotionPhotoReader.candidates(resolver, LATEST) }.getOrDefault(emptyList())
            }
            known.keys.retainAll(candidates.toSet())
            val motion = mutableSetOf<String>()
            candidates.chunked(CHUNK).forEach { chunk ->
                motion += withContext(Dispatchers.IO) {
                    chunk.filter { known.getOrPut(it) { MotionPhotoReader.read(resolver, Uri.parse(it.uri)) != null } }
                }.map { it.uri }
                if (motion.size > found.size) found = motion.toSet()
            }
            found = motion
        }
    }

    private companion object {
        const val LATEST = 2_000
        const val CHUNK = 50
    }
}
