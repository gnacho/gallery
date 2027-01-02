package app.galeria.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.print.PrintManager
import android.widget.ImageView
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.print.PrintHelper
import app.galeria.R
import app.galeria.data.MediaDetails
import app.galeria.data.MediaDetailsReader
import app.galeria.data.PlaceNames
import app.galeria.data.OriginalMedia
import app.galeria.data.MediaLocationReader
import app.galeria.data.MediaItem
import app.galeria.data.MotionPhotoReader
import app.galeria.data.MotionVideo
import app.galeria.data.PlaybackSpeed
import app.galeria.data.RenamePlan
import app.galeria.data.TrashRetention
import app.galeria.data.TrashRetentionReader
import app.galeria.data.isInMediaStore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@SuppressLint("LocalContextGetResourceValueCall")
@Composable
internal fun MediaViewer(
    items: List<MediaItem>,
    initialItem: MediaItem,
    onClose: () -> Unit,
    onShare: (List<MediaItem>) -> Unit,
    onFavorite: (List<MediaItem>) -> Unit,
    onTrash: (List<MediaItem>) -> Unit,
    onDelete: (List<MediaItem>) -> Unit,
    onEdit: (MediaItem) -> Unit,
    onEditVideo: (MediaItem) -> Unit,
    onDuplicate: (MediaItem) -> Unit,
    onExportHdr: (MediaItem) -> Unit,
    onRename: (MediaItem, String) -> Unit,
    onPrivate: (List<MediaItem>) -> Unit,
    onMessage: (String) -> Unit,
    onMove: (MediaItem) -> Unit = {},
    onCopy: (MediaItem) -> Unit = {},
    slideshowSeconds: Int = 4,
    autoplayVideos: Boolean = false,
    /** Something that asks about an item is drawn over the viewer. */
    slideshowPaused: Boolean = false,
    /** Where it is false, the actions that change, move or delete the item are not offered. */
    isInMediaStore: (MediaItem) -> Boolean = { true },
    notes: Map<String, String> = emptyMap(),
    onSaveNote: (MediaItem, String) -> Unit = { _, _ -> },
) {
    BackHandler(onBack = onClose)
    val context = LocalContext.current
    val pages = rememberSaveable(saver = ViewerPages.saver(items)) { ViewerPages(items, initialItem.uri) }
    // Before anything below reads the page, so that no frame pairs the new list with the old page.
    pages.follow(items)
    val pager = pages.pager
    val item = pages.current
    if (item == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }
    val inMediaStore = isInMediaStore(item)
    // By item: a value that outlives the process must not open another item in one of these modes.
    var detailsVisible by key(initialItem.uri) { rememberSaveable { mutableStateOf(false) } }
    var playing by key(initialItem.uri) { rememberSaveable { mutableStateOf(false) } }
    var comparing by key(initialItem.uri) { rememberSaveable { mutableStateOf(false) } }
    // By item too: an action chosen for one, or what was typed for it, must not reach the one that takes its place.
    var moreVisible by key(item.uri) { rememberSaveable { mutableStateOf(false) } }
    var renameVisible by key(item.uri) { rememberSaveable { mutableStateOf(false) } }
    var noteVisible by key(item.uri) { rememberSaveable { mutableStateOf(false) } }
    var noteValue by key(item.uri) { rememberSaveable { mutableStateOf("") } }
    BackHandler(enabled = detailsVisible) { detailsVisible = false }
    var motionPlaying by key(item.uri) { rememberSaveable { mutableStateOf(false) } }
    BackHandler(enabled = motionPlaying) { motionPlaying = false }
    // Not resumed is behind a system dialog, such as the one that asks to delete.
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val paused by rememberUpdatedState(
        slideshowPaused || moreVisible || detailsVisible || renameVisible || noteVisible || motionPlaying ||
            !lifecycleState.isAtLeast(Lifecycle.State.RESUMED),
    )
    // Measured, because it follows the font scale and the labels.
    var actionBarHeightPx by remember { mutableIntStateOf(0) }
    val actionBarHeight = if (detailsVisible) 0.dp else with(LocalDensity.current) { actionBarHeightPx.toDp() }
    val scope = rememberCoroutineScope()
    // The pager does not wrap.
    val hasNext = pager.currentPage < pages.items.lastIndex
    val showComparison = comparing && hasNext
    // Dropped, not only hidden: a list that grows again must not bring compare mode back.
    LaunchedEffect(hasNext) { if (!hasNext) comparing = false }
    // The one zoomed photo of the pager, by URI. Every other page is at 1x.
    val zoom = remember(comparing) { mutableStateOf<Pair<String, ViewerTransform>?>(null) }
    val zoomedUri by remember(zoom) { derivedStateOf { zoom.value?.first } }
    LaunchedEffect(zoomedUri) {
        // Zooming locks the pager, so it must not stay halfway through a transition.
        val page = pages.items.indexOfFirst { it.uri == zoomedUri }
        if (page >= 0) pager.scrollToPage(page)
    }
    val settledUri = pages.items.getOrNull(pager.settledPage)?.uri
    LaunchedEffect(settledUri) { if (zoomedUri != settledUri) zoom.value = null }
    // Only of the photo that stays on screen, and never in the way of showing it. Read again if its file changes.
    val settledItem = pages.items.getOrNull(pager.settledPage)
    val settledMotion by produceState<Pair<String, MotionVideo>?>(null, settledUri, settledItem?.sizeBytes) {
        value = settledItem?.takeIf { it.mimeType.startsWith("image/") }?.let { photo ->
            withContext(Dispatchers.IO) { MotionPhotoReader.read(context.contentResolver, Uri.parse(photo.uri)) }
                ?.let { photo.uri to it }
        }
    }
    val motion = settledMotion?.takeIf { it.first == item.uri && !showComparison }?.second
    // The settled item, unlike the current one, does not change halfway through the transition.
    LaunchedEffect(playing, settledUri, zoomedUri) {
        while (playing && zoomedUri == null && pages.items.isNotEmpty()) {
            // Not a key of the effect, which would cancel a transition halfway.
            snapshotFlow { paused }.first { !it }
            val interrupted = withTimeoutOrNull(slideshowSeconds * 1000L) { snapshotFlow { paused }.first { it } }
            if (interrupted != null) continue
            if (pager.isScrollInProgress) {
                // Never take over a swipe: let it settle and give the photo a whole interval.
                snapshotFlow { pager.isScrollInProgress }.first { !it }
                continue
            }
            try {
                pager.animateScrollToPage((pager.currentPage + 1) % pages.items.size)
            } catch (_: CancellationException) {
                // A touch interrupts the transition but not the slideshow.
                currentCoroutineContext().ensureActive()
            }
        }
    }
    val enterAlpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enterAlpha.animateTo(1f, tween(220)) }
    Column(modifier = Modifier.fillMaxSize().graphicsLayer { alpha = enterAlpha.value }.background(Color.Black)) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (showComparison) {
                Row(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) { ComparePane(item, actionBarHeight) }
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        ComparePane(pages.items[pager.currentPage + 1], actionBarHeight)
                    }
                }
            } else {
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    userScrollEnabled = zoomedUri == null,
                    // A page that only changes its number keeps its video player.
                    key = { pages.items[it].uri },
                ) { page ->
                    val uri = pages.items[page].uri
                    // In one box: the pager puts what a page has side by side.
                    Box {
                        ViewerPage(
                            item = pages.items[page],
                            isCurrent = page == pager.currentPage,
                            actionBarHeight = actionBarHeight,
                            autoplay = autoplayVideos,
                            transform = { zoom.value?.takeIf { it.first == uri }?.second ?: ViewerTransform() },
                            onTransform = {
                                if (it.isZoomed) zoom.value = uri to it else if (zoom.value?.first == uri) zoom.value = null
                            },
                        )
                        if (motion != null && motionPlaying && uri == item.uri) {
                            MotionPlayer(
                                uri = uri,
                                motion = motion,
                                onEnd = { motionPlaying = false },
                                onError = {
                                    motionPlaying = false
                                    onMessage(context.getString(R.string.motion_photo_failed))
                                },
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                    .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundButton(GalleryIcons.Back, stringResource(R.string.back), onClick = onClose)
                ViewerTitle(item, Modifier.weight(1f).padding(horizontal = 10.dp))
                if (showComparison) {
                    RoundButton(GalleryIcons.Compare, stringResource(R.string.end_compare)) { comparing = false }
                }
                Box {
                    RoundButton(GalleryIcons.More, stringResource(R.string.more)) { moreVisible = true }
                    DropdownMenu(expanded = moreVisible, onDismissRequest = { moreVisible = false }) {
                        val isImage = item.mimeType.startsWith("image/")
                        // Albums are of the library, and what is in the trash is not in it.
                        if (inMediaStore && !item.isTrashed) {
                            MenuAction(R.string.move) { moreVisible = false; onMove(item) }
                        }
                        if (!item.isTrashed) {
                            MenuAction(R.string.copy) { moreVisible = false; onCopy(item) }
                        }
                        MenuAction(if (notes[item.uri].isNullOrEmpty()) R.string.add_note else R.string.edit_note) {
                            moreVisible = false
                            noteValue = notes[item.uri].orEmpty()
                            noteVisible = true
                        }
                        // Comparing stops it, and there is no pager for it to move.
                        if (!showComparison) {
                            MenuAction(if (playing) R.string.stop_slideshow else R.string.slideshow) {
                                moreVisible = false
                                playing = !playing
                                // Open, they would keep it waiting.
                                detailsVisible = false
                            }
                        }
                        if (isImage) {
                            MenuAction(R.string.print) {
                                moreVisible = false
                                printImage(context, item).onFailure { onMessage(context.getString(R.string.print_failed)) }
                            }
                        }
                        if (inMediaStore) {
                            MenuAction(R.string.rename_item) { moreVisible = false; renameVisible = true }
                        }
                        if (isImage) {
                            MenuAction(R.string.set_wallpaper) {
                                moreVisible = false
                                runCatching {
                                    val uri = Uri.parse(item.uri)
                                    val intent = android.app.WallpaperManager.getInstance(context)
                                        .getCropAndSetWallpaperIntent(uri)
                                    context.startActivity(intent)
                                }.onFailure { onMessage(context.getString(R.string.wallpaper_failed)) }
                            }
                        }
                        if (hasNext && !comparing) {
                            MenuAction(R.string.compare_next) {
                                moreVisible = false
                                comparing = true
                                playing = false
                                detailsVisible = false
                            }
                        }
                        MenuAction(R.string.open_with) {
                            moreVisible = false
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(Uri.parse(item.uri), item.mimeType)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(Intent.createChooser(intent, context.getString(R.string.open_with))) }
                                .onFailure { onMessage(context.getString(R.string.no_compatible_app)) }
                        }
                        MenuAction(R.string.duplicate) { moreVisible = false; onDuplicate(item) }
                        if (isImage) {
                            MenuAction(R.string.export_hdr) { moreVisible = false; onExportHdr(item) }
                        }
                        if (inMediaStore) {
                            MenuAction(R.string.move_to_private) { moreVisible = false; onPrivate(listOf(item)) }
                            MenuAction(R.string.delete_permanently) { moreVisible = false; onDelete(listOf(item)) }
                        }
                    }
                }
            }
            if (motion != null && !detailsVisible) {
                // It tells a motion photo from the rest, and plays it.
                Button(
                    onClick = { motionPlaying = !motionPlaying },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.9f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                    contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = actionBarHeight).heightIn(min = 48.dp),
                ) {
                    Icon(if (motionPlaying) GalleryIcons.Photo else GalleryIcons.Video, null)
                    Text(
                        stringResource(if (motionPlaying) R.string.motion_photo_stop else R.string.motion_photo_play),
                        modifier = Modifier.padding(start = ButtonDefaults.IconSpacing),
                    )
                }
            }
            if (!detailsVisible) {
                ViewerBar(
                    item = item,
                    inMediaStore = inMediaStore,
                    onShare = { onShare(listOf(item)) },
                    onFavorite = { onFavorite(listOf(item)) },
                    onEdit = { if (item.mimeType.startsWith("video/")) onEditVideo(item) else onEdit(item) },
                    onDetails = { detailsVisible = true },
                    onTrash = { onTrash(listOf(item)) },
                    modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { actionBarHeightPx = it.height },
                )
            }
        }
        if (detailsVisible) {
            MediaDetailsPanel(
                item = item,
                note = notes[item.uri],
                onClose = { detailsVisible = false },
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer),
            )
        }
    }
    if (noteVisible) {
        AlertDialog(
            onDismissRequest = { noteVisible = false },
            title = { Text(stringResource(R.string.note)) },
            text = {
                OutlinedTextField(
                    value = noteValue,
                    onValueChange = { noteValue = it },
                    label = { Text(stringResource(R.string.searchable_text)) },
                    minLines = 2,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    noteVisible = false
                    onSaveNote(item, noteValue)
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { noteVisible = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (renameVisible) {
        key(item.uri) {
            RenameDialog(
                name = item.displayName,
                onDismiss = { renameVisible = false },
                onRename = {
                    renameVisible = false
                    onRename(item, it)
                },
            )
        }
    }
}

/** When the item was taken. The name of the file is in the details. */
@Composable
private fun ViewerTitle(item: MediaItem, modifier: Modifier) {
    val locale = LocalConfiguration.current.locales[0]
    val taken = remember(item.dateTakenMillis) {
        item.dateTakenMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()) }
    }
    val context = LocalContext.current
    val place by produceState<String?>(null, item.uri, item.sizeBytes) {
        value = null
        value = withContext(Dispatchers.IO) { placeOf(context, item) }
    }
    val style = MaterialTheme.typography.titleMedium
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier = modifier.semantics { this[ViewerItemKey] = item.displayName }) {
        val title = taken?.let {
            val long = it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale))
            // One line also on a folded phone.
            if (measurer.measure(long, style).size.width <= constraints.maxWidth) long
            else it.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
        } ?: stringResource(R.string.undated)
        Column {
            Text(title, color = Color.White, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val time = taken?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale))
            listOfNotNull(time, place).takeIf { it.isNotEmpty() }?.let {
                Text(
                    it.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun placeOf(context: Context, item: MediaItem): String? = runCatching {
    val original = item.isInMediaStore && OriginalMedia.canReadLocation(context)
    MediaLocationReader(context.contentResolver, original).read(listOf(item)).firstOrNull()
        ?.let { PlaceNames.get(context).nearest(it.latitude, it.longitude)?.name }
}.getOrNull()

/** The floating actions of the viewer: share and delete apart, at both sides of the rest. */
@Composable
internal fun ViewerBar(
    item: MediaItem,
    inMediaStore: Boolean,
    onShare: () -> Unit,
    onFavorite: () -> Unit,
    onEdit: () -> Unit,
    onDetails: () -> Unit,
    onTrash: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = floatingColor.copy(alpha = 0.9f)
    Row(
        modifier = modifier.testTag(VIEWER_BAR_TAG).padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FloatingButton(GalleryIcons.Share, stringResource(R.string.share), color, onShare)
        FloatingBar(Modifier.weight(1f, fill = false).widthIn(max = 260.dp), color) {
            if (inMediaStore) {
                BarAction(
                    icon = if (item.isFavorite) GalleryIcons.Favorite else GalleryIcons.FavoriteBorder,
                    label = stringResource(R.string.favorite),
                    description = if (item.isFavorite) stringResource(R.string.remove_favorite) else null,
                    onClick = onFavorite,
                )
            }
            val isVideo = item.mimeType.startsWith("video/")
            BarAction(GalleryIcons.Edit, stringResource(if (isVideo) R.string.trim else R.string.edit), onClick = onEdit)
            BarAction(GalleryIcons.Details, stringResource(R.string.details), onClick = onDetails)
        }
        if (inMediaStore) {
            FloatingButton(
                if (item.isTrashed) GalleryIcons.Restore else GalleryIcons.Delete,
                stringResource(if (item.isTrashed) R.string.restore else R.string.delete),
                color,
                onTrash,
            )
        }
    }
}

/** Asks for a name without its extension, which the file keeps. */
@Composable
private fun RenameDialog(name: String, onDismiss: () -> Unit, onRename: (String) -> Unit) {
    val original = RenamePlan.baseName(name)
    var value by rememberSaveable(stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(original, TextRange(0, original.length)))
    }
    val valid = RenamePlan.isValid(name, value.text)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_item)) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(stringResource(R.string.name)) },
                singleLine = true,
                isError = !valid,
                supportingText = if (valid || value.text.isBlank()) null else {
                    { Text(stringResource(R.string.invalid_name)) }
                },
                modifier = Modifier.focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                // The same name is not worth asking the system for.
                onClick = { if (value.text.trim() == original) onDismiss() else onRename(value.text.trim()) },
            ) { Text(stringResource(R.string.accept)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * The list on screen together with the page of it that is current. The current item is always read from both,
 * so there is no copy of it that could be left behind when the list changes.
 */
private class ViewerPages(initialItems: List<MediaItem>, private val initialPage: Int?) {
    constructor(items: List<MediaItem>, uri: String) :
        this(items, items.indexOfFirst { it.uri == uri }.takeIf { it >= 0 })

    var items by mutableStateOf(initialItems)
        private set
    val pager = PagerState(currentPage = initialPage ?: 0) { items.size }

    /** None when the item to open is not in the list: the viewer closes rather than show one nobody opened. */
    val current: MediaItem? get() = if (initialPage == null) null else items.getOrNull(pager.currentPage)

    /** Stays on the current item or, when it is gone, moves to the first one after it that is left. */
    fun follow(updated: List<MediaItem>) {
        if (updated === items) return
        val page = pager.currentPage
        val updatedPages = updated.withIndex().associate { (index, item) -> item.uri to index }
        val target = items.drop(page).firstNotNullOfOrNull { updatedPages[it.uri] }
            ?: page.coerceIn(0, updated.lastIndex.coerceAtLeast(0))
        // The pager also remembers the item of its page, and goes back to it when it is measured again after comparing.
        val replaced = items.getOrNull(page)?.uri != updated.getOrNull(target)?.uri
        items = updated
        if (target != page || replaced) pager.requestScrollToPage(target)
    }

    companion object {
        /** The page is only for an item that is gone when the state is restored. */
        fun saver(items: List<MediaItem>) = listSaver<ViewerPages, Any>(
            save = { listOf(it.current?.uri.orEmpty(), it.pager.currentPage) },
            restore = { (uri, page) ->
                val found = items.indexOfFirst { it.uri == uri }
                ViewerPages(items, if (found >= 0) found else (page as Int).coerceIn(0, items.lastIndex.coerceAtLeast(0)))
            },
        )
    }
}

/** Exposes the zoom of an image page to UI tests. Accessibility services ignore custom keys. */
internal val ViewerTransformKey = SemanticsPropertyKey<ViewerTransform>("ViewerTransform")

/** Tells UI tests the name of the current item, as the title is only its date. */
internal val ViewerItemKey = SemanticsPropertyKey<String>("ViewerItem")

internal const val VIEWER_BAR_TAG = "viewer_bar"

internal fun printImage(context: Context, item: MediaItem) = runCatching {
    PrintHelper(context).apply {
        scaleMode = PrintHelper.SCALE_MODE_FIT
        printBitmap(item.displayName, Uri.parse(item.uri))
    }
}

/** Two items picked in a grid, side by side, each with its own zoom. */
@Composable
internal fun CompareScreen(first: MediaItem, second: MediaItem, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        Row(modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) { ComparePane(first, 0.dp) }
            Box(modifier = Modifier.weight(1f).fillMaxHeight()) { ComparePane(second, 0.dp) }
        }
        IconButton(onClick = onClose, modifier = Modifier.padding(10.dp)) {
            Icon(GalleryIcons.Close, stringResource(R.string.end_compare), tint = Color.White)
        }
    }
}

