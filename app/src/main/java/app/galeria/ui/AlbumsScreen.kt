package app.galeria.ui

import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.listSaver
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.AlbumGrouper
import app.galeria.data.MediaItem
import app.galeria.data.MediaSelection
import app.galeria.data.SearchHistory

private data class AlbumDetail(val name: String, val source: ViewerSource, val hadItems: Boolean = true)

private val AlbumDetailSaver = listSaver<AlbumDetail?, Any>(
    save = { detail ->
        if (detail == null) return@listSaver emptyList()
        val source: Any = when (val from = detail.source) {
            is ViewerSource.Album -> from.id
            ViewerSource.Trash -> "trash"
            else -> "favorites"
        }
        listOf(detail.name, source, detail.hadItems)
    },
    restore = { saved ->
        val source = when (val from = saved[1]) {
            is Long -> ViewerSource.Album(from)
            "trash" -> ViewerSource.Trash
            else -> ViewerSource.Favorites
        }
        AlbumDetail(saved[0] as String, source, saved[2] as Boolean)
    },
)

@Composable
internal fun AlbumsScreen(
    items: List<MediaItem>,
    favoriteItems: List<MediaItem>,
    trashItems: List<MediaItem>,
    expanded: Boolean,
    selection: MediaSelection,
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
    onHideAlbum: (Long) -> Unit,
    customAlbumNames: Set<String>,
    onRenameAlbum: (String) -> Unit,
    onDeleteAlbum: (String) -> Unit,
    onPrivate: (List<MediaItem>) -> Unit,
    onOpenPrivate: () -> Unit,
    onMap: () -> Unit,
    onPeople: () -> Unit,
    onSettings: () -> Unit,
    onMemories: () -> Unit = {},
    requestedAlbum: Long? = null,
    onAlbumRequestHandled: () -> Unit = {},
) {
    val unnamedAlbumName = stringResource(R.string.unnamed_album)
    val favoritesName = stringResource(R.string.album_favorites)
    val trashName = stringResource(R.string.album_trash)
    val albums = remember(items) { AlbumGrouper.group(items, unnamedAlbumName) }
    var opened by rememberSaveable(stateSaver = AlbumDetailSaver) { mutableStateOf<AlbumDetail?>(null) }
    // Picked in the side panel.
    LaunchedEffect(requestedAlbum) {
        val id = requestedAlbum ?: return@LaunchedEffect
        albums.firstOrNull { it.id == id }?.let { opened = AlbumDetail(it.name, ViewerSource.Album(id)) }
        onAlbumRequestHandled()
    }
    val detail = opened
    val detailItems = when (val source = detail?.source) {
        ViewerSource.Favorites -> favoriteItems
        ViewerSource.Trash -> trashItems
        is ViewerSource.Album -> albums.firstOrNull { it.id == source.id }?.items.orEmpty()
        else -> emptyList()
    }
    // An open album that loses its last item goes back to the albums. One that was already empty still opens.
    val closed = detail == null || (detail.hadItems && detailItems.isEmpty())
    // Dropped, not only hidden: it must not open again by itself when it has items again.
    LaunchedEffect(closed) { if (closed) opened = null }
    if (detail != null && !closed) {
        BackHandler { opened = null }
        Column {
            if (detail.source == ViewerSource.Trash && detailItems.isNotEmpty()) {
                TextButton(
                    onClick = { onDelete(detailItems) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.empty_trash)) }
            }
            Box(modifier = Modifier.weight(1f)) {
                TimelineScreen(
                    title = detail.name,
                    items = detailItems,
                    expanded = expanded,
                    selection = selection,
                    history = SearchHistory(),
                    onHistory = {},
                    onSelection = onSelection,
                    onOpen = { onOpen(ViewerRequest(it, detail.source)) },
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
                )
            }
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(if (expanded) 4 else 2),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { DestinationTitle(stringResource(R.string.albums)) }
        item {
            SpecialAlbumCard(
                title = favoritesName,
                items = favoriteItems,
                icon = GalleryIcons.Favorite,
                onClick = { opened = AlbumDetail(favoritesName, ViewerSource.Favorites, favoriteItems.isNotEmpty()) },
            )
        }
        item {
            SpecialAlbumCard(
                title = stringResource(R.string.album_private),
                items = emptyList(),
                icon = GalleryIcons.Private,
                onClick = onOpenPrivate,
            )
        }
        item {
            SpecialAlbumCard(
                title = trashName,
                items = trashItems,
                icon = GalleryIcons.Delete,
                onClick = { opened = AlbumDetail(trashName, ViewerSource.Trash, trashItems.isNotEmpty()) },
            )
        }
        item {
            SpecialAlbumCard(
                title = stringResource(R.string.memories),
                items = emptyList(),
                icon = GalleryIcons.Memories,
                onClick = onMemories,
                counted = false,
            )
        }
        if (albums.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                MessageDestination(stringResource(R.string.no_albums_title), stringResource(R.string.no_albums_message))
            }
        } else {
            items(albums, key = { it.id }) { album ->
                val open = { opened = AlbumDetail(album.name, ViewerSource.Album(album.id)) }
                Column(modifier = Modifier.clickable(onClick = open)) {
                    Box {
                        MediaGridCell(album.cover, onClick = open)
                        if (album.name in customAlbumNames) {
                            Row(modifier = Modifier.align(Alignment.TopStart).background(Color(0x88000000))) {
                                IconButton(onClick = { onRenameAlbum(album.name) }) {
                                    Icon(GalleryIcons.Edit, tint = Color.White, contentDescription = stringResource(R.string.rename_album, album.name))
                                }
                                IconButton(onClick = { onDeleteAlbum(album.name) }) {
                                    Icon(GalleryIcons.Delete, tint = Color.White, contentDescription = stringResource(R.string.delete_album_named, album.name))
                                }
                            }
                        }
                        IconButton(
                            onClick = { onHideAlbum(album.id) },
                            modifier = Modifier.align(Alignment.TopEnd).background(Color(0x88000000), CircleShape),
                        ) {
                            Icon(GalleryIcons.VisibilityOff, tint = Color.White, contentDescription = stringResource(R.string.hide_album, album.name))
                        }
                    }
                    AlbumLabel(album.name, album.count)
                }
            }
        }
    }
}

@Composable
private fun SpecialAlbumCard(
    title: String,
    items: List<MediaItem>,
    icon: ImageVector,
    onClick: () -> Unit,
    counted: Boolean = true,
) {
    Column(modifier = Modifier.clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(20.dp)),
            contentAlignment = Alignment.Center,
        ) {
            items.firstOrNull()?.let { MediaImage(it, Modifier.fillMaxSize()) }
            if (items.isEmpty()) Icon(icon, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AlbumLabel(title, items.size.takeIf { counted })
    }
}

@Composable
private fun AlbumLabel(name: String, count: Int?) {
    Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
        Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (count != null) Text(
            pluralStringResource(R.plurals.album_items, count, count),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
