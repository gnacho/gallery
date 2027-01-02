package app.galeria.ui

import app.galeria.data.AlbumSummary
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.AlbumGrid
import app.galeria.data.AlbumGrouper
import app.galeria.data.MediaItem
import app.galeria.data.MediaSelection
import app.galeria.data.SortOrder
import app.galeria.data.pinned
import app.galeria.data.sortMediaItems

private data class AlbumDetail(val name: String, val source: ViewerSource, val hadItems: Boolean = true)

private val AlbumDetailSaver = listSaver<AlbumDetail?, Any>(
    save = { detail ->
        if (detail == null) return@listSaver emptyList()
        val source: Any = when (val from = detail.source) {
            is ViewerSource.Album -> from.id
            ViewerSource.Trash -> "trash"
            ViewerSource.Creations -> "creations"
            ViewerSource.MotionPhotos -> "motion"
            else -> "favorites"
        }
        listOf(detail.name, source, detail.hadItems)
    },
    restore = { saved ->
        val source = when (val from = saved[1]) {
            is Long -> ViewerSource.Album(from)
            "trash" -> ViewerSource.Trash
            "creations" -> ViewerSource.Creations
            "motion" -> ViewerSource.MotionPhotos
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
    /** None while its entry is hidden. */
    onOpenPrivate: (() -> Unit)?,
    onMap: () -> Unit,
    onPeople: () -> Unit,
    onSettings: () -> Unit,
    /** None while the memories are off. */
    onMemories: (() -> Unit)? = {},
    requestedAlbum: Long? = null,
    onAlbumRequestHandled: () -> Unit = {},
    onNewAlbum: () -> Unit = {},
    pinnedAlbums: List<Long> = emptyList(),
    onTogglePin: (Long) -> Unit = {},
    selectionActions: SelectionActions = SelectionActions(),
    /** The order picked for the open album, none while it follows [defaultSort]. */
    albumSort: SortOrder? = null,
    defaultSort: SortOrder = SortOrder.DATE_DESC,
    onAlbumSort: (SortOrder) -> Unit = {},
    sections: AlbumSections = AlbumSections(),
    grid: AlbumGrid = AlbumGrid.LARGE,
    onGrid: (AlbumGrid) -> Unit = {},
    onCustomize: () -> Unit = {},
    onCleanup: () -> Unit = {},
) {
    val unnamedAlbumName = stringResource(R.string.unnamed_album)
    val favoritesName = stringResource(R.string.album_favorites)
    val trashName = stringResource(R.string.album_trash)
    val creationsName = stringResource(R.string.creations)
    val motionName = stringResource(R.string.motion_photos)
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
        ViewerSource.Creations -> sections.creations
        ViewerSource.MotionPhotos -> sections.motionPhotos
        is ViewerSource.Album -> albums.firstOrNull { it.id == source.id }?.items.orEmpty()
        else -> emptyList()
    }
    // An open album that loses its last item goes back to the albums. One that was already empty still opens.
    val closed = detail == null || (detail.hadItems && detailItems.isEmpty())
    // Dropped, not only hidden: it must not open again by itself when it has items again.
    LaunchedEffect(closed) { if (closed) opened = null }
    if (detail != null && !closed) {
        BackHandler { opened = null }
        // Favorites and the trash are read newest first, whatever the setting says.
        val sort = albumSort ?: if (detail.source is ViewerSource.Album) defaultSort else SortOrder.DATE_DESC
        val sorted = remember(detailItems, albumSort) { albumSort?.let { sortMediaItems(detailItems, it) } ?: detailItems }
        TimelineScreen(
            title = detail.name,
            items = sorted,
            expanded = expanded,
            selection = selection,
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
            selectionActions = selectionActions,
            album = AlbumHeader(
                onBack = { opened = null },
                sort = sort,
                onSort = onAlbumSort,
                banner = if (detail.source == ViewerSource.Trash && detailItems.isNotEmpty()) {
                    {
                        TextButton(
                            onClick = { onDelete(detailItems) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.empty_trash)) }
                    }
                } else {
                    null
                },
            ),
        )
        return
    }
    // The pinned albums go first, in large covers. While none is pinned, all of them are large.
    val pinned = albums.pinned(pinnedAlbums)
    val large = pinned.ifEmpty { albums }
    val rest = if (pinned.isEmpty()) emptyList() else albums - pinned.toSet()
    val columns = if (expanded) grid.columns + 1 else grid.columns
    // A cover has room for its name while there are few columns.
    val roomy = columns <= if (expanded) 3 else 2
    var menuVisible by remember { mutableStateOf(false) }
    var othersOpen by rememberSaveable { mutableStateOf(false) }

    @Composable
    fun cover(album: AlbumSummary, big: Boolean) {
        var actions by remember { mutableStateOf(false) }
        Box {
            AlbumCover(
                name = album.name,
                count = album.count,
                item = album.cover,
                inside = big && roomy,
                brief = big && columns > 3,
                onClick = { opened = AlbumDetail(album.name, ViewerSource.Album(album.id)) },
                onLongClick = { actions = true },
                longClickLabel = stringResource(R.string.album_actions, album.name),
            )
            DropdownMenu(expanded = actions, onDismissRequest = { actions = false }) {
                fun choose(action: () -> Unit) = {
                    actions = false
                    action()
                }
                AlbumAction(R.string.share, GalleryIcons.Share, choose { onShare(album.items) })
                AlbumAction(
                    if (album.id in pinnedAlbums) R.string.unpin_album else R.string.pin_album,
                    GalleryIcons.Pin,
                    choose { onTogglePin(album.id) },
                )
                if (album.name in customAlbumNames) {
                    AlbumAction(R.string.rename_item, GalleryIcons.Edit, choose { onRenameAlbum(album.name) })
                    AlbumAction(R.string.delete_album, GalleryIcons.Delete, choose { onDeleteAlbum(album.name) })
                }
                AlbumAction(R.string.hide, GalleryIcons.VisibilityOff, choose { onHideAlbum(album.id) })
            }
        }
    }

    if (othersOpen && rest.isNotEmpty()) {
        BackHandler { othersOpen = false }
        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { othersOpen = false }) { Icon(GalleryIcons.Back, stringResource(R.string.back)) }
                    DestinationTitle(stringResource(R.string.albums_other))
                }
            }
            items(rest, key = { it.id }) { cover(it, big = true) }
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) { DestinationTitle(stringResource(R.string.albums)) }
                RoundButton(GalleryIcons.Create, stringResource(R.string.new_album), onClick = onNewAlbum)
                Box {
                    RoundButton(GalleryIcons.More, stringResource(R.string.more)) { menuVisible = true }
                    DropdownMenu(expanded = menuVisible, onDismissRequest = { menuVisible = false }) {
                        GridPicker(grid, onGrid)
                        AlbumAction(R.string.customize_albums, GalleryIcons.Sort) {
                            menuVisible = false
                            onCustomize()
                        }
                        AlbumAction(R.string.settings, GalleryIcons.Settings) {
                            menuVisible = false
                            onSettings()
                        }
                    }
                }
            }
        }
        item {
            AlbumCover(
                name = favoritesName,
                count = favoriteItems.size,
                item = favoriteItems.firstOrNull(),
                icon = GalleryIcons.Favorite,
                inside = roomy,
                brief = columns > 3,
                onClick = { opened = AlbumDetail(favoritesName, ViewerSource.Favorites, favoriteItems.isNotEmpty()) },
            )
        }
        items(large, key = { it.id }) { cover(it, big = true) }
        if (albums.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                MessageDestination(stringResource(R.string.no_albums_title), stringResource(R.string.no_albums_message))
            }
        }
        fun <T> section(title: Int, contents: List<T>, onAll: () -> Unit, card: @Composable (T) -> Unit) {
            if (contents.isEmpty()) return
            item(key = title, span = { GridItemSpan(maxLineSpan) }) { AlbumSection(stringResource(title), contents, onAll, card) }
        }
        if (onMemories != null) {
            section(R.string.memories, sections.memories, onMemories) { memory ->
                SectionCard(memory.items.first(), stringResource(R.string.memory_of_year, memory.year), onMemories, width = 160.dp)
            }
        }
        section(R.string.people, sections.people, onPeople) { person ->
            SectionCard(person.items.first(), person.name, onPeople)
        }
        section(R.string.places, sections.places, onMap) { place ->
            SectionCard(
                place.items.first(),
                place.place?.name ?: stringResource(R.string.place_coordinates, place.latitude, place.longitude),
                onMap,
            )
        }
        section(R.string.creations, sections.creations, { opened = AlbumDetail(creationsName, ViewerSource.Creations) }) { item ->
            SectionCard(item, null, { onOpen(ViewerRequest(item, ViewerSource.Creations)) })
        }
        section(R.string.motion_photos, sections.motionPhotos, { opened = AlbumDetail(motionName, ViewerSource.MotionPhotos) }) { item ->
            SectionCard(item, null, { onOpen(ViewerRequest(item, ViewerSource.MotionPhotos)) })
        }
        section(R.string.albums_other, rest, { othersOpen = true }) { album ->
            Box(Modifier.width(SECTION_CARD_WIDTH)) { cover(album, big = false) }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                SectionTitle(stringResource(R.string.more))
                ListCard {
                    // Without memories of today there is no section, and this is the way to the annual summary.
                    if (onMemories != null && sections.memories.isEmpty()) {
                        ListRow(GalleryIcons.Memories, stringResource(R.string.memories), onClick = onMemories)
                    }
                    ListRow(GalleryIcons.Delete, trashName, trashItems.size) {
                        opened = AlbumDetail(trashName, ViewerSource.Trash, trashItems.isNotEmpty())
                    }
                    ListRow(GalleryIcons.Storage, stringResource(R.string.cleanup), onClick = onCleanup)
                    if (onOpenPrivate != null) {
                        ListRow(GalleryIcons.Private, stringResource(R.string.album_private), onClick = onOpenPrivate)
                    }
                    ListRow(GalleryIcons.Sort, stringResource(R.string.customize_albums), onClick = onCustomize)
                }
            }
        }
    }
}