@Composable
private fun ComparePane(item: MediaItem, actionBarHeight: Dp) {
    val transform = remember(item.uri) { mutableStateOf(ViewerTransform()) }
    ViewerPage(
        item = item,
        isCurrent = true,
        actionBarHeight = actionBarHeight,
        autoplay = false,
        transform = { transform.value },
        onTransform = { transform.value = it },
    )
}

@Composable
private fun ViewerPage(
    item: MediaItem,
    isCurrent: Boolean,
    actionBarHeight: Dp,
    autoplay: Boolean,
    transform: () -> ViewerTransform,
    onTransform: (ViewerTransform) -> Unit,
) {
    if (item.mimeType.startsWith("video/")) {
        VideoPlayer(item, isCurrent, actionBarHeight, autoplay)
    } else {
        ZoomableBox(item, transform, onTransform) { onDecoded ->
            if (item.mimeType == "image/gif" || item.mimeType == "image/webp") {
                AnimatedImage(item, onDecoded)
            } else {
                FullResImage(item, modifier = Modifier.fillMaxSize(), onDecoded = onDecoded)
            }
        }
    }
}

@Composable
private fun ZoomableBox(
    item: MediaItem,
    transform: () -> ViewerTransform,
    onTransform: (ViewerTransform) -> Unit,
    content: @Composable (onDecoded: (Size) -> Unit) -> Unit,
) {
    var viewport by remember { mutableStateOf(Size.Zero) }
    var decodedSize by remember(item.uri) { mutableStateOf<Size?>(null) }
    // Until the image is decoded a placeholder fills the whole page.
    val contentSize = decodedSize?.let { fittedSize(it, viewport) } ?: viewport
    val currentContentSize by rememberUpdatedState(contentSize)
    LaunchedEffect(item.uri, viewport, contentSize) {
        onTransform(transform().clampedTo(viewport, contentSize))
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewport = it.toSize() }
            .semantics { this[ViewerTransformKey] = transform() }
            .pointerInput(item.uri) {
                detectZoomGestures(
                    isZoomed = { transform().isZoomed },
                    onZoom = { factor, focus ->
                        onTransform(transform().zoomBy(factor, focus, size.toSize(), currentContentSize))
                    },
                    onPan = { delta -> onTransform(transform().panBy(delta, size.toSize(), currentContentSize)) },
                    onPinchEnd = { onTransform(transform().snapped()) },
                    onDoubleTap = { tap ->
                        onTransform(transform().toggleZoom(tap, size.toSize(), currentContentSize))
                    },
                )
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = transform().scale
                    scaleY = transform().scale
                    translationX = transform().offsetX
                    translationY = transform().offsetY
                },
            contentAlignment = Alignment.Center,
        ) {
            content { decodedSize = it }
        }
    }
}

