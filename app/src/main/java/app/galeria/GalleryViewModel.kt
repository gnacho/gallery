package app.galeria

import android.app.Application
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.galeria.data.ExternalMediaReader
import app.galeria.data.GallerySettings
import app.galeria.data.GallerySettingsStore
import app.galeria.data.IncomingMedia
import app.galeria.data.MediaItem
import app.galeria.data.MediaStoreOperations
import app.galeria.data.MediaStoreRepository
import app.galeria.data.isInMediaStore
import app.galeria.ui.GalleryDestination
import app.galeria.ui.GalleryNavigation
import app.galeria.ui.ViewerSource
import java.time.ZoneId
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Everything the gallery shows that must outlive the Activity: where the user
 * is, what is open, and the loaded library. The Activity is recreated on every
 * rotation, fold and theme change, and none of those should close a photo.
 */
class GalleryViewModel(application: Application) : AndroidViewModel(application) {
    private val app get() = getApplication<Application>()
    private val repository = MediaStoreRepository(application)
    private val settingsStore = GallerySettingsStore(application)
    private var loadJob: Job? = null
    private var externalJob: Job? = null
    private var started = false

    /**
     * Tells this instance apart from the one of a dead process. Never saved: it keys the UI state that
     * only makes sense while what was on screen is still here.
     */
    val instanceKey = UUID.randomUUID().toString()

    var state by mutableStateOf(GalleryNavigation.initial())
        private set
    var settings by mutableStateOf(settingsStore.load())
        private set
    var favoriteItems by mutableStateOf(emptyList<MediaItem>())
        private set
    var trashItems by mutableStateOf(emptyList<MediaItem>())
        private set
    var isLoading by mutableStateOf(true)
        private set
    var loadError by mutableStateOf<String?>(null)
        private set
    var requestedEditor by mutableStateOf<MediaItem?>(null)
        private set

    /** A one-off line for the user about media another app handed over. */
    var notice by mutableStateOf<String?>(null)
        private set

    /**
     * True only for the first Activity that asks. A recreation that keeps this ViewModel gets false, also
     * while its first load or permission request is still pending.
     */
    fun claimStart(): Boolean = !started.also { started = true }

    fun select(destination: GalleryDestination) {
        state = GalleryNavigation.select(state, destination)
    }

    fun openViewer(item: MediaItem, source: ViewerSource = ViewerSource.Timeline) {
        state = GalleryNavigation.openViewer(state, item, source)
    }

    fun externalRemoved(uri: String) {
        state = GalleryNavigation.externalRemoved(state, uri)
    }

    fun closeViewer() {
        state = GalleryNavigation.closeViewer(state)
    }

    fun editorClosed() {
        requestedEditor = null
    }

    fun noticeShown() {
        notice = null
    }

    fun updateSettings(updated: GallerySettings) {
        val sortChanged = updated.sortOrder != settings.sortOrder
        settings = updated
        settingsStore.save(updated)
        if (sortChanged) loadMedia()
    }

    fun permissionDenied() {
        loadJob?.cancel()
        isLoading = false
        state = GalleryNavigation.permissionDenied(state)
    }

    fun loadMedia() {
        refreshExternal()
        loadJob?.cancel()
        isLoading = true
        loadError = null
        val sortOrder = settings.sortOrder
        loadJob = viewModelScope.launch {
            try {
                val loaded = withContext(Dispatchers.IO) {
                    Triple(repository.load(sortOrder), repository.loadFavorites(), repository.loadTrash())
                }
                favoriteItems = loaded.second
                trashItems = loaded.third
                state = GalleryNavigation.mediaLoaded(state, loaded.first, ZoneId.systemDefault())
                GalleryWidgetProvider.requestRefresh(app)
                isLoading = false
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SecurityException) {
                state = GalleryNavigation.permissionDenied(state)
                isLoading = false
            } catch (_: Exception) {
                loadError = app.getString(R.string.media_load_error)
                isLoading = false
            }
        }
    }

    /**
     * External items are not part of the library, so they are read again on their own, also when the library
     * cannot be read. Only a MediaStore row can have changed.
     */
    private fun refreshExternal() {
        externalJob?.cancel()
        val items = state.externalItems.filter { it.isInMediaStore }
        if (items.isEmpty()) return
        externalJob = viewModelScope.launch {
            val read = withContext(Dispatchers.IO) {
                buildMap {
                    items.forEach { item ->
                        try {
                            put(item.uri, ExternalMediaReader.refresh(app.contentResolver, item))
                        } catch (error: Exception) {
                            // Unknown is not gone: the item stays as it was.
                            Log.w("GalleryViewModel", "Cannot read the item again", error)
                        }
                    }
                }
            }
            state = GalleryNavigation.externalRefreshed(state, read)
        }
    }

    /**
     * Opens what another app handed over, on top of the library. A share is
     * first copied into the library; [onImported] then lets the caller reload it.
     */
    fun receive(incoming: IncomingMedia, onImported: () -> Unit) {
        val import = incoming.kind == IncomingMedia.Kind.Import
        viewModelScope.launch {
            val resolver = app.contentResolver
            val loaded = withContext(Dispatchers.IO) {
                incoming.uris.mapNotNull { uri ->
                    val item = ExternalMediaReader.read(resolver, uri, incoming.mimeTypeHint) ?: return@mapNotNull null
                    if (!import) return@mapNotNull item
                    runCatching {
                        val imported = MediaStoreOperations.importUri(resolver, uri, item.displayName, item.mimeType)
                        ExternalMediaReader.read(resolver, imported, item.mimeType)
                    }.getOrNull()
                }
            }
            when {
                loaded.isEmpty() -> notice = app.getString(
                    if (import) R.string.import_shared_failed else R.string.open_shared_failed,
                )
                incoming.kind == IncomingMedia.Kind.Edit && loaded.first().mimeType.startsWith("image/") -> {
                    // Behind the editor the viewer would forget its page and come back on the item it was opened with.
                    closeViewer()
                    requestedEditor = loaded.first()
                }
                else -> state = GalleryNavigation.openExternal(state, loaded)
            }
            if (import && loaded.isNotEmpty()) onImported()
        }
    }
}