/** A rounded cover. A large one has its name and count inside, a small one below. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCover(
    name: String,
    count: Int,
    item: MediaItem?,
    onClick: () -> Unit,
    inside: Boolean = true,
    /** Only the number in the count, for a narrow cover. */
    brief: Boolean = false,
    icon: ImageVector? = null,
    onLongClick: (() -> Unit)? = null,
    longClickLabel: String? = null,
) {
    val shape = RoundedCornerShape(if (inside) 24.dp else 16.dp)
    Column(
        modifier = Modifier
            .clip(shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = longClickLabel),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            if (item != null) MediaImage(item, Modifier.fillMaxSize())
            if (item == null && icon != null) {
                Icon(icon, null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (inside) {
                // Over a photo the text is white on a shade, over the empty tile it follows the theme.
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .then(
                            if (item == null) Modifier
                            // The shade starts above the name, which stays readable over a white photo.
                            else Modifier
                                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000), Color(0xCC000000))))
                                .padding(top = 28.dp),
                        ),
                ) {
                    AlbumLabel(name, count, brief, if (item == null) MaterialTheme.colorScheme.onSurface else Color.White)
                }
            }
        }
        if (!inside) AlbumLabel(name, count, brief, MaterialTheme.colorScheme.onSurface, inset = 4.dp)
    }
}

@Composable
private fun AlbumLabel(name: String, count: Int, brief: Boolean, color: Color, inset: Dp = 12.dp) {
    Column(modifier = Modifier.padding(horizontal = inset, vertical = 8.dp)) {
        Text(name, color = color, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            if (brief) count.toString() else pluralStringResource(R.plurals.album_items, count, count),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.labelMedium,
            color = color.copy(alpha = 0.8f),
        )
    }
}

@Composable
private fun AlbumAction(label: Int, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, leadingIcon = { Icon(icon, null) }, onClick = onClick)
}

@Composable
private fun SectionTitle(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 8.dp),
    )
}

@Composable
internal fun ListCard(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer),
    ) { content() }
}

@Composable
private fun ListRow(icon: ImageVector, label: String, count: Int? = null, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null)
        Text(label, modifier = Modifier.weight(1f).padding(horizontal = 14.dp))
        if (count != null) Text(count.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
