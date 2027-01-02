package app.galeria.ui

import app.galeria.GalleryWidgetProvider
import android.annotation.SuppressLint
import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.os.CancellationSignal
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import app.galeria.PickerActivity
import app.galeria.R
import app.galeria.data.AlbumGrid
import app.galeria.data.AlbumGrouper
import app.galeria.data.AlbumTransferPlan
import app.galeria.data.CollageRenderer
import app.galeria.data.GalleryContentFilter
import app.galeria.data.GallerySettings
import app.galeria.data.ImageEditorRenderer
import app.galeria.data.InstantFilm
import app.galeria.data.InstantTemplate
import app.galeria.data.LibraryOrganizer
import app.galeria.data.LibraryOrganizerStore
import app.galeria.data.LibraryViews
import app.galeria.data.MediaItem
import app.galeria.data.MediaNotesStore
import app.galeria.data.MediaSelection
import app.galeria.data.MediaStoreOperations
import app.galeria.data.MediaStoreRequests
import app.galeria.data.OriginalMedia
import app.galeria.data.PeopleStore
import app.galeria.data.SearchHistory
import app.galeria.data.ShareIntents
import app.galeria.data.SlideshowPlan
import app.galeria.data.SlideshowVideoExporter
import app.galeria.data.SortOrder
import app.galeria.data.sortMediaItems
import app.galeria.data.UltraHdrExport
import app.galeria.data.VaultAuthenticator
import app.galeria.data.isInMediaStore
import app.galeria.data.pinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
fun GalleryApp(
    state: GalleryUiState,
    viewerStateKey: String = "",
    requestedEditor: MediaItem? = null,
    /** [requestedEditor] as it is right now, which this composition may not have seen yet. */
    currentRequestedEditor: () -> MediaItem? = { null },
    onRequestedEditorClosed: () -> Unit = {},
    notice: String? = null,
    onNoticeShown: () -> Unit = {},
    settings: GallerySettings,
    onSettings: (GallerySettings) -> Unit,
    favoriteItems: List<MediaItem>,
    trashItems: List<MediaItem>,
    isLoading: Boolean,
    loadError: String?,
    onDestination: (GalleryDestination) -> Unit,
    onOpen: (ViewerRequest) -> Unit,
    onExternalRemoved: (String) -> Unit = {},
    onCloseViewer: () -> Unit,
    onRetry: () -> Unit,
    onReload: () -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val resolver = context.contentResolver
    val organizerStore = remember { LibraryOrganizerStore(context) }
    val notesStore = remember { MediaNotesStore(context) }
    var notes by remember { mutableStateOf(notesStore.all()) }
    var organizer by remember { mutableStateOf(organizerStore.load()) }
    val rawItems = remember(state.sections) { state.sections.flatMap { it.items } }
    val views = remember(rawItems, organizer, settings.showVideos, settings.hideSmallImages) {
        GalleryContentFilter.views(organizer.shown(rawItems), settings.showVideos, settings.hideSmallImages)
    }
    val items = views.library
    var selection by rememberSaveable(stateSaver = MediaSelectionSaver) { mutableStateOf(MediaSelection()) }
    var history by rememberSaveable(stateSaver = SearchHistorySaver) { mutableStateOf(SearchHistory()) }
    // One that another app asked for comes back with the view model, or not at all.
    val editingSaver = listSaver<MediaItem?, String>(
        save = { item -> item?.takeIf { it != requestedEditor }?.saved().orEmpty() },
        restore = ::restoredItem,
    )
    var editingItem by rememberSaveable(stateSaver = editingSaver) { mutableStateOf(requestedEditor) }
    var videoEditingItem by rememberSaveable(stateSaver = ItemSaver) { mutableStateOf(null) }
    LaunchedEffect(requestedEditor) {
        if (requestedEditor != null) editingItem = requestedEditor
    }
    var message by remember { mutableStateOf<String?>(null) }
    // The message, if it only confirms that something was done: it goes away on its own.
    var confirmation by remember { mutableStateOf<String?>(null) }
    val confirm: (String) -> Unit = {
        message = it
        confirmation = it
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            message = notice
            onNoticeShown()
        }
    }
    // Saved, because the system dialog that decides about it can outlive this activity.
    var pendingExternalRemoval by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRename by rememberSaveable(stateSaver = PendingRenameSaver) { mutableStateOf(null) }
    var albumDialogVisible by rememberSaveable { mutableStateOf(false) }
    var albumName by rememberSaveable { mutableStateOf("") }
    var renamingAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var albumPendingDeletion by rememberSaveable { mutableStateOf<String?>(null) }
    var transferDialogVisible by rememberSaveable { mutableStateOf(false) }
    var transferIsMove by rememberSaveable { mutableStateOf(false) }
    var transferAlbumName by rememberSaveable { mutableStateOf("") }
    // The item of the viewer to transfer, or none for the selection.
    var transferItem by rememberSaveable(stateSaver = ItemSaver) { mutableStateOf(null) }
    val askTransfer: (MediaItem?, Boolean) -> Unit = { item, move ->
        transferItem = item
        transferIsMove = move
        transferAlbumName = ""
        transferDialogVisible = true
    }
    var pendingMove by rememberSaveable(stateSaver = PendingMoveSaver) { mutableStateOf(null) }
    var settingsVisible by rememberSaveable { mutableStateOf(false) }
    var mapVisible by rememberSaveable { mutableStateOf(false) }
    var peopleVisible by rememberSaveable { mutableStateOf(false) }
    var customizing by rememberSaveable { mutableStateOf(false) }
    var cleaning by rememberSaveable { mutableStateOf(false) }
    // Whether a grid on screen is in selection mode, which takes the place of the bottom bar.
    var selecting by remember { mutableStateOf(false) }
    // By uri and saved, so that it survives folding the phone.
    var comparedUris by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    val comparison = comparedUris.mapNotNull { uri -> items.firstOrNull { it.uri == uri } }
    // Where the selection was left from to create something with it.
    var createdFrom by rememberSaveable { mutableStateOf<GalleryDestination?>(null) }
    // What is being made on its own screen, and with which items.
    var creation by rememberSaveable { mutableStateOf<Creation?>(null) }
    var creationSelection by rememberSaveable(stateSaver = MediaSelectionSaver) { mutableStateOf(MediaSelection()) }
    val creationItems = remember(items, creationSelection) { items.filter { creationSelection.contains(it.id) } }
    // What the open picker is for.
    var pickingFor by rememberSaveable { mutableStateOf<Creation?>(null) }
    // The one that an instant photo was asked with.
    var instantTemplate by rememberSaveable { mutableStateOf<InstantTemplate?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    val work = remember { ViewModelProvider(context as ComponentActivity)[CreationWork::class.java] }
    var albumSort by rememberSaveable { mutableStateOf<SortOrder?>(null) }
    val vault = remember { ViewModelProvider(context as ComponentActivity)[VaultViewModel::class.java] }
    LaunchedEffect(vault.extrasVersion) {
        notes = notesStore.all()
        organizer = organizerStore.load()
    }
    var confirmingPrivate by remember { mutableStateOf<List<MediaItem>?>(null) }
    val scope = rememberCoroutineScope()
    val requestLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val moveBatch = pendingMove
        pendingMove = null
        val externalRemoval = pendingExternalRemoval
        pendingExternalRemoval = null
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            externalRemoval?.let(onExternalRemoved)
            val renameFailed = pendingRename?.let { (item, newName) ->
                runCatching { MediaStoreOperations.rename(resolver, item, newName) }.getOrDefault(0) == 0
            } == true
            pendingRename = null
            if (renameFailed) message = context.getString(R.string.rename_failed)
            if (moveBatch != null) {
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            moveBatch.first.sumOf { MediaStoreOperations.moveToAlbum(resolver, it, moveBatch.second) }
                        }
                    }.onSuccess { changed ->
                        organizer = organizer.unassign(moveBatch.first)
                        organizerStore.save(organizer)
                        selection = selection.clear()
                        confirm(resources.getQuantityString(R.plurals.moved_to_album, changed, changed, moveBatch.second.albumName.trim()))
                        onReload()
                    }.onFailure { message = context.getString(R.string.move_failed) }
                }
            } else if (!renameFailed) {
                selection = selection.clear()
                confirm(context.getString(R.string.operation_confirmed))
                onReload()
            }
        } else {
            pendingRename = null
            confirm(context.getString(R.string.operation_cancelled))
        }
    }
    // Every request of this launcher goes through here, because MediaStore may refuse to build any of them.
    val launchRequest: (Int, () -> PendingIntent) -> Unit = { failure, request ->
        try {
            requestLauncher.launch(IntentSenderRequest.Builder(request().intentSender).build())
        } catch (_: RuntimeException) {
            // The answer to a later request must not finish this one.
            pendingMove = null
            pendingRename = null
            pendingExternalRemoval = null
            message = context.getString(failure)
        }
    }
    val share: (List<MediaItem>) -> Unit = { selected ->
        if (selected.isNotEmpty()) {
            context.startActivity(Intent.createChooser(ShareIntents.forItems(selected), context.getString(R.string.share)))
        }
    }
    val trash: (List<MediaItem>) -> Unit = { selected ->
        if (selected.isNotEmpty()) {
            launchRequest(R.string.write_access_failed) {
                MediaStoreRequests.trash(resolver, selected, trashed = !selected.all { it.isTrashed })
            }
        }
    }
    val favorite: (List<MediaItem>) -> Unit = { selected ->
        if (selected.isNotEmpty()) {
            launchRequest(R.string.write_access_failed) {
                MediaStoreRequests.favorite(resolver, selected, favorite = !selected.all { it.isFavorite })
            }
        }
    }
    val delete: (List<MediaItem>) -> Unit = { selected ->
        if (selected.isNotEmpty()) launchRequest(R.string.write_access_failed) { MediaStoreRequests.delete(resolver, selected) }
    }
    val duplicate: (MediaItem) -> Unit = { item ->
        scope.launch {
            runCatching { withContext(Dispatchers.IO) { MediaStoreOperations.duplicate(resolver, item) } }
                .onSuccess {
                    confirm(context.getString(R.string.copy_created))
                    onReload()
                }
                .onFailure { message = context.getString(R.string.duplicate_failed) }
        }
    }
    val exportHdr: (MediaItem) -> Unit = { item ->
        if (item.mimeType.startsWith("image/")) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        UltraHdrExport.save(
                            resolver,
                            item.copy(displayName = hdrName(item.displayName), mimeType = "image/jpeg"),
                            OriginalMedia.canReadLocation(context),
                        )
                    }
                }.onSuccess {
                    confirm(context.getString(R.string.hdr_saved))
                    onReload()
                }.onFailure {
                    message = context.getString(R.string.hdr_export_failed)
                }
            }
        }
    }
    val rename: (MediaItem, String) -> Unit = { item, newName ->
        pendingRename = item to newName
        launchRequest(R.string.rename_failed) { MediaStoreRequests.write(resolver, listOf(item)) }
    }
    val transferToAlbum: (List<MediaItem>, AlbumTransferPlan, Boolean) -> Unit = { selected, plan, move ->
        if (selected.isNotEmpty()) {
            if (move) {
                pendingRename = null
                pendingMove = selected to plan
                launchRequest(R.string.write_access_failed) { MediaStoreRequests.write(resolver, selected) }
            } else {
                scope.launch {
                    runCatching {
                        withContext(Dispatchers.IO) { selected.forEach { MediaStoreOperations.copyToAlbum(resolver, it, plan) } }
                    }.onSuccess {
                        selection = selection.clear()
                        confirm(context.getString(R.string.copied_to_album, plan.albumName.trim()))
                        onReload()
                    }.onFailure { message = context.getString(R.string.copy_failed) }
                }
            }
        }
    }
    val movePrivate: (List<MediaItem>) -> Unit = { selected ->
        if (selected.isNotEmpty()) {
            if (OriginalMedia.canReadLocation(context)) vault.import(selected) else confirmingPrivate = selected
        }
    }
    // Its own launcher: the result of any other request must not decide what happens to the vault copies.
    val vaultRequestLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val confirmed = result.resultCode == Activity.RESULT_OK
        vault.deleteRequestFinished(confirmed)
        // The vault reports a cancellation itself, once rolled back.
        if (confirmed) {
            selection = selection.clear()
            confirm(context.getString(R.string.moved_to_private))
            onCloseViewer()
            onReload()
        }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(vault.pendingImport, lifecycle) {
        if (vault.pendingImport == null) return@LaunchedEffect
        lifecycle.withResumed {
            val import = vault.takePendingImport() ?: return@withResumed
            try {
                val request = MediaStoreRequests.delete(resolver, import.items)
                vaultRequestLauncher.launch(IntentSenderRequest.Builder(request.intentSender).build())
            } catch (_: RuntimeException) {
                vault.deleteRequestFailed()
            }
        }
    }
    // The message, if it tells of a failed attempt to open the vault or to go on from its code. The next attempt
    // makes it old. What is not about an attempt stays, as one may also start by itself when the user returns.
    var failedAttempt by remember { mutableStateOf<String?>(null) }
    // Before the effect of the events, so that it never takes away one that comes with the start of an attempt.
    LaunchedEffect(vault.preparing) {
        if (vault.preparing && message == failedAttempt) message = null
    }
    LaunchedEffect(vault.event) {
        val event = vault.event ?: return@LaunchedEffect
        message = context.getString(event.message)
        if (event.message in VaultConfirmations) confirmation = message
        if (event.message in FailedAttempts) failedAttempt = message
        if (event.reload) onReload()
        vault.eventShown()
    }

    val keyguard = remember { context.getSystemService(android.app.KeyguardManager::class.java) }
    var vaultAuthentication by remember { mutableStateOf<CancellationSignal?>(null) }
    DisposableEffect(Unit) {
        onDispose { vaultAuthentication?.cancel() }
    }

    val openPrivate: () -> Unit = {
        if (!keyguard.isDeviceSecure) {
            message = context.getString(R.string.vault_lock_required)
            failedAttempt = message
        } else {
            vault.requestUnlock()
        }
    }
    LaunchedEffect(vault.gate, lifecycle) {
        if (vault.gate !is VaultGate.Prompt) return@LaunchedEffect
        lifecycle.withResumed {
            val prompt = vault.takePrompt() ?: return@withResumed
            val activity = context as? Activity
            if (activity == null) {
                message = context.getString(R.string.auth_open_failed)
                vault.promptFailed(prompt)
                return@withResumed
            }
            vaultAuthentication?.cancel()
            vaultAuthentication = prompt.cancellation
            VaultAuthenticator(activity).authenticate(
                prompt.cipher,
                prompt.cancellation,
                // Never opens behind another app: if the activity is stopped, once it is back.
                onSuccess = {
                    scope.launch { lifecycle.withResumed { vault.promptSucceeded(prompt) } }
                        .invokeOnCompletion { error -> if (error != null) vault.promptFailed(prompt) }
                },
                onError = { reason ->
                    if (reason != null) {
                        message = context.getString(R.string.vault_unlock_failed, reason)
                        failedAttempt = message
                    }
                    vault.promptFailed(prompt)
                },
            )
        }
    }

    LaunchedEffect(vault.askOnReturn, lifecycle) {
        if (vault.askOnReturn) lifecycle.withResumed { vault.returned() }
    }

    val updateOrganizer: (LibraryOrganizer) -> Unit = {
        organizer = it
        organizerStore.save(it)
        // It follows what is hidden.
        GalleryWidgetProvider.requestRefresh(context)
    }
    // The pins of an earlier version had no order, they were shown by the date of their albums: they start from there.
    LaunchedEffect(organizer.pinsOrdered, items) {
        if (!organizer.pinsOrdered && items.isNotEmpty()) {
            updateOrganizer(organizer.orderPins(AlbumGrouper.group(items).map { it.id }))
        }
    }
    val places = remember { ViewModelProvider(context as ComponentActivity)[PlacesViewModel::class.java] }
    val motionPhotos = remember { ViewModelProvider(context as ComponentActivity)[MotionPhotosViewModel::class.java] }
    val cleanup = remember { ViewModelProvider(context as ComponentActivity)[CleanupViewModel::class.java] }
    // Read again on the way back from the screen that names them.
    val people = remember(peopleVisible, vault.extrasVersion) { PeopleStore(context).assignments() }
    val sections = remember(items, rawItems, people, places.found, motionPhotos.found, settings.memories) {
        AlbumSections.of(
            items, rawItems, people, places.found, withMemories = settings.memories, motionPhotos = motionPhotos.found,
        )
    }
    // A new album starts empty: its name is asked first, and then its photos in the picker of the app.
    var newAlbumFromPicker by rememberSaveable { mutableStateOf(false) }
    var pendingAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    val albumPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val name = pendingAlbum
        pendingAlbum = null
        val data = result.data
        if (name == null || data == null) return@rememberLauncherForActivityResult
        val chosen = items.pickedIn(data)
        if (chosen.isNotEmpty()) {
            updateOrganizer(organizer.assign(chosen, name))
            confirm(context.getString(R.string.album_updated))
        }
    }
    val startCreation: (Creation, List<MediaItem>) -> Unit = { started, chosen ->
        // The work outlives this activity.
        val application = context.applicationContext
        when (started) {
            Creation.EDIT -> editingItem = chosen.single()
            Creation.TRIM -> videoEditingItem = chosen.single()
            Creation.COLLAGE -> work.run(started) {
                withContext(Dispatchers.IO) { CollageRenderer.create(application.contentResolver, chosen) }
            }
            Creation.VIDEO -> work.run(started) { SlideshowVideoExporter(application).save(SlideshowPlan(chosen)) }
            Creation.BATCH, Creation.INSTANT, Creation.SLIDESHOW -> {
                creationSelection = MediaSelection(chosen.map { it.id }.toSet())
                creation = started
            }
        }
    }
    val creationPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val picked = pickingFor
        pickingFor = null
        val chosen = result.data?.let { items.pickedIn(it) }.orEmpty()
        if (picked != null && picked.takes(chosen)) startCreation(picked, picked.of(chosen))
    }
    val create: (Creation, InstantTemplate?, List<MediaItem>) -> Unit = { started, template, selected ->
        val count = template?.photos ?: started.count
        instantTemplate = template
        if (started.of(selected).size in count) {
            startCreation(started, started.of(selected))
        } else {
            pickingFor = started
            creationPicker.launch(
                Intent(context, PickerActivity::class.java)
                    .setType(started.mimeType)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, count.last > 1)
                    .putExtra(PickerActivity.EXTRA_FEWEST, count.first)
                    .putExtra(PickerActivity.EXTRA_MOST, count.last)
                    .putExtra(PickerActivity.EXTRA_ONLY_SHOWN, true),
            )
        }
    }
    LaunchedEffect(work.outcome) {
        val outcome = work.outcome ?: return@LaunchedEffect
        val (saved, failed) = when (outcome.creation) {
            Creation.VIDEO -> R.string.video_saved to R.string.video_export_error
            Creation.INSTANT -> R.string.instant_saved to R.string.instant_error
            else -> R.string.collage_saved to R.string.collage_error
        }
        if (outcome.failure == null) {
            if (creation == outcome.creation) {
                creation = null
                selection = selection.clear()
            }
            confirm(context.getString(saved))
            onReload()
        } else {
            Log.w("GalleryApp", "Cannot save the creation", outcome.failure)
            message = context.getString(failed)
        }
        work.reported()
    }
    LaunchedEffect(work.batch?.finished) {
        if (work.batch?.finished == true) onReload()
    }
    // Keeps where the user was (open album, search) while a viewer or another screen takes the place of the library.
    val browsing = rememberSaveableStateHolder()

    // Before the content, so that the window is already secure when the vault is first drawn.
    SecureWindow(vault.unlocked || vault.gate != null)
    // In the order of the screens below: the ones that are black in any theme are so up to the edges.
    val onBlack = when {
        vault.unlocked -> vault.preview != null
        comparison.size == 2 -> true
        peopleVisible || mapVisible || customizing || settingsVisible || videoEditingItem != null -> false
        else -> editingItem != null || (creation != null && creationItems.isNotEmpty()) || state.viewerItem != null
    }
    SystemBarIcons(onBlack)
    // The one place that asks for it, also to take it back: the system remembers it for the activity, which can be
    // recreated, or killed, with the viewer open.
    val rotating = settings.rotateViewer && when {
        vault.unlocked -> vault.preview != null
        else -> onBlack && state.viewerItem != null && editingItem == null && creation == null
    }
    LaunchedEffect(rotating) {
        (context as? Activity)?.requestedOrientation =
            if (rotating) ActivityInfo.SCREEN_ORIENTATION_SENSOR else ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(if (onBlack) Color.Black else MaterialTheme.colorScheme.background)
            .systemBarsPadding(),
    ) {
        val expanded = maxWidth >= 600.dp
        val withPanel = expanded && settings.sidePanel
        val selectedItems = items.filter { selection.contains(it.id) }
        val selectionActions = SelectionActions(
            onCompare = { selected -> comparedUris = selected.map { it.uri } },
            onCreate = {
                createdFrom = state.destination
                onDestination(GalleryDestination.Create)
            },
            onBatch = { create(Creation.BATCH, null, selectedItems) },
            onPrint = { item ->
                printImage(context, item)
                    .onFailure { message = context.getString(R.string.print_failed) }
            },
            onSelecting = { selecting = it },
        )
        val createAlbum = {
            newAlbumFromPicker = false
            renamingAlbum = null
            albumName = ""
            albumDialogVisible = true
        }
        val openSearch = {
            // One that was taken to Create would go on out of sight.
            selection = selection.clear()
            searching = true
        }
        val closeSearch = {
            searching = false
            browsing.removeState(SEARCH_STATE)
        }
        when {
            vault.unlocked -> PrivateVaultScreen(vault)
            comparison.size == 2 -> OnDark {
                CompareScreen(comparison[0], comparison[1]) { comparedUris = emptyList() }
            }
            peopleVisible -> {
                BackHandler { peopleVisible = false }
                PeopleScreen(
                    items = items,
                    onClose = { peopleVisible = false },
                    onOpen = {
                        peopleVisible = false
                        onOpen(libraryRequest(it, views))
                    },
                )
            }
            mapVisible -> {
                BackHandler { mapVisible = false }
                MapScreen(
                    items = items,
                    places = places,
                    onClose = { mapVisible = false },
                    onOpen = {
                        mapVisible = false
                        onOpen(libraryRequest(it, views))
                    },
                )
            }
            customizing -> {
                BackHandler { customizing = false }
                val unnamed = stringResource(R.string.unnamed_album)
                CustomizeAlbumsScreen(
                    albums = remember(items, unnamed) { AlbumGrouper.group(items, unnamed) },
                    listed = remember(rawItems, organizer, unnamed) { AlbumGrouper.group(organizer.listed(rawItems), unnamed) },
                    pinned = organizer.pinnedBuckets,
                    hidden = organizer.hiddenBuckets,
                    onTogglePin = { updateOrganizer(organizer.togglePinned(it)) },
                    onOrder = { updateOrganizer(organizer.orderPins(it)) },
                    onRestore = { updateOrganizer(organizer.copy(pinnedBuckets = emptyList())) },
                    onToggleHidden = { updateOrganizer(organizer.toggleHidden(it)) },
                    onClose = { customizing = false },
                )
            }
            settingsVisible -> {
                BackHandler { settingsVisible = false }
                SettingsScreen(
                    settings = settings,
                    hiddenAlbums = organizer.hiddenBuckets,
                    onSettings = onSettings,
                    onUnhideAlbum = { updateOrganizer(organizer.toggleHidden(it)) },
                    onLink = { link ->
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                            .onFailure { message = context.getString(R.string.no_compatible_app) }
                    },
                    onClose = { settingsVisible = false },
                )
            }
            videoEditingItem != null -> VideoEditorScreen(
                item = requireNotNull(videoEditingItem),
                onClose = { videoEditingItem = null },
                onSaved = {
                    videoEditingItem = null
                    selection = selection.clear()
                    confirm(context.getString(R.string.trim_saved))
                    onReload()
                },
            )
            editingItem != null -> {
                val edited = requireNotNull(editingItem)
                OnDark {
                    EditorScreen(
                        item = edited,
                        onClose = {
                            // With another photo already requested, the close was meant for the one it replaces.
                            if (currentRequestedEditor()?.let { it.uri != edited.uri } != true) {
                                editingItem = null
                                onRequestedEditorClosed()
                            }
                        },
                        onSaved = {
                            editingItem = null
                            onRequestedEditorClosed()
                            selection = selection.clear()
                            confirm(context.getString(R.string.edit_copy_saved))
                            onReload()
                        },
                        isReplaced = { currentRequestedEditor()?.let { it.uri != edited.uri } == true },
                        // Another item is being edited by now: report, and leave its editor alone.
                        onSavedInBackground = { error ->
                            if (error == null) {
                                confirm(context.getString(R.string.edit_copy_saved))
                                onReload()
                            } else {
                                Log.w("GalleryApp", "Cannot save the edited copy", error)
                                message = context.getString(R.string.save_failed)
                            }
                        },
                    )
                }
            }
            creation != null && creationItems.isNotEmpty() -> OnDark {
                when (creation) {
                    Creation.BATCH -> BatchEditorScreen(
                        items = creationItems,
                        batch = work.batch,
                        onSave = { edit ->
                            val application = context.applicationContext
                            work.startBatch(creationItems) { ImageEditorRenderer.save(application, it, edit) }
                        },
                        onCancel = work::cancelBatch,
                        onFinished = {
                            work.closeBatch()
                            creation = null
                            selection = selection.clear()
                        },
                        onClose = { creation = null },
                    )
                    Creation.INSTANT -> InstantFilmScreen(
                        items = creationItems,
                        saving = work.running == Creation.INSTANT,
                        onSave = { print ->
                            val application = context.applicationContext
                            work.run(Creation.INSTANT) {
                                withContext(Dispatchers.IO) { InstantFilm.save(application.contentResolver, print) }
                            }
                        },
                        onClose = { creation = null },
                        chosen = instantTemplate,
                    )
                    else -> Slideshow(creationItems, stringResource(R.string.instant_slideshow), settings.slideshowSeconds) {
                        creation = null
                    }
                }
            }
            state.viewerItem != null -> ViewerSavedState(owner = viewerStateKey) {
                val opened = requireNotNull(state.viewerItem)
                val sourceItems = when (val source = state.viewerSource) {
                    ViewerSource.Timeline -> views.timeline
                    ViewerSource.Library -> items
                    ViewerSource.Searchable -> views.searchable
                    ViewerSource.Favorites -> favoriteItems
                    ViewerSource.Trash -> trashItems
                    ViewerSource.External -> state.externalItems
                    ViewerSource.Creations -> sections.creations
                    ViewerSource.MotionPhotos -> sections.motionPhotos
                    is ViewerSource.Album -> remember(items, source) {
                        AlbumGrouper.group(items).firstOrNull { it.id == source.id }?.items.orEmpty()
                    }
                }
                // An album is paged in the order its grid shows.
                val order = albumSort
                val viewerItems = when (state.viewerSource) {
                    is ViewerSource.Album, ViewerSource.Favorites, ViewerSource.Trash, ViewerSource.Creations,
                    ViewerSource.MotionPhotos ->
                        remember(sourceItems, order) { order?.let { sortMediaItems(sourceItems, it) } ?: sourceItems }
                    else -> sourceItems
                }
                val expectExternalRemoval: (List<MediaItem>) -> Unit = {
                    if (state.viewerSource == ViewerSource.External) pendingExternalRemoval = it.single().uri
                }
                // Another app can open something else over an open viewer, which is then a new one.
                key(state.viewerSource, opened.uri) {
                    OnDark {
                        MediaViewer(
                            items = viewerItems,
                            initialItem = opened,
                            onClose = onCloseViewer,
                            onShare = share,
                            onFavorite = favorite,
                            onPrivate = movePrivate,
                            onTrash = {
                                // Restoring does not take the item away.
                                if (!it.single().isTrashed) expectExternalRemoval(it)
                                trash(it)
                            },
                            onDelete = {
                                expectExternalRemoval(it)
                                delete(it)
                            },
                            // The editor takes the place of the viewer, which comes back on the item it is opened with.
                            onEdit = {
                                onOpen(ViewerRequest(it, state.viewerSource))
                                editingItem = it
                            },
                            onEditVideo = {
                                onOpen(ViewerRequest(it, state.viewerSource))
                                videoEditingItem = it
                            },
                            onDuplicate = duplicate,
                            onExportHdr = exportHdr,
                            onRename = rename,
                            onMove = { askTransfer(it, true) },
                            onCopy = { askTransfer(it, false) },
                            onMessage = { message = it },
                            slideshowSeconds = settings.slideshowSeconds,
                            autoplayVideos = settings.autoplayVideos,
                            // What the library shows is always there. Another app may hand over anything.
                            isInMediaStore = { state.viewerSource != ViewerSource.External || it.isInMediaStore },
                            slideshowPaused = transferDialogVisible || confirmingPrivate != null || vault.importing != null,
                            notes = notes,
                            onSaveNote = { item, note ->
                                notesStore.set(item.uri, note)
                                notes = notesStore.all()
                                confirm(context.getString(if (note.isBlank()) R.string.note_deleted else R.string.note_saved))
                            },
                        )
                    }
                }
            }
            // Under the viewer, which comes back to it.
            cleaning -> browsing.SaveableStateProvider(CLEANUP_STATE) {
                CleanupScreen(
                    cleanup = cleanup,
                    items = items,
                    onTrash = trash,
                    onOpen = { onOpen(libraryRequest(it, views)) },
                    onClose = {
                        cleaning = false
                        browsing.removeState(CLEANUP_STATE)
                    },
                )
            }
            searching -> browsing.SaveableStateProvider(SEARCH_STATE) {
                BackHandler(onBack = closeSearch)
                LaunchedEffect(items) { places.find(items) }
                TimelineScreen(
                    title = stringResource(R.string.search),
                    items = views.searchable,
                    notes = notes,
                    expanded = expanded,
                    selection = selection,
                    onSelection = { selection = it },
                    onOpen = { onOpen(libraryRequest(it, views)) },
                    onRetry = onRetry,
                    onShare = share,
                    onTrash = trash,
                    onFavorite = favorite,
                    onDelete = delete,
                    onCreateAlbum = createAlbum,
                    onMoveToAlbum = { askTransfer(null, true) },
                    onCopyToAlbum = { askTransfer(null, false) },
                    onPrivate = movePrivate,
                    onMap = { mapVisible = true },
                    onPeople = { peopleVisible = true },
                    onSettings = { settingsVisible = true },
                    selectionActions = selectionActions.copy(
                        onCreate = {
                            closeSearch()
                            selectionActions.onCreate()
                        },
                    ),
                    search = SearchHeader(
                        onBack = closeSearch,
                        people = remember(people, views.searchable) {
                            val uris = views.searchable.mapTo(HashSet()) { it.uri }
                            people.filterValues { assigned -> assigned.any { it in uris } }
                        },
                        albums = remember(views.searchable) { AlbumGrouper.group(views.searchable).map { it.name }.filter { it.isNotBlank() }.distinct() },
                        places = sections.places,
                        placesProgress = { places.progress },
                    ),
                    history = history,
                    onHistory = { history = it },
                )
            }
            else -> browsing.SaveableStateProvider("library") {
                var panelOpen by rememberSaveable { mutableStateOf(true) }
                var requestedAlbum by rememberSaveable { mutableStateOf<Long?>(null) }
                val origin = createdFrom
                if (state.destination == GalleryDestination.Create && origin != null && selection.count > 0) {
                    BackHandler { onDestination(origin) }
                }
                if (state.destination == GalleryDestination.Memories) {
                    BackHandler { onDestination(GalleryDestination.Albums) }
                }
                val library: @Composable (Modifier) -> Unit = { modifier ->
                    Box(modifier = modifier) {
                        val contentState = when {
                            state.permissionDenied -> 0
                            isLoading -> 1
                            loadError != null -> 2
                            else -> 3
                        }
                        Crossfade(targetState = contentState, label = "content") { cs ->
                            when (cs) {
                                0 -> PermissionState(onRetry)
                                1 -> LoadingState()
                                2 -> ErrorState(loadError ?: "", onRetry)
                                else -> GalleryContent(
                                state = state,
                                items = items,
                                notes = notes,
                                views = views,
                                favoriteItems = favoriteItems,
                                trashItems = trashItems,
                                expanded = expanded,
                                withPanel = withPanel,
                                selection = selection,
                                selectedItems = selectedItems,
                                onSearch = openSearch,
                                onSelection = { selection = it },
                                onOpen = onOpen,
                                onRetry = onRetry,
                                onShare = share,
                                onTrash = trash,
                                onFavorite = favorite,
                                onDelete = delete,
                                onNewAlbum = {
                                    newAlbumFromPicker = true
                                    renamingAlbum = null
                                    albumName = ""
                                    albumDialogVisible = true
                                },
                                pinnedAlbums = organizer.pinnedBuckets,
                                onTogglePin = { updateOrganizer(organizer.togglePinned(it)) },
                                onCreateAlbum = createAlbum,
                                onMoveToAlbum = { askTransfer(null, true) },
                                onCopyToAlbum = { askTransfer(null, false) },
                                creating = work.running,
                                onCreate = { started, template -> create(started, template, selectedItems) },
                                slideshowSeconds = settings.slideshowSeconds,
                                onHideAlbum = { updateOrganizer(organizer.toggleHidden(it)) },
                                customAlbumNames = organizer.customAlbums.values.toSet(),
                                onRenameAlbum = {
                                    renamingAlbum = it
                                    albumName = it
                                    albumDialogVisible = true
                                },
                                onDeleteAlbum = { albumPendingDeletion = it },
                                onPrivate = movePrivate,
                                onOpenPrivate = openPrivate.takeIf { settings.privateEntry },
                                onMap = { mapVisible = true },
                                onPeople = { peopleVisible = true },
                                onSettings = { settingsVisible = true },
                                onMemories = { onDestination(GalleryDestination.Memories) }.takeIf { settings.memories },
                                selectionActions = selectionActions,
                                albumSort = albumSort,
                                defaultSort = settings.sortOrder,
                                onAlbumSort = { albumSort = it },
                                sections = sections,
                                onFindSections = {
                                    places.find(items)
                                    motionPhotos.find()
                                },
                                grid = settings.albumGrid,
                                onGrid = { onSettings(settings.copy(albumGrid = it)) },
                                onCustomize = { customizing = true },
                                onCleanup = { cleaning = true },
                                requestedAlbum = requestedAlbum,
                                onAlbumRequestHandled = { requestedAlbum = null },
                            )
                            }
                        }
                    }
                }
                // The library is called from one place for both widths: from two, folding the phone would lose what is saved in it.
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        if (withPanel) {
                            val unnamed = stringResource(R.string.unnamed_album)
                            GallerySidePanel(
                                selected = state.destination.section,
                                open = panelOpen,
                                // The pinned ones, or all of them while none is.
                                albums = remember(items, unnamed, organizer.pinnedBuckets) {
                                    val all = AlbumGrouper.group(items, unnamed)
                                    all.pinned(organizer.pinnedBuckets).ifEmpty { all }
                                },
                                onToggle = { panelOpen = !panelOpen },
                                onDestination = onDestination,
                                onAlbum = {
                                    requestedAlbum = it
                                    onDestination(GalleryDestination.Albums)
                                },
                            )
                        }
                        library(Modifier.weight(1f).fillMaxHeight())
                    }
                    if (!withPanel && !selecting) GalleryBottomBar(
                        selected = state.destination.section,
                        onDestination = onDestination,
                        onSearch = openSearch,
                    )
                }
            }
        }
        if (transferDialogVisible) {
            val dialog = @Composable {
                AlertDialog(
                    onDismissRequest = { transferDialogVisible = false },
                    title = { Text(stringResource(if (transferIsMove) R.string.move_to_album else R.string.copy_to_album)) },
                    text = {
                        OutlinedTextField(
                            value = transferAlbumName,
                            onValueChange = { transferAlbumName = it },
                            label = { Text(stringResource(R.string.album_name_label)) },
                            singleLine = true,
                        )
                    },
                    confirmButton = {
                        TextButton(
                            enabled = transferAlbumName.isNotBlank(),
                            onClick = {
                                runCatching { AlbumTransferPlan(transferAlbumName) }
                                    .onSuccess { plan ->
                                        transferToAlbum(transferItem?.let(::listOf) ?: selectedItems, plan, transferIsMove)
                                        transferDialogVisible = false
                                    }
                                    .onFailure { message = context.getString(R.string.invalid_album_name) }
                            },
                        ) { Text(stringResource(if (transferIsMove) R.string.move else R.string.copy)) }
                    },
                    dismissButton = { TextButton(onClick = { transferDialogVisible = false }) { Text(stringResource(R.string.cancel)) } },
                )
            }
            // As the other dialogs of the viewer.
            if (transferItem != null) OnDark(dialog) else dialog()
        }
        if (albumDialogVisible) {
            AlertDialog(
                onDismissRequest = { albumDialogVisible = false },
                title = { Text(stringResource(if (renamingAlbum == null) R.string.new_album else R.string.rename_item)) },
                text = {
                    OutlinedTextField(
                        value = albumName,
                        onValueChange = { albumName = it },
                        label = { Text(stringResource(R.string.album_name_label)) },
                        singleLine = true,
                    )
                },
                confirmButton = {
                    TextButton(
                        enabled = albumName.isNotBlank(),
                        onClick = {
                            val previousName = renamingAlbum
                            if (previousName == null && newAlbumFromPicker) {
                                pendingAlbum = albumName.trim()
                                albumPicker.launch(
                                    Intent(context, PickerActivity::class.java)
                                        .setType("*/*")
                                        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true),
                                )
                            } else {
                                updateOrganizer(
                                    if (previousName == null) organizer.assign(selectedItems, albumName)
                                    else organizer.renameAlbum(previousName, albumName),
                                )
                                selection = selection.clear()
                                confirm(context.getString(R.string.album_updated))
                            }
                            albumName = ""
                            renamingAlbum = null
                            albumDialogVisible = false
                        },
                    ) { Text(stringResource(if (renamingAlbum == null) R.string.create else R.string.save)) }
                },
                dismissButton = { TextButton(onClick = { albumDialogVisible = false }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        albumPendingDeletion?.let { album ->
            AlertDialog(
                onDismissRequest = { albumPendingDeletion = null },
                title = { Text(stringResource(R.string.delete_album)) },
                text = { Text(stringResource(R.string.delete_album_confirm, album)) },
                confirmButton = {
                    TextButton(onClick = {
                        updateOrganizer(organizer.deleteAlbum(album))
                        albumPendingDeletion = null
                        confirm(context.getString(R.string.album_deleted))
                    }) { Text(stringResource(R.string.delete)) }
                },
                dismissButton = { TextButton(onClick = { albumPendingDeletion = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        confirmingPrivate?.let { selected ->
            AlertDialog(
                onDismissRequest = { confirmingPrivate = null },
                title = { Text(stringResource(R.string.move_to_private)) },
                text = { Text(stringResource(R.string.vault_location_warning)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirmingPrivate = null
                        vault.import(selected)
                    }) { Text(stringResource(R.string.move)) }
                },
                dismissButton = { TextButton(onClick = { confirmingPrivate = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        VaultImportDialog(vault)
        VaultGateDialog(vault)
        message?.let {
            MessageBar(
                message = it,
                fades = it == confirmation,
                onDismiss = { message = null },
                modifier = Modifier.align(Alignment.BottomCenter).padding(20.dp),
            )
        }
    }
}

/** A message at the bottom. One that fades goes away on its own, the rest wait to be closed. */
@Composable
internal fun MessageBar(message: String, fades: Boolean, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val accessibility = LocalAccessibilityManager.current
    if (fades) {
        LaunchedEffect(message) {
            // Longer, or for good, for whoever asked Android for more time to read.
            delay(
                accessibility?.calculateRecommendedTimeoutMillis(
                    MESSAGE_MILLIS, containsText = true, containsControls = true,
                ) ?: MESSAGE_MILLIS,
            )
            onDismiss()
        }
    }
    Snackbar(
        modifier = modifier,
        dismissAction = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.close)) } },
    ) { Text(message) }
}

private const val MESSAGE_MILLIS = 4_000L

private const val ALBUMS_STATE = "albums"
private const val SEARCH_STATE = "search"
private const val CLEANUP_STATE = "cleanup"

/** What came back from the picker of the app, as the library has it. */
private fun List<MediaItem>.pickedIn(data: Intent): List<MediaItem> {
    val picked = data.clipData?.let { clip -> (0 until clip.itemCount).mapTo(HashSet()) { clip.getItemAt(it).uri.toString() } }
        ?: setOfNotNull(data.data?.toString())
    return filter { it.uri in picked }
}

private val SearchHistorySaver = listSaver<SearchHistory, String>(save = { it.entries }, restore = { SearchHistory(it) })

/** Folding the phone recreates the activity. A huge selection is dropped: the saved state has a size limit. */
internal val MediaSelectionSaver = Saver<MediaSelection, LongArray>(
    save = { selection -> selection.ids.takeIf { it.size <= MAX_SAVED_SELECTION }?.toLongArray() },
    restore = { MediaSelection(it.toSet()) },
)
private const val MAX_SAVED_SELECTION = 10_000

private val VaultConfirmations =
    setOf(R.string.vault_item_deleted, R.string.vault_item_restored, R.string.vault_code_replaced)

private val FailedAttempts = setOf(
    R.string.vault_lock_required,
    R.string.vault_open_failed,
    R.string.vault_prompt_expired,
    R.string.vault_setup_failed,
    R.string.vault_code_replace_failed,
    R.string.vault_code_unsure,
)

/**
 * Opens an item of the whole library without swiping into hidden videos, unless it is one of them. Chosen once,
 * when the item is opened, so the list does not change when that item leaves it.
 */
private fun libraryRequest(item: MediaItem, views: LibraryViews) = ViewerRequest(
    item,
    when {
        views.timeline.any { it.uri == item.uri } -> ViewerSource.Timeline
        views.searchable.any { it.uri == item.uri } -> ViewerSource.Searchable
        else -> ViewerSource.Library
    },
)

/**
 * Keeps what [content] saves apart for each [owner], the process that saved it. A viewer that was open when the
 * process died is not reopened, so its page and video speed must not reach the next one. They are dropped here:
 * saved values that nobody reads would be carried into every later save.
 */
@Composable
private fun ViewerSavedState(owner: String, content: @Composable () -> Unit) {
    val holder = rememberSaveableStateHolder()
    var savedOwner by rememberSaveable { mutableStateOf(owner) }
    if (savedOwner != owner) {
        holder.removeState(savedOwner)
        savedOwner = owner
    }
    holder.SaveableStateProvider(owner, content)
}

@Composable
private fun GalleryContent(
    state: GalleryUiState,
    items: List<MediaItem>,
    notes: Map<String, String>,
    views: LibraryViews,
    favoriteItems: List<MediaItem>,
    trashItems: List<MediaItem>,
    expanded: Boolean,
    withPanel: Boolean,
    selection: MediaSelection,
    selectedItems: List<MediaItem>,
    onSearch: () -> Unit,
    onSelection: (MediaSelection) -> Unit,
    onOpen: (ViewerRequest) -> Unit,
    onRetry: () -> Unit,
    onShare: (List<MediaItem>) -> Unit,
    onTrash: (List<MediaItem>) -> Unit,
    onFavorite: (List<MediaItem>) -> Unit,
    onDelete: (List<MediaItem>) -> Unit,
    onCreateAlbum: () -> Unit,
    onMoveToAlbum: () -> Unit,
    onCopyToAlbum: () -> Unit,
    creating: Creation?,
    onCreate: (Creation, InstantTemplate?) -> Unit,
    slideshowSeconds: Int,
    onHideAlbum: (Long) -> Unit,
    customAlbumNames: Set<String>,
    onRenameAlbum: (String) -> Unit,
    onDeleteAlbum: (String) -> Unit,
    onPrivate: (List<MediaItem>) -> Unit,
    onOpenPrivate: (() -> Unit)?,
    onMap: () -> Unit,
    onPeople: () -> Unit,
    onSettings: () -> Unit,
    onMemories: (() -> Unit)?,
    requestedAlbum: Long?,
    onAlbumRequestHandled: () -> Unit,
    onNewAlbum: () -> Unit,
    pinnedAlbums: List<Long>,
    onTogglePin: (Long) -> Unit,
    selectionActions: SelectionActions,
    albumSort: SortOrder?,
    defaultSort: SortOrder,
    onAlbumSort: (SortOrder) -> Unit,
    sections: AlbumSections,
    onFindSections: () -> Unit,
    grid: AlbumGrid,
    onGrid: (AlbumGrid) -> Unit,
    onCustomize: () -> Unit,
    onCleanup: () -> Unit,
) {
    // Keeps the open album while its selection is taken to Create, so that going back finds it.
    val albumsState = rememberSaveableStateHolder()
    val destination = state.destination
    val selected = selection.count > 0
    LaunchedEffect(destination) {
        val creating = destination == GalleryDestination.Create && selected
        if (destination != GalleryDestination.Albums && !creating) albumsState.removeState(ALBUMS_STATE)
    }
    when (destination) {
        GalleryDestination.Photos -> TimelineScreen(
            title = stringResource(R.string.photos),
            // Without the panel the bottom bar is where search starts.
            onSearch = if (withPanel) onSearch else null,
            items = views.timeline,
            notes = notes,
            expanded = expanded,
            selection = selection,
            onSelection = onSelection,
            onOpen = { onOpen(ViewerRequest(it, ViewerSource.Timeline)) },
            onRetry = onRetry,
            onShare = onShare,
            onTrash = onTrash,
            onFavorite = onFavorite,
            onDelete = onDelete,
            onCreateAlbum = onCreateAlbum,
            onMoveToAlbum = onMoveToAlbum,
            onCopyToAlbum = onCopyToAlbum,
            onPrivate = onPrivate,
            onMap = onMap,
            onPeople = onPeople,
            onSettings = onSettings,
            selectionActions = selectionActions,
        )
        GalleryDestination.Albums -> albumsState.SaveableStateProvider(ALBUMS_STATE) {
            LaunchedEffect(items) { onFindSections() }
            AlbumsScreen(
                items = items,
                favoriteItems = favoriteItems,
                trashItems = trashItems,
                expanded = expanded,
                selection = selection,
                onSelection = onSelection,
                onOpen = onOpen,
                onRetry = onRetry,
                onShare = onShare,
                onTrash = onTrash,
                onFavorite = onFavorite,
                onDelete = onDelete,
                onCreateAlbum = onCreateAlbum,
                onMoveToAlbum = onMoveToAlbum,
                onCopyToAlbum = onCopyToAlbum,
                onHideAlbum = onHideAlbum,
                customAlbumNames = customAlbumNames,
                onRenameAlbum = onRenameAlbum,
                onDeleteAlbum = onDeleteAlbum,
                onPrivate = onPrivate,
                onOpenPrivate = onOpenPrivate,
                onMap = onMap,
                onPeople = onPeople,
                onSettings = onSettings,
                onMemories = onMemories,
                requestedAlbum = requestedAlbum,
                onAlbumRequestHandled = onAlbumRequestHandled,
                onNewAlbum = onNewAlbum,
                pinnedAlbums = pinnedAlbums,
                onTogglePin = onTogglePin,
                selectionActions = selectionActions,
                albumSort = albumSort,
                defaultSort = defaultSort,
                onAlbumSort = onAlbumSort,
                sections = sections,
                grid = grid,
                onGrid = onGrid,
                onCustomize = onCustomize,
                onCleanup = onCleanup,
            )
        }
        GalleryDestination.Memories -> MemoriesScreen(items, { onOpen(libraryRequest(it, views)) }, slideshowSeconds)
        GalleryDestination.Create -> CreateScreen(
            selectedItems = selectedItems,
            running = creating,
            onCreate = onCreate,
            onMap = onMap,
            onPeople = onPeople,
            onSettings = onSettings,
        )
    }
}

@Composable
internal fun DestinationTitle(title: String) {
    Text(
        text = title,
        color = MaterialTheme.colorScheme.onBackground,
        style = MaterialTheme.typography.headlineLarge,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 18.dp, bottom = 12.dp),
    )
}

@Composable
internal fun LoadingState() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Text(stringResource(R.string.loading), modifier = Modifier.padding(top = 18.dp))
    }
}

@Composable
internal fun PermissionState(onRetry: () -> Unit) = MessageDestination(
    stringResource(R.string.permission_title),
    stringResource(R.string.permission_message),
    stringResource(R.string.retry),
    onRetry,
)

@Composable
internal fun ErrorState(message: String, onRetry: () -> Unit) = MessageDestination(
    stringResource(R.string.app_name), message, stringResource(R.string.retry), onRetry,
)

@Composable
internal fun EmptyState(title: String, message: String, onRetry: (() -> Unit)?) =
    MessageDestination(title, message, onRetry?.let { stringResource(R.string.retry) }, onRetry)

@Composable
internal fun MessageDestination(
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        Text(
            message,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 12.dp),
        )
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.padding(top = 18.dp)) {
                Text(actionLabel)
            }
        }
    }
}

