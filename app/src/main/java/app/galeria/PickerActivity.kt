package app.galeria

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import app.galeria.R
import app.galeria.data.LibraryOrganizerStore
import app.galeria.data.MediaItem
import app.galeria.data.MediaSelection
import app.galeria.data.MediaStoreRepository
import app.galeria.data.PickerContent
import app.galeria.data.PickerResults
import app.galeria.data.loadPickerContent
import app.galeria.ui.GalleryTheme
import app.galeria.ui.MediaImage
import app.galeria.ui.MediaSelectionSaver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PickerActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val allowMultiple = intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false)
        val requestedType = intent.type
        val requestedExtraTypes = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES)?.toList()
        val fewest = intent.getIntExtra(EXTRA_FEWEST, 1)
        val most = intent.getIntExtra(EXTRA_MOST, Int.MAX_VALUE)
        val onlyShown = intent.getBooleanExtra(EXTRA_ONLY_SHOWN, false)
        setResult(Activity.RESULT_CANCELED)
        setContent {
            GalleryTheme {
                var items by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
                var selected by rememberSaveable(stateSaver = MediaSelectionSaver) { mutableStateOf(MediaSelection()) }
                var loading by remember { mutableStateOf(true) }
                var denied by remember { mutableStateOf(false) }
                suspend fun load() {
                    loading = true
                    val content = withContext(Dispatchers.IO) {
                        loadPickerContent(requestedType, requestedExtraTypes) {
                            val all = MediaStoreRepository(this@PickerActivity).load()
                            if (onlyShown) LibraryOrganizerStore(this@PickerActivity).load().shown(all) else all
                        }
                    }
                    denied = content is PickerContent.Denied
                    items = when (content) {
                        is PickerContent.Loaded -> content.items
                        is PickerContent.Denied -> {
                            Log.w(TAG, "Media access refused while loading", content.cause)
                            emptyList()
                        }
                        is PickerContent.Failed -> {
                            Log.w(TAG, "Could not load media", content.cause)
                            emptyList()
                        }
                    }
                    loading = false
                }
                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) {
                    denied = !hasMediaAccess()
                    if (denied) loading = false else lifecycleScope.launch { load() }
                }
                LaunchedEffect(Unit) {
                    if (hasMediaAccess()) {
                        load()
                    } else {
                        val permissions = buildList {
                            add(Manifest.permission.READ_MEDIA_IMAGES)
                            add(Manifest.permission.READ_MEDIA_VIDEO)
                            if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                        }
                        permissionLauncher.launch(permissions.toTypedArray())
                    }
                }
                Scaffold(
                    topBar = {
                        val title = when {
                            !allowMultiple -> stringResource(R.string.picker_select_single)
                            most < Int.MAX_VALUE -> stringResource(R.string.picker_select_range, fewest, most)
                            else -> stringResource(R.string.picker_select_multiple)
                        }
                        TopAppBar(title = { Text(title) })
                    },
                    bottomBar = {
                        Button(
                            onClick = {
                                val chosen = items.filter { selected.contains(it.id) }.map { Uri.parse(it.uri) }
                                if (chosen.isNotEmpty()) {
                                    setResult(Activity.RESULT_OK, if (allowMultiple) PickerResults.multiple(chosen, getString(R.string.app_name)) else PickerResults.single(chosen.first()))
                                    finish()
                                }
                            },
                            enabled = selected.count >= fewest,
                            // The activity draws edge to edge: without this the button is under the system navigation.
                            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                        ) { Text(if (selected.count == 0) stringResource(R.string.picker_select_continue) else stringResource(R.string.picker_confirm, selected.count)) }
                    },
                ) { padding ->
                    when {
                        loading -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        denied -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { Text(stringResource(R.string.picker_need_access)) }
                        items.isEmpty() -> Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) { Text(stringResource(R.string.picker_no_items)) }
                        else -> LazyVerticalGrid(
                            columns = GridCells.Adaptive(140.dp),
                            contentPadding = PaddingValues(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                            modifier = Modifier.fillMaxSize().padding(padding),
                        ) {
                            items(items, key = { it.uri }) { item ->
                                val isSelected = selected.contains(item.id)
                                Box(
                                    Modifier.aspectRatio(1f).clickable {
                                        selected = when {
                                            !allowMultiple && !isSelected -> MediaSelection(setOf(item.id))
                                            isSelected || selected.count < most -> selected.toggle(item.id)
                                            else -> selected
                                        }
                                    },
                                ) {
                                    MediaImage(item, Modifier.fillMaxSize())
                                    if (isSelected) {
                                        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
                                        Icon(Icons.Default.CheckCircle, stringResource(R.string.item_selected), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun hasMediaAccess(): Boolean = listOf(
        Manifest.permission.READ_MEDIA_IMAGES,
        Manifest.permission.READ_MEDIA_VIDEO,
        Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
    ).any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }

    companion object {
        private const val TAG = "PickerActivity"

        /** For the screens of this app that need a number of items, and only what the library shows. */
        const val EXTRA_FEWEST = "app.galeria.extra.FEWEST"
        const val EXTRA_MOST = "app.galeria.extra.MOST"
        const val EXTRA_ONLY_SHOWN = "app.galeria.extra.ONLY_SHOWN"
    }
}
