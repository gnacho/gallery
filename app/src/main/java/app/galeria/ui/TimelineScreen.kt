package app.galeria.ui

import androidx.compose.runtime.derivedStateOf
import java.time.format.FormatStyle
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.TimelineSection
import app.galeria.data.SortOrder
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.activity.compose.BackHandler
import app.galeria.data.MediaItem
import app.galeria.data.MediaSearch
import app.galeria.data.MediaSelection
import app.galeria.data.SearchHistory
import app.galeria.data.TimelineGrouper
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What a selection can do besides acting on the library. */
internal data class SelectionActions(
    val onCompare: (List<MediaItem>) -> Unit = {},
    val onCreate: () -> Unit = {},
    val onPrint: (MediaItem) -> Unit = {},
    val onSelecting: (Boolean) -> Unit = {},
)

/** What makes a grid the view of one album. */
internal class AlbumHeader(
    val onBack: () -> Unit,
    val sort: SortOrder,
    val onSort: (SortOrder) -> Unit,
    val banner: (@Composable () -> Unit)? = null,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TimelineScreen(
    title: String,
    items: List<MediaItem>,
    expanded: Boolean,
    selection: MediaSelection,
    history: SearchHistory,
    onHistory: (SearchHistory) -> Unit,
    onSelection: (MediaSelection) -> Unit,
    onOpen: (MediaItem) -> Unit,
    onRetry: () -> Unit,
    onShare: (List<MediaItem>) -> Unit,
    onTrash: (List<MediaItem>) -> Unit,
    onFavorite: (List<MediaItem>) -> Unit,
    onDelete: (List<MediaItem>) -> Unit,
    onCreateAlbum: () -> Unit,
    onMoveToAlbum: () -> Unit,
    onCopyToAlbum: () -> Unit,
    onPrivate: (List<MediaItem>) -> Unit,
    onMap: () -> Unit,
    onPeople: () -> Unit,
    onSettings: () -> Unit,
    notes: Map<String, String> = emptyMap(),
    searchInHeader: Boolean = true,
    searchRequested: Boolean = false,
    onSearchRequestHandled: () -> Unit = {},
    selectionActions: SelectionActions = SelectionActions(),
    album: AlbumHeader? = null,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    // None until the user pinches, so that unfolding the screen still changes the number of columns.
    var pinchedColumns by rememberSaveable { mutableIntStateOf(0) }
    val columns = if (pinchedColumns > 0) pinchedColumns else if (expanded) 5 else 4
    var detailsItem by remember { mutableStateOf<MediaItem?>(null) }
    val zone = remember { ZoneId.systemDefault() }
    // A bundle saved by an older version can hold a query with the bar closed: a filter nobody can see.
    val activeQuery = if (searchVisible) query else ""
    val filtered = remember(items, activeQuery, notes) { MediaSearch.filter(items, activeQuery, zone, notes) }
    // By name the dates are not in order, so they head nothing.
    val byName = album?.sort == SortOrder.NAME_ASC
    val sections = remember(filtered, byName) {
        if (byName) listOf(TimelineSection(null, filtered)) else TimelineGrouper.group(filtered, zone)
    }
    val selectedItems = items.filter { selection.contains(it.id) }
    val selecting = selection.count > 0
    val gridState = rememberLazyGridState()
    // The app's language, not a fixed one: "Dec 25, 2026" in English, "25 dic 2026" in Spanish.
    val locale = LocalConfiguration.current.locales[0]
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    val undated = stringResource(R.string.undated)

    LaunchedEffect(searchRequested) {
        if (!searchRequested) return@LaunchedEffect
        searchVisible = true
        gridState.scrollToItem(0)
        onSearchRequestHandled()
    }
    val onSelecting by rememberUpdatedState(selectionActions.onSelecting)
    DisposableEffect(selecting) {
        onSelecting(selecting)
        onDispose { onSelecting(false) }
    }
    BackHandler(enabled = selecting) { onSelection(selection.clear()) }
    val toggleSearch = {
        query = ""
        searchVisible = !searchVisible
    }

    if (items.isEmpty() && album == null) {
        EmptyState(stringResource(R.string.empty_title), stringResource(R.string.empty_message), onRetry)
        return
    }
    // The date of what is at the top. A header in sight there still belongs to the photos below it.
    val dates = remember(sections, formatter, undated) {
        buildMap {
            var previous: String? = null
            sections.forEach { section ->
                val label = section.date?.format(formatter) ?: undated
                put("date-${section.date}", previous ?: label)
                section.items.forEach { put(it.uri, label) }
                previous = label
            }
        }
    }
    val topDate by remember(dates) {
        derivedStateOf {
            gridState.layoutInfo.visibleItemsInfo.firstNotNullOfOrNull { dates[it.key] }
                ?: sections.firstOrNull()?.items?.firstOrNull()?.let { dates[it.uri] }
        }
    }
    Box(
        modifier = Modifier.fillMaxSize().pointerInput(columns) {
            detectTransformGestures { _, _, zoom, _ ->
                if (zoom > 1.08f) pinchedColumns = (columns - 1).coerceAtLeast(2)
                if (zoom < 0.92f) pinchedColumns = (columns + 1).coerceAtMost(8)
            }
        },
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    selecting -> {
                        RoundButton(GalleryIcons.Close, stringResource(R.string.cancel_selection)) {
                            onSelection(selection.clear())
                        }
                        // One line on a folded phone, or the grid would move when selecting.
                        HeaderTitle(
                            pluralStringResource(R.plurals.selected_count, selection.count, selection.count),
                            MaterialTheme.typography.titleMedium,
                        )
                        RoundButton(GalleryIcons.SelectAll, stringResource(R.string.select_all)) {
                            onSelection(selection.selectAll(filtered.map { it.id }))
                        }
                        SelectionMenu(
                            selected = selectedItems,
                            onCreateAlbum = onCreateAlbum,
                            onMoveToAlbum = onMoveToAlbum,
                            onCopyToAlbum = onCopyToAlbum,
                            onFavorite = onFavorite,
                            onPrivate = onPrivate,
                            onPrint = selectionActions.onPrint,
                            onDetails = { detailsItem = it },
                            onDelete = onDelete,
                        )
                    }
                    album != null -> {
                        RoundButton(GalleryIcons.Back, stringResource(R.string.back), onClick = album.onBack)
                        HeaderTitle(title)
                        if (searchVisible) {
                            RoundButton(GalleryIcons.Close, stringResource(R.string.close_search), onClick = toggleSearch)
                        }
                        SortMenu(album.sort, album.onSort)
                        OverflowMenu { close ->
                            if (!searchVisible) {
                                MenuAction(R.string.search, GalleryIcons.Search) { close(); toggleSearch() }
                            }
                            MenuAction(R.string.map, GalleryIcons.Map) { close(); onMap() }
                            MenuAction(R.string.people, GalleryIcons.Person) { close(); onPeople() }
                            MenuAction(R.string.settings, GalleryIcons.Settings) { close(); onSettings() }
                        }
                    }
                    else -> {
                        HeaderTitle(topDate ?: title)
                        // On a narrow screen search starts in the bottom bar.
                        if (searchInHeader || searchVisible) {
                            RoundButton(
                                if (searchVisible) GalleryIcons.Close else GalleryIcons.Search,
                                stringResource(if (searchVisible) R.string.close_search else R.string.search),
                                onClick = toggleSearch,
                            )
                        }
                        OverflowMenu { close ->
                            MenuAction(R.string.map, GalleryIcons.Map) { close(); onMap() }
                            MenuAction(R.string.people, GalleryIcons.Person) { close(); onPeople() }
                            MenuAction(R.string.settings, GalleryIcons.Settings) { close(); onSettings() }
                        }
                    }
                }
            }
            if (!selecting) album?.banner?.invoke()
            if (searchVisible) {
                Column(modifier = Modifier.padding(horizontal = 12.dp)) {
                    TextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        // Another query could hide items that are selected, and the actions would still take them.
                        enabled = !selecting,
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.search_placeholder)) },
                        leadingIcon = { Icon(GalleryIcons.Search, null) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onHistory(history.record(query)) }),
                    )
                    if (!selecting && query.isBlank() && history.entries.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            history.entries.forEach { entry ->
                                TextButton(onClick = { query = entry }) { Text(entry) }
                            }
                        }
                    }
                }
            }
            if (items.isEmpty()) {
                EmptyState(stringResource(R.string.empty_title), stringResource(R.string.empty_message), onRetry)
            } else if (filtered.isEmpty()) {
                MessageDestination(stringResource(R.string.no_results_title), stringResource(R.string.no_results_message))
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    state = gridState,
                    // Room to scroll the last row above the floating bar.
                    contentPadding = PaddingValues(bottom = if (selecting) 104.dp else 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) {
                    sections.forEachIndexed { index, section ->
                        // The header of the Photos screen already says the first date.
                        if (!byName && (album != null || index > 0)) {
                            item(key = "date-${section.date}", span = { GridItemSpan(maxLineSpan) }) {
                                Text(
                                    section.date?.format(formatter) ?: undated,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(start = 12.dp, top = 18.dp, bottom = 8.dp),
                                )
                            }
                        }
                        items(section.items, key = { it.uri }) { item ->
                            MediaGridCell(
                                item = item,
                                selected = selection.contains(item.id),
                                onClick = { if (selecting) onSelection(selection.toggle(item.id)) else onOpen(item) },
                                onLongClick = { onSelection(selection.toggle(item.id)) },
                                onEnlarge = if (selecting) {
                                    { onOpen(item) }
                                } else {
                                    null
                                },
                            )
                        }
                    }
                }
            }
        }
        if (selecting) {
            SelectionBar(
                selected = selectedItems,
                onShare = onShare,
                onCompare = selectionActions.onCompare,
                onCreate = selectionActions.onCreate,
                onTrash = onTrash,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
    detailsItem?.let { item ->
        ModalBottomSheet(onDismissRequest = { detailsItem = null }) { MediaDetailsPanel(item) }
    }
}

@Composable
private fun RowScope.HeaderTitle(text: String, style: TextStyle = MaterialTheme.typography.titleLarge) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onBackground,
        style = style,
        fontWeight = FontWeight.SemiBold,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
    )
}