/**
 * Pinch, pan and double tap for a page inside a pager. The stock transformable modifier also
 * consumes one-finger drags at 1x, which would block the pager; here those are left untouched.
 * The stock tap detector takes a quick flick that nobody consumes for a tap, so taps are told
 * apart here too.
 */
private suspend fun PointerInputScope.detectZoomGestures(
    isZoomed: () -> Boolean,
    onZoom: (factor: Float, focus: Offset) -> Unit,
    onPan: (delta: Offset) -> Unit,
    onPinchEnd: () -> Unit,
    onDoubleTap: (Offset) -> Unit,
) {
    var lastTapMillis: Long? = null
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val sinceLastTap = lastTapMillis?.let { down.uptimeMillis - it }
        lastTapMillis = null
        var pinched = false
        var moved = false
        var cancelled = false
        var dragged = Offset.Zero
        do {
            val event = awaitPointerEvent()
            val pressed = event.changes.count { it.pressed }
            if (pressed > 1) {
                pinched = true
                val focus = event.calculateCentroid(useCurrent = false)
                if (focus.isSpecified) {
                    onZoom(event.calculateZoom(), focus)
                    onPan(event.calculatePan())
                }
                event.changes.forEach { it.consume() }
            } else if (pressed == 0) {
                // A cancelled gesture ends with a consumed release.
                cancelled = event.changes.any { it.isConsumed }
            } else {
                val pan = event.calculatePan()
                dragged += pan
                if (dragged.getDistance() > viewConfiguration.touchSlop) moved = true
                // The finger left over from a pinch must not swipe the pager, even back at 1x.
                if (pinched || (moved && isZoomed())) {
                    onPan(pan)
                    event.changes.forEach { it.consume() }
                }
            }
        } while (pressed > 0)
        if (pinched) {
            onPinchEnd()
        } else if (!moved && !cancelled && !down.isConsumed) {
            // The pager consumes the press that stops it, which is not a tap on the photo.
            val doubleTapWindow = viewConfiguration.doubleTapMinTimeMillis..viewConfiguration.doubleTapTimeoutMillis
            if (sinceLastTap != null && sinceLastTap in doubleTapWindow) {
                onDoubleTap(down.position)
            } else {
                lastTapMillis = currentEvent.changes.first().uptimeMillis
            }
        }
    }
}

