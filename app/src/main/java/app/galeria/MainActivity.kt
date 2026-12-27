package app.galeria

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import app.galeria.data.IncomingMedia
import app.galeria.data.OriginalMedia
import app.galeria.ui.GalleryApp
import app.galeria.ui.GalleryTheme
import app.galeria.ui.VaultViewModel

class MainActivity : ComponentActivity() {
    private val model: GalleryViewModel by viewModels()
    private val vault: VaultViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        if (hasMediaAccess()) model.loadMedia() else model.permissionDenied()
    }

    // The map reads locations when it opens, so the answer needs no handling here.
    private val locationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GalleryTheme(dynamicColor = model.settings.dynamicColor) {
                GalleryApp(
                    state = model.state,
                    viewerStateKey = model.instanceKey,
                    requestedEditor = model.requestedEditor,
                    currentRequestedEditor = { model.requestedEditor },
                    onRequestedEditorClosed = model::editorClosed,
                    notice = model.notice,
                    onNoticeShown = model::noticeShown,
                    settings = model.settings,
                    onSettings = model::updateSettings,
                    favoriteItems = model.favoriteItems,
                    trashItems = model.trashItems,
                    isLoading = model.isLoading,
                    loadError = model.loadError,
                    onDestination = model::select,
                    onOpen = { model.openViewer(it.item, it.source) },
                    onExternalRemoved = model::externalRemoved,
                    onCloseViewer = model::closeViewer,
                    onRetry = ::requestMedia,
                    onReload = model::loadMedia,
                )
            }
        }
        val newModel = model.claimStart()
        // A recreated Activity still holds the intent that started it. Handling
        // it again would reopen what the user closed, and import a share twice.
        if (savedInstanceState != null) {
            // After process death the saved state comes back, but the library does not.
            if (newModel) {
                if (IncomingMedia.from(intent) == null) requestMedia() else loadLibraryQuietly()
            }
            return
        }
        if (receive(intent)) loadLibraryQuietly() else requestMedia()
    }

    /** The one place where the vault locks by itself. Here, and not in the content, which may not exist yet. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) vault.lock()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent): Boolean {
        val incoming = IncomingMedia.from(intent) ?: return false
        model.receive(incoming) { if (hasMediaAccess()) model.loadMedia() }
        return true
    }

    // Opening one photo from another app is not the moment for a permission
    // dialog. The library loads if it already can, and otherwise waits behind
    // its usual "grant access" state.
    private fun loadLibraryQuietly() {
        if (hasMediaAccess()) model.loadMedia() else model.permissionDenied()
    }

    private fun requestMedia() {
        if (hasMediaAccess() && OriginalMedia.canReadLocation(this)) {
            model.loadMedia()
        } else if (hasMediaAccess()) {
            // Installs from before the map could read locations: ask only for that.
            model.loadMedia()
            locationLauncher.launch(Manifest.permission.ACCESS_MEDIA_LOCATION)
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_MEDIA_IMAGES,
                    Manifest.permission.READ_MEDIA_VIDEO,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                    Manifest.permission.ACCESS_MEDIA_LOCATION,
                ),
            )
        }
    }

    private fun hasMediaAccess(): Boolean = listOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    ).any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
}