@Composable
private fun OverflowMenu(content: @Composable (close: () -> Unit) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    Box {
        RoundButton(GalleryIcons.More, stringResource(R.string.more)) { visible = true }
        DropdownMenu(expanded = visible, onDismissRequest = { visible = false }) { content { visible = false } }
    }
}

@Composable
internal fun MenuAction(label: Int, icon: ImageVector? = null, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = icon?.let { { Icon(it, null) } },
        onClick = onClick,
    )
}

@Composable
private fun SortMenu(sort: SortOrder, onSort: (SortOrder) -> Unit) {
    var visible by remember { mutableStateOf(false) }
    Box {
        RoundButton(GalleryIcons.Sort, stringResource(R.string.sort_order)) { visible = true }
        DropdownMenu(expanded = visible, onDismissRequest = { visible = false }) {
            SortOrder.entries.forEach { order ->
                val label = when (order) {
                    SortOrder.DATE_DESC -> R.string.sort_date_desc
                    SortOrder.DATE_ASC -> R.string.sort_date_asc
                    SortOrder.NAME_ASC -> R.string.sort_name_asc
                }
                DropdownMenuItem(
                    text = { Text(stringResource(label)) },
                    trailingIcon = if (order == sort) {
                        { Icon(GalleryIcons.Checked, stringResource(R.string.item_selected)) }
                    } else {
                        null
                    },
                    onClick = {
                        visible = false
                        onSort(order)
                    },
                )
            }
        }
    }
}