private fun videoPlayer(
    context: Context,
    uri: String,
    positionMillis: Long = 0,
    playWhenReady: Boolean = false,
    speed: Float = 1f,
    motion: MotionVideo? = null,
): ExoPlayer = ExoPlayer.Builder(context).apply { if (motion != null) setMediaSourceFactory(motionSource(context, motion)) }.build().apply {
    // Before it can play, or a restored video would start at normal speed.
    setPlaybackSpeed(speed)
    setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.parse(uri)), positionMillis)
    this.playWhenReady = playWhenReady
    prepare()
}

/** Reads the player when the state is saved, because nothing reports the position while it advances. */
private fun videoPlayerSaver(context: Context, uri: String, motion: MotionVideo? = null) = listSaver<ExoPlayer, Any>(
    save = { listOf(it.currentPosition, it.playWhenReady, it.playbackParameters.speed) },
    restore = { (position, playWhenReady, speed) ->
        videoPlayer(context, uri, position as Long, playWhenReady as Boolean, speed as Float, motion)
    },
)

/** Gives the player only the video of the photo, as if it were a file of its own. */
@androidx.annotation.OptIn(UnstableApi::class)
private fun motionSource(context: Context, motion: MotionVideo) = DefaultMediaSourceFactory(
    ResolvingDataSource.Factory(DefaultDataSource.Factory(context)) { asked ->
        val left = motion.length - asked.position
        if (left <= 0) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        asked.buildUpon()
            .setPosition(motion.offset + asked.position)
            .setLength(if (asked.length == C.LENGTH_UNSET.toLong()) left else minOf(left, asked.length))
            .build()
    },
)