private fun hdrName(name: String): String {
    val dot = name.lastIndexOf('.')
    return if (dot > 0) "${name.substring(0, dot)}-hdr${name.substring(dot)}" else "$name-hdr.jpg"
}

internal val ItemSaver = listSaver<MediaItem?, String>(
    save = { it?.saved().orEmpty() },
    restore = ::restoredItem,
)

// Both wait for an answer of the system, and the activity can be recreated in the meantime.
private val PendingRenameSaver = listSaver<Pair<MediaItem, String>?, String>(
    save = { pending -> pending?.let { (item, newName) -> item.saved() + newName }.orEmpty() },
    restore = { saved -> restoredItem(saved) to saved.last() },
)

private val PendingMoveSaver = listSaver<Pair<List<MediaItem>, AlbumTransferPlan>?, String>(
    save = { pending ->
        pending?.takeIf { it.first.size <= MAX_SAVED_ITEMS }
            ?.let { (items, plan) -> listOf(plan.albumName) + items.flatMap { it.saved() } }.orEmpty()
    },
    restore = { saved -> saved.drop(1).chunked(SAVED_ITEM_FIELDS).map(::restoredItem) to AlbumTransferPlan(saved.first()) },
)

private const val SAVED_ITEM_FIELDS = 6

/** The system closes an app that saves too much state. */
private const val MAX_SAVED_ITEMS = 500

// With the date, which a copy of the item keeps, and the duration, which a trim needs.
private fun MediaItem.saved() = listOf(
    id.toString(), uri, displayName, mimeType, dateTakenMillis?.toString().orEmpty(), durationMillis?.toString().orEmpty(),
)

private fun restoredItem(saved: List<String>) = MediaItem(
    saved[0].toLong(), saved[1], saved[2], saved[3], saved[4].toLongOrNull(), durationMillis = saved[5].toLongOrNull(),
)