@Composable
private fun SelectionMenu(
    selected: List<MediaItem>,
    onCreateAlbum: () -> Unit,
    onMoveToAlbum: () -> Unit,
    onCopyToAlbum: () -> Unit,
    onFavorite: (List<MediaItem>) -> Unit,
    onPrivate: (List<MediaItem>) -> Unit,
    onPrint: (MediaItem) -> Unit,
    onDetails: (MediaItem) -> Unit,
    onDelete: (List<MediaItem>) -> Unit,
) {
    // Albums are of the library, and what is in the trash is not in it.
    val inLibrary = selected.none { it.isTrashed }
    val single = selected.singleOrNull()?.takeIf { inLibrary }
    OverflowMenu { close ->
        if (inLibrary) {
            MenuAction(R.string.move_to_album, GalleryIcons.Album) { close(); onMoveToAlbum() }
            MenuAction(R.string.copy_to_album, GalleryIcons.Copy) { close(); onCopyToAlbum() }
            MenuAction(R.string.create_album, GalleryIcons.Album) { close(); onCreateAlbum() }
        }
        val allFavorite = selected.isNotEmpty() && selected.all { it.isFavorite }
        MenuAction(
            if (allFavorite) R.string.remove_favorite else R.string.favorites,
            if (allFavorite) GalleryIcons.Favorite else GalleryIcons.FavoriteBorder,
        ) { close(); onFavorite(selected) }
        MenuAction(R.string.move_to_private, GalleryIcons.Private) { close(); onPrivate(selected) }
        if (single != null) {
            if (single.mimeType.startsWith("image/")) {
                MenuAction(R.string.print, GalleryIcons.Print) { close(); onPrint(single) }
            }
            MenuAction(R.string.details, GalleryIcons.Details) { close(); onDetails(single) }
        }
        MenuAction(R.string.delete_permanently) { close(); onDelete(selected) }
    }
}

