package app.galeria.ui

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.zIndex
import app.galeria.R
import app.galeria.data.AlbumSummary
import app.galeria.data.pinned

@Composable
internal fun CustomizeAlbumsScreen(
    albums: List<AlbumSummary>,
    /** The same with the hidden ones. */
    listed: List<AlbumSummary>,
    pinned: List<Long>,
    hidden: Set<Long>,
    onTogglePin: (Long) -> Unit,
    onOrder: (List<Long>) -> Unit,
    onRestore: () -> Unit,
    onToggleHidden: (Long) -> Unit,
    onClose: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var restoring by rememberSaveable { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(GalleryIcons.Back, stringResource(R.string.back)) }
            Text(
                stringResource(R.string.customize_albums),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 14.dp),
            )
        }
        PrimaryTabRow(selectedTabIndex = tab, containerColor = Color.Transparent) {
            listOf(R.string.customize_pinned, R.string.customize_display).forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    text = { Text(stringResource(title), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                )
            }
        }
        if (tab == 0) {
            PinnedAlbums(albums, pinned, onTogglePin, onOrder, onRestore = { restoring = true })
        } else {
            AlbumDisplay(listed, hidden, onToggleHidden)
        }
    }
    if (restoring) {
        AlertDialog(
            onDismissRequest = { restoring = false },
            title = { Text(stringResource(R.string.restore_defaults)) },
            text = { Text(stringResource(R.string.restore_pins_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    restoring = false
                    onRestore()
                }) { Text(stringResource(R.string.restore)) }
            },
            dismissButton = { TextButton(onClick = { restoring = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** What comes before the pinned albums in their grid. */
private const val PINNED_HEADERS = 1

@Composable
private fun PinnedAlbums(
    albums: List<AlbumSummary>,
    pinned: List<Long>,
    onTogglePin: (Long) -> Unit,
    onOrder: (List<Long>) -> Unit,
    onRestore: () -> Unit,
) {
    val saved = albums.pinned(pinned).map { it.id }
    // The order on screen. It is saved when the album is let go.
    var order by remember { mutableStateOf(saved) }
    LaunchedEffect(saved) { order = saved }
    val save by rememberUpdatedState(onOrder)
    val grid = rememberLazyGridState()
    val haptics = LocalHapticFeedback.current
    var dragged by remember { mutableStateOf<Long?>(null) }
    // The center of the dragged album, in the grid.
    var center by remember { mutableStateOf(Offset.Zero) }

    fun cell(id: Long?) = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
    fun centerOf(id: Long?) = cell(id)?.let { it.offset.toOffset() + Offset(it.size.width / 2f, it.size.height / 2f) }

    fun settle() {
        val from = order.indexOf(dragged)
        // Until the grid has placed the last move, what is under the finger is still the old order.
        if (from < 0 || cell(dragged)?.index != from + PINNED_HEADERS) return
        val target = grid.layoutInfo.visibleItemsInfo.firstOrNull {
            center.x >= it.offset.x && center.x < it.offset.x + it.size.width &&
                center.y >= it.offset.y && center.y < it.offset.y + it.size.height
        } ?: return
        val to = order.indexOf(target.key)
        if (to < 0 || to == from) return
        // Otherwise the grid follows its first album to wherever it goes.
        grid.requestScrollToItem(grid.firstVisibleItemIndex, grid.firstVisibleItemScrollOffset)
        order = order.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun drop() {
        dragged = null
        save(order)
    }

    val edge = with(LocalDensity.current) { 56.dp.toPx() }
    LaunchedEffect(dragged) {
        while (dragged != null) {
            withFrameNanos { }
            val height = grid.layoutInfo.viewportSize.height
            when {
                center.y < edge -> grid.scrollBy(-edge / 6)
                center.y > height - edge -> grid.scrollBy(edge / 6)
                else -> continue
            }
            settle()
        }
    }

    val shown = order.mapNotNull { id -> albums.firstOrNull { it.id == id } }
    val rest = albums.filter { it.id !in order }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(84.dp),
        state = grid,
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Text(
                    stringResource(if (shown.isEmpty()) R.string.customize_no_pins else R.string.customize_pinned_help),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (shown.isNotEmpty()) {
                    TextButton(onClick = onRestore, modifier = Modifier.align(Alignment.End)) {
                        Text(stringResource(R.string.restore_defaults))
                    }
                }
            }
        }
        items(shown, key = { it.id }) { album ->
            val id = album.id
            val up = stringResource(R.string.move_up)
            val down = stringResource(R.string.move_down)
            val lifted = dragged == id
            AlbumTile(
                album = album,
                icon = GalleryIcons.Remove,
                label = stringResource(R.string.unpin_album_named, album.name),
                onClick = { onTogglePin(id) },
                modifier = (if (lifted) Modifier.zIndex(1f) else Modifier.animateItem())
                    .graphicsLayer {
                        if (lifted) {
                            val offset = centerOf(id)?.let { center - it } ?: Offset.Zero
                            translationX = offset.x
                            translationY = offset.y
                            scaleX = 1.06f
                            scaleY = 1.06f
                        }
                    }
                    .pointerInput(id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                center = centerOf(id) ?: Offset.Zero
                                dragged = id
                            },
                            onDrag = { change, amount ->
                                change.consume()
                                center += amount
                                settle()
                            },
                            onDragEnd = { drop() },
                            onDragCancel = { drop() },
                        )
                    }
                    .semantics(mergeDescendants = true) {
                        fun move(label: String, to: Int) = CustomAccessibilityAction(label) {
                            save(order.toMutableList().apply { add(to, removeAt(indexOf(id))) })
                            true
                        }
                        val at = order.indexOf(id)
                        customActions = listOfNotNull(
                            if (at > 0) move(up, at - 1) else null,
                            if (at in 0 until order.lastIndex) move(down, at + 1) else null,
                        )
                    },
            )
        }
        if (rest.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    stringResource(R.string.albums_other),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 12.dp),
                )
            }
            items(rest, key = { it.id }) { album ->
                AlbumTile(
                    album = album,
                    icon = GalleryIcons.Create,
                    label = stringResource(R.string.pin_album_named, album.name),
                    onClick = { onTogglePin(album.id) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

@Composable
private fun AlbumTile(
    album: AlbumSummary,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    Column(modifier = modifier) {
        Box {
            // Decoration: the tile is already named by the album.
            MediaImage(
                album.cover,
                Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)).clearAndSetSemantics {},
            )
            FilledIconButton(
                onClick = onClick,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                ),
                modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(28.dp),
            ) { Icon(icon, label, modifier = Modifier.size(18.dp)) }
        }
        Text(
            album.name,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }
}

@Composable
private fun AlbumDisplay(albums: List<AlbumSummary>, hidden: Set<Long>, onToggle: (Long) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), modifier = Modifier.fillMaxSize()) {
        item {
            Text(
                stringResource(R.string.customize_display_help),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        items(albums, key = { it.id }) { album ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .toggleable(value = album.id !in hidden, role = Role.Switch) { onToggle(album.id) }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MediaImage(album.cover, Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).clearAndSetSemantics {})
                Column(modifier = Modifier.weight(1f).padding(horizontal = 14.dp)) {
                    Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        pluralStringResource(R.plurals.album_items, album.count, album.count),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = album.id !in hidden, onCheckedChange = null)
            }
        }
    }
}