/** The video of a motion photo, once, over the photo. */
@Composable
private fun MotionPlayer(uri: String, motion: MotionVideo, onEnd: () -> Unit, onError: () -> Unit) {
    val context = LocalContext.current
    val player = rememberSaveable(saver = videoPlayerSaver(context, uri, motion)) {
        videoPlayer(context, uri, playWhenReady = true, motion = motion)
    }
    var ratio by remember { mutableFloatStateOf(1f) }
    // Until then the photo is seen through it.
    var started by remember { mutableStateOf(false) }
    val ended by rememberUpdatedState(onEnd)
    val failed by rememberUpdatedState(onError)
    DisposableEffect(player) {
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.height > 0) ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }

            override fun onRenderedFirstFrame() {
                started = true
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) ended()
            }

            override fun onPlayerError(error: PlaybackException) = failed()
        })
        onDispose { player.release() }
    }
    ReleaseOnStop(player) { ended() }
    Box(
        modifier = Modifier.fillMaxSize().background(if (started) Color.Black else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(
            factory = { TextureView(it).apply { isOpaque = false } },
            update = { player.setVideoTextureView(it) },
            modifier = Modifier.aspectRatio(ratio),
        )
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoPlayer(item: MediaItem, isCurrent: Boolean, actionBarHeight: Dp, autoplay: Boolean) {
    val context = LocalContext.current
    // key() and not an input of rememberSaveable: a restored value is not checked against inputs, and the pager
    // saves page state by index, so another video at this index would inherit the playback.
    val player = key(item.uri) {
        rememberSaveable(saver = videoPlayerSaver(context, item.uri)) { videoPlayer(context, item.uri) }
    }
    var speed by remember(player) { mutableFloatStateOf(player.playbackParameters.speed) }
    DisposableEffect(player) {
        // The player has its own speed menu.
        player.addListener(object : Player.Listener {
            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                speed = playbackParameters.speed
            }
        })
        onDispose { player.release() }
    }
    ReleaseOnStop(player) { player.pause() }
    // Saved, so that a video paused by hand does not start again when the phone is folded.
    var started by key(item.uri) { rememberSaveable { mutableStateOf(false) } }
    LaunchedEffect(player, isCurrent) {
        if (!isCurrent) player.pause() else if (autoplay && !started) player.play()
        started = isCurrent
    }
    // Unlike a photo, a video has controls at the bottom, and the action bar would cover them.
    Column(modifier = Modifier.fillMaxSize().padding(bottom = actionBarHeight)) {
        AndroidView(
            factory = { viewContext -> PlayerView(viewContext).apply { this.player = player } },
            update = { it.player = player },
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
        TextButton(
            onClick = { player.setPlaybackSpeed(PlaybackSpeed.next(speed)) },
            colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) { Text(stringResource(R.string.speed_x, speed)) }
    }
}

@Composable
private fun AnimatedImage(item: MediaItem, onDecoded: (Size) -> Unit) {
    val context = LocalContext.current
    val drawable by produceState<Drawable?>(initialValue = null, item.uri) {
        value = runCatching {
            withContext(Dispatchers.IO) {
                val source = ImageDecoder.createSource(context.contentResolver, Uri.parse(item.uri))
                ImageDecoder.decodeDrawable(source)
            }
        }.getOrNull()
    }
    LaunchedEffect(drawable) {
        drawable?.let { onDecoded(Size(it.intrinsicWidth.toFloat(), it.intrinsicHeight.toFloat())) }
    }
    DisposableEffect(drawable) {
        (drawable as? AnimatedImageDrawable)?.start()
        onDispose { (drawable as? AnimatedImageDrawable)?.stop() }
    }
    if (drawable != null) {
        AndroidView(
            factory = { ImageView(it).apply { scaleType = ImageView.ScaleType.FIT_CENTER } },
            update = { it.setImageDrawable(drawable) },
            modifier = Modifier.fillMaxSize(),
        )
    } else {
        MediaImage(item, modifier = Modifier.fillMaxSize())
    }
}

@Composable
internal fun MediaDetailsPanel(
    item: MediaItem,
    modifier: Modifier = Modifier,
    note: String? = null,
    onClose: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val details by produceState<MediaDetails?>(initialValue = null, item.uri) {
        value = runCatching {
            withContext(Dispatchers.IO) { MediaDetailsReader.read(context, item) }
        }.getOrNull()
    }
    val retention by produceState<TrashRetention?>(initialValue = null, item.uri, item.isTrashed) {
        if (item.isTrashed) {
            value = runCatching {
                withContext(Dispatchers.IO) {
                    TrashRetentionReader.read(context.contentResolver, android.net.Uri.parse(item.uri), System.currentTimeMillis())
                }
            }.getOrNull()
        }
    }
    LazyColumn(modifier = modifier.fillMaxWidth(), contentPadding = PaddingValues(20.dp)) {
        item {
            Row(modifier = Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.details), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (onClose != null) {
                    IconButton(onClick = onClose) { Icon(GalleryIcons.Close, stringResource(R.string.close_details)) }
                }
            }
            if (!note.isNullOrEmpty()) DetailRow(stringResource(R.string.note), note)
            DetailRow(
                stringResource(R.string.date),
                item.dateTakenMillis?.let {
                    Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.LONG, FormatStyle.SHORT).withLocale(locale))
                } ?: stringResource(R.string.undated),
            )
            DetailRow(stringResource(R.string.name), item.displayName)
            details?.camera?.let { DetailRow(stringResource(R.string.camera), it) }
            DetailRow(stringResource(R.string.type), item.mimeType.substringAfter('/').removePrefix("x-").uppercase(Locale.ROOT))
            if (item.width > 0 && item.height > 0) DetailRow(stringResource(R.string.dimensions), "${item.width} x ${item.height}")
            DetailRow(stringResource(R.string.size), formatBytes(item.sizeBytes))
            DetailRow(stringResource(R.string.file_location), details?.path ?: item.uri)
            item.durationMillis?.let { DetailRow(stringResource(R.string.duration), "${it / 1000} s") }
            item.bucketName?.let { DetailRow(stringResource(R.string.album), it) }
            retention?.let {
                DetailRow(
                    stringResource(R.string.trash_retention),
                    if (it.expired) stringResource(R.string.expired_mediastore) else pluralStringResource(R.plurals.days_remaining, it.remainingDays, it.remainingDays),
                )
            }
        }
        details?.entries?.let { entries -> items(entries) { DetailRow(it.label, it.value) } }
        details?.let { value ->
            value.place?.let { item { DetailRow(stringResource(R.string.place), it) } }
            if (value.latitude != null && value.longitude != null) {
                item { DetailRow(stringResource(R.string.coordinates), "${value.latitude}, ${value.longitude}") }
            }
            if (value.histogram.any { it > 0 }) {
                item { Histogram(value.histogram) }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.42f).padding(end = 8.dp))
        Text(value, modifier = Modifier.weight(0.58f))
    }
}

@Composable
private fun Histogram(values: IntArray) {
    val maximum = values.max().coerceAtLeast(1)
    val color = LocalContentColor.current
    Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text(stringResource(R.string.histogram), style = MaterialTheme.typography.titleMedium)
        Canvas(modifier = Modifier.fillMaxWidth().height(110.dp).padding(top = 8.dp)) {
            val barWidth = size.width / values.size
            values.forEachIndexed { index, value ->
                val height = size.height * value.toFloat() / maximum
                drawLine(
                    color = color,
                    start = Offset(index * barWidth, size.height),
                    end = Offset(index * barWidth, size.height - height),
                    strokeWidth = barWidth.coerceAtLeast(1f),
                )
            }
        }
    }
}

internal fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.ROOT, "%.2f GB", bytes / 1073741824.0)
    bytes >= 1024L * 1024L -> String.format(Locale.ROOT, "%.2f MB", bytes / 1048576.0)
    bytes >= 1024L -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