/** The floating actions of a selection. What is in the trash can only be shared or restored from here. */
@Composable
private fun SelectionBar(
    selected: List<MediaItem>,
    onShare: (List<MediaItem>) -> Unit,
    onCompare: (List<MediaItem>) -> Unit,
    onCreate: () -> Unit,
    onTrash: (List<MediaItem>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val inLibrary = selected.none { it.isTrashed }
    val restores = selected.isNotEmpty() && selected.all { it.isTrashed }
    Row(
        modifier = modifier
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape)
            .padding(6.dp),
    ) {
        BarAction(GalleryIcons.Share, stringResource(R.string.share)) { onShare(selected) }
        if (inLibrary) {
            BarAction(GalleryIcons.Compare, stringResource(R.string.compare), enabled = selected.size == 2) {
                onCompare(selected)
            }
            BarAction(GalleryIcons.Create, stringResource(R.string.create), onClick = onCreate)
        }
        BarAction(
            if (restores) GalleryIcons.Restore else GalleryIcons.Delete,
            stringResource(if (restores) R.string.restore else R.string.delete),
        ) { onTrash(selected) }
    }
}

@Composable
internal fun RowScope.BarAction(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    /** Only where the icon says more than the label. */
    description: String? = null,
    onClick: () -> Unit,
) {
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f)
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, description, tint = color, modifier = Modifier.size(22.dp))
        Text(label, color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MediaGridCell(
    item: MediaItem,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    /** Given while selecting, when a tap no longer opens the item. */
    onEnlarge: (() -> Unit)? = null,
) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(2.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        MediaImage(item = item, modifier = Modifier.fillMaxSize())
        if (selected) Box(modifier = Modifier.fillMaxSize().background(Color(0x66000000)))
        if (item.mimeType.startsWith("video/")) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
                    .background(Color(0x99000000), RoundedCornerShape(10.dp))
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(GalleryIcons.Video, stringResource(R.string.video_duration), tint = Color.White, modifier = Modifier.size(16.dp))
                item.durationMillis?.let {
                    Text(formatDuration(it), style = MaterialTheme.typography.labelSmall, color = Color.White)
                }
            }
        }
        if (onEnlarge != null) {
            val label = stringResource(R.string.enlarge, item.displayName)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .size(40.dp)
                    .clickable(role = Role.Button, onClick = onEnlarge)
                    .padding(6.dp)
                    .background(Color(0x99000000), RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center,
            ) { Icon(GalleryIcons.Enlarge, label, tint = Color.White, modifier = Modifier.size(16.dp)) }
        }
        val mark = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp)
        if (selected) {
            Icon(
                GalleryIcons.Checked,
                stringResource(R.string.item_selected),
                tint = MaterialTheme.colorScheme.primary,
                modifier = mark.background(Color.White, CircleShape),
            )
        } else if (onEnlarge != null) {
            Box(modifier = mark.background(Color(0x66FFFFFF), CircleShape).border(1.5.dp, Color.White, CircleShape))
        }
    }
}

private fun formatDuration(milliseconds: Long): String {
    val seconds = milliseconds / 1000
    return String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
}
