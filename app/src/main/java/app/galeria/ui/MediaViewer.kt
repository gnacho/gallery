package app.galeria.ui

import java.time.format.FormatStyle
import androidx.compose.ui.platform.LocalConfiguration
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.print.PrintManager
import android.widget.ImageView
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.print.PrintHelper
import app.galeria.R
import app.galeria.data.MediaDetails
import app.galeria.data.MediaDetailsReader
import app.galeria.data.MediaItem
import app.galeria.data.PlaybackSpeed
import app.galeria.data.TrashRetention
import app.galeria.data.TrashRetentionReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
private fun ViewerAction(icon: ImageVector, label: String, description: String = label, onClick: () -> Unit) {
    TextButton(onClick = onClick, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, description)
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@SuppressLint("LocalContextGetResourceValueCall")
@OptIn(ExperimentalMaterial3Api::class)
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
    slideshowSeconds: Int = 4,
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
    var detailsVisible by remember { mutableStateOf(false) }
    // By item: an action chosen for one, or what was typed for it, must not reach the one that takes its place.
    var moreVisible by remember(item.uri) { mutableStateOf(false) }
    var renameVisible by remember(item.uri) { mutableStateOf(false) }
    var noteVisible by remember(item.uri) { mutableStateOf(false) }
    var noteValue by remember(item.uri) { mutableStateOf("") }
    var renameValue by remember(item.uri) { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    // Not resumed is behind a system dialog, such as the one that asks to delete.
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val paused by rememberUpdatedState(
        slideshowPaused || moreVisible || detailsVisible || renameVisible || noteVisible ||
            !lifecycleState.isAtLeast(Lifecycle.State.RESUMED),
    )
    // By item: a value that outlives the process must not open another item in compare mode.
    var comparing by key(initialItem.uri) { rememberSaveable { mutableStateOf(false) } }
    // Measured, because it follows the font scale and the labels.
    var actionBarHeightPx by remember { mutableIntStateOf(0) }
    val actionBarHeight = with(LocalDensity.current) { actionBarHeightPx.toDp() }
    val scope = rememberCoroutineScope()
    // The pager does not wrap.
    val hasNext = pager.currentPage < pages.items.lastIndex
    val showComparison = comparing && hasNext
    // Dropped, not only hidden: a list that grows again must not bring compare mode back.
    LaunchedEffect(hasNext) { if (!hasNext) comparing = false }
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(item, locale) {
        item.dateTakenMillis?.let {
            Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT).withLocale(locale))
        }
    }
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
    Box(modifier = Modifier.fillMaxSize().graphicsLayer { alpha = enterAlpha.value }.background(Color.Black)) {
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
                ViewerPage(
                    item = pages.items[page],
                    isCurrent = page == pager.currentPage,
                    actionBarHeight = actionBarHeight,
                    transform = { zoom.value?.takeIf { it.first == uri }?.second ?: ViewerTransform() },
                    onTransform = {
                        if (it.isZoomed) zoom.value = uri to it else if (zoom.value?.first == uri) zoom.value = null
                    },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter)
                .background(Color(0x99000000)).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(GalleryIcons.Back, stringResource(R.string.back)) }
            Column(modifier = Modifier.weight(1f)) {
                Text(item.displayName, color = Color.White, maxLines = 1, style = MaterialTheme.typography.titleMedium)
                date?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (showComparison) {
                IconButton(onClick = { comparing = false }) { Icon(GalleryIcons.Compare, stringResource(R.string.end_compare)) }
            } else {
                TextButton(
                    onClick = { detailsVisible = true },
                    colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
                ) { Text(stringResource(R.string.details)) }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)
                .onSizeChanged { actionBarHeightPx = it.height }
                .background(Color(0x99000000)).padding(8.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ViewerAction(GalleryIcons.Share, stringResource(R.string.share)) { onShare(listOf(item)) }
            if (inMediaStore) {
                ViewerAction(
                    icon = if (item.isFavorite) GalleryIcons.Favorite else GalleryIcons.FavoriteBorder,
                    label = stringResource(R.string.favorite),
                    description = stringResource(if (item.isFavorite) R.string.remove_favorite else R.string.favorite),
                ) { onFavorite(listOf(item)) }
            }
            if (item.mimeType.startsWith("image/")) {
                ViewerAction(GalleryIcons.Edit, stringResource(R.string.edit)) { onEdit(item) }
            }
            if (item.mimeType.startsWith("video/")) {
                ViewerAction(GalleryIcons.Edit, stringResource(R.string.trim)) { onEditVideo(item) }
            }
            if (inMediaStore) {
                ViewerAction(GalleryIcons.Delete, if (item.isTrashed) stringResource(R.string.restore) else stringResource(R.string.delete)) {
                    onTrash(listOf(item))
                }
            }
            Box {
                ViewerAction(GalleryIcons.More, stringResource(R.string.more)) { moreVisible = true }
                DropdownMenu(expanded = moreVisible, onDismissRequest = { moreVisible = false }) {
                    // Comparing stops it, and there is no pager for it to move.
                    if (!showComparison) {
                        DropdownMenuItem(
                            text = { Text(stringResource(if (playing) R.string.stop_slideshow else R.string.slideshow)) },
                            leadingIcon = { Icon(GalleryIcons.Slideshow, null) },
                            onClick = {
                                playing = !playing
                                moreVisible = false
                            },
                        )
                    }
                    if (hasNext && !comparing) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.compare_next)) },
                            leadingIcon = { Icon(GalleryIcons.Compare, null) },
                            onClick = {
                                comparing = true
                                playing = false
                                moreVisible = false
                            },
                        )
                    }
                    if (item.mimeType.startsWith("image/")) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.set_wallpaper)) },
                            leadingIcon = { Icon(GalleryIcons.Wallpaper, null) },
                            onClick = {
                                moreVisible = false
                                runCatching {
                                    val uri = Uri.parse(item.uri)
                                    val intent = android.app.WallpaperManager.getInstance(context)
                                        .getCropAndSetWallpaperIntent(uri)
                                    context.startActivity(intent)
                                }.onFailure { onMessage(context.getString(R.string.wallpaper_failed)) }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.print)) },
                            leadingIcon = { Icon(GalleryIcons.Print, null) },
                            onClick = {
                                moreVisible = false
                                printImage(context, item).onFailure { onMessage(context.getString(R.string.print_failed)) }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.export_hdr)) },
                            leadingIcon = { Icon(GalleryIcons.Slideshow, null) },
                            onClick = {
                                moreVisible = false
                                onExportHdr(item)
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.open_with)) },
                        onClick = {
                            moreVisible = false
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(Uri.parse(item.uri), item.mimeType)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(Intent.createChooser(intent, context.getString(R.string.open_with))) }
                                .onFailure { onMessage(context.getString(R.string.no_compatible_app)) }
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.duplicate)) },
                        onClick = {
                            moreVisible = false
                            onDuplicate(item)
                        },
                    )
                    if (inMediaStore) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rename)) },
                            onClick = {
                                moreVisible = false
                                renameValue = item.displayName
                                renameVisible = true
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.edit_note)) },
                        onClick = {
                            moreVisible = false
                            noteValue = notes[item.uri].orEmpty()
                            noteVisible = true
                        },
                    )
                    if (inMediaStore) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.move_to_private)) },
                            leadingIcon = { Icon(GalleryIcons.Private, null) },
                            onClick = {
                                moreVisible = false
                                onPrivate(listOf(item))
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete_permanently)) },
                            onClick = {
                                moreVisible = false
                                onDelete(listOf(item))
                            },
                        )
                    }
                }
            }
        }
    }
    if (detailsVisible) {
        ModalBottomSheet(onDismissRequest = { detailsVisible = false }) {
            MediaDetailsPanel(item)
        }
    }
    if (noteVisible) {
        AlertDialog(
            onDismissRequest = { noteVisible = false },
            title = { Text(stringResource(R.string.note_title)) },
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
        AlertDialog(
            onDismissRequest = { renameVisible = false },
            title = { Text(stringResource(R.string.rename)) },
            text = {
                OutlinedTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it },
                    label = { Text(stringResource(R.string.name)) },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameValue.isNotBlank(),
                    onClick = {
                        renameVisible = false
                        onRename(item, renameValue.trim())
                    },
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { renameVisible = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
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
        transform = { transform.value },
        onTransform = { transform.value = it },
    )
}

@Composable
private fun ViewerPage(
    item: MediaItem,
    isCurrent: Boolean,
    actionBarHeight: Dp,
    transform: () -> ViewerTransform,
    onTransform: (ViewerTransform) -> Unit,
) {
    if (item.mimeType.startsWith("video/")) {
        VideoPlayer(item, isCurrent, actionBarHeight)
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
): ExoPlayer = ExoPlayer.Builder(context).build().apply {
    // Before it can play, or a restored video would start at normal speed.
    setPlaybackSpeed(speed)
    setMediaItem(androidx.media3.common.MediaItem.fromUri(Uri.parse(uri)), positionMillis)
    this.playWhenReady = playWhenReady
    prepare()
}

/** Reads the player when the state is saved, because nothing reports the position while it advances. */
private fun videoPlayerSaver(context: Context, uri: String) = listSaver<ExoPlayer, Any>(
    save = { listOf(it.currentPosition, it.playWhenReady, it.playbackParameters.speed) },
    restore = { (position, playWhenReady, speed) ->
        videoPlayer(context, uri, position as Long, playWhenReady as Boolean, speed as Float)
    },
)

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun VideoPlayer(item: MediaItem, isCurrent: Boolean, actionBarHeight: Dp) {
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
    LaunchedEffect(player, isCurrent) { if (!isCurrent) player.pause() }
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
internal fun MediaDetailsPanel(item: MediaItem) {
    val context = LocalContext.current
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
    LazyColumn(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
        item {
            Text(stringResource(R.string.details), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 12.dp))
            DetailRow(stringResource(R.string.name), item.displayName)
            DetailRow(stringResource(R.string.type), item.mimeType)
            DetailRow(stringResource(R.string.size), formatBytes(item.sizeBytes))
            if (item.width > 0 && item.height > 0) DetailRow(stringResource(R.string.dimensions), "${item.width} x ${item.height}")
            item.durationMillis?.let { DetailRow(stringResource(R.string.duration), "${it / 1000} s") }
            item.bucketName?.let { DetailRow(stringResource(R.string.album), it) }
            DetailRow(stringResource(R.string.file_location), item.uri)
            retention?.let {
                DetailRow(
                    stringResource(R.string.trash_retention),
                    if (it.expired) stringResource(R.string.expired_mediastore) else pluralStringResource(R.plurals.days_remaining, it.remainingDays, it.remainingDays),
                )
            }
        }
        details?.entries?.let { entries -> items(entries) { DetailRow(it.label, it.value) } }
        details?.let { value ->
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
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.36f))
        Text(value, modifier = Modifier.weight(0.64f))
    }
}

@Composable
private fun Histogram(values: IntArray) {
    val maximum = values.max().coerceAtLeast(1)
    Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
        Text(stringResource(R.string.histogram), style = MaterialTheme.typography.titleMedium)
        Canvas(modifier = Modifier.fillMaxWidth().height(110.dp).padding(top = 8.dp)) {
            val barWidth = size.width / values.size
            values.forEachIndexed { index, value ->
                val height = size.height * value.toFloat() / maximum
                drawLine(
                    color = Color.White,
                    start = Offset(index * barWidth, size.height),
                    end = Offset(index * barWidth, size.height - height),
                    strokeWidth = barWidth.coerceAtLeast(1f),
                )
            }
        }
    }
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.ROOT, "%.2f GB", bytes / 1073741824.0)
    bytes >= 1024L * 1024L -> String.format(Locale.ROOT, "%.2f MB", bytes / 1048576.0)
    bytes >= 1024L -> String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0)
    else -> "$bytes B"
}
