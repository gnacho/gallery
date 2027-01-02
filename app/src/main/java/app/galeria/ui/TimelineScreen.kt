package app.galeria.ui

import androidx.compose.runtime.derivedStateOf
import java.time.format.FormatStyle
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.galeria.R
import app.galeria.data.TimelineSection
import app.galeria.data.SortOrder
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import app.galeria.data.LocationCluster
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
    val onBatch: () -> Unit = {},
    val onPrint: (MediaItem) -> Unit = {},
    val onSelecting: (Boolean) -> Unit = {},
)

/** What makes a grid the results of a search in the whole library, which takes the screen. */
internal class SearchHeader(
    val onBack: () -> Unit,
    /** The uris of each name. */
    val people: Map<String, Set<String>>,
    val albums: List<String>,
    /** The towns of the photos, those with more of them first. */
    val places: List<LocationCluster> = emptyList(),
    /** How much is read of where the photos were taken, in percent, while it is not known. */
    val placesProgress: () -> Int? = { null },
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
    /** Given where the header is the way to search. On a narrow screen that is the bottom bar. */
    onSearch: (() -> Unit)? = null,
    selectionActions: SelectionActions = SelectionActions(),
    album: AlbumHeader? = null,
    search: SearchHeader? = null,
    history: SearchHistory = SearchHistory(),
    onHistory: (SearchHistory) -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf("") }
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    // None until the user pinches, so that unfolding the screen still changes the number of columns.
    var pinchedColumns by rememberSaveable { mutableIntStateOf(0) }
    val columns = if (pinchedColumns > 0) pinchedColumns else if (expanded) 5 else 4
    var detailsItem by remember { mutableStateOf<MediaItem?>(null) }
    val zone = remember { ZoneId.systemDefault() }
    // A bundle saved by an older version can hold a query with the bar closed: a filter nobody can see.
    val activeQuery = if (searchVisible || search != null) query else ""
    // The app's language, not a fixed one: "Dec 25, 2026" in English, "25 dic 2026" in Spanish.
    val locale = LocalConfiguration.current.locales[0]
    val people = search?.people.orEmpty()
    val index = remember(items, notes, people, locale) { lazy { MediaSearch.index(items, zone, notes, people, locale) } }
    val towns = remember(search?.places) { MediaSearch.towns(search?.places.orEmpty()) }
    val filtered = remember(index, towns, activeQuery) {
        if (activeQuery.isBlank()) items else index.value.find(activeQuery, towns)
    }
    // By name the dates are not in order, so they head nothing.
    val byName = album?.sort == SortOrder.NAME_ASC
    val sections = remember(filtered, byName) {
        if (byName) listOf(TimelineSection(null, filtered)) else TimelineGrouper.group(filtered, zone)
    }
    val selectedItems = items.filter { selection.contains(it.id) }
    val selecting = selection.count > 0
    val gridState = rememberLazyGridState()
    val formatter = remember(locale) { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale) }
    val undated = stringResource(R.string.undated)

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
                            onBatch = selectionActions.onBatch,
                        )
                    }
                    search != null -> {
                        RoundButton(GalleryIcons.Back, stringResource(R.string.close_search), onClick = search.onBack)
                        SearchField(
                            query = query,
                            onQuery = { query = it },
                            onSearch = { onHistory(history.record(query)) },
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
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
                        onSearch?.let { RoundButton(GalleryIcons.Search, stringResource(R.string.search), onClick = it) }
                        LibraryMenu(onMap, onPeople, onSettings)
                    }
                }
            }
            if (!selecting) album?.banner?.invoke()
            if (searchVisible) {
                TextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 8.dp),
                    // Another query could hide items that are selected, and the actions would still take them.
                    enabled = !selecting,
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.search_placeholder)) },
                    leadingIcon = { Icon(GalleryIcons.Search, null) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                )
            }
            search?.placesProgress?.invoke()?.let { percent ->
                Text(
                    stringResource(R.string.search_reading_places, percent),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            if (search != null && activeQuery.isBlank()) {
                SearchSuggestions(history.entries, search) { query = it }
            } else if (items.isEmpty()) {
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
                    sections.forEachIndexed { position, section ->
                        // The header of the Photos screen already says the first date.
                        if (!byName && (album != null || search != null || position > 0)) {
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
                                onClick = {
                                    if (selecting) {
                                        onSelection(selection.toggle(item.id))
                                    } else {
                                        if (search != null) onHistory(history.record(query))
                                        onOpen(item)
                                    }
                                },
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
private fun SearchField(query: String, onQuery: (String) -> Unit, onSearch: () -> Unit, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    // Only when it opens: not after folding, nor on the way back from a result.
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!opened) focus.requestFocus()
        opened = true
    }
    val style = MaterialTheme.typography.bodyLarge.copy(letterSpacing = 0.sp)
    val discreet = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
    BasicTextField(
        value = query,
        onValueChange = onQuery,
        // The whole height can be touched, and what is seen is as tall as the button beside it.
        modifier = modifier.heightIn(min = 48.dp).focusRequester(focus).semantics(mergeDescendants = true) {},
        singleLine = true,
        textStyle = style.copy(color = MaterialTheme.colorScheme.onSurface),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorationBox = { field ->
            Box(contentAlignment = Alignment.Center) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .background(floatingColor, CircleShape)
                        .border(floatingBorder, CircleShape)
                        .padding(start = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(GalleryIcons.Search, null, tint = discreet, modifier = Modifier.size(20.dp))
                    Box(Modifier.weight(1f).padding(start = 8.dp, end = 12.dp), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                stringResource(R.string.search_all_placeholder),
                                color = discreet,
                                style = style,
                                maxLines = 1,
                                softWrap = false,
                                autoSize = TextAutoSize.StepBased(minFontSize = 8.sp, maxFontSize = style.fontSize),
                            )
                        }
                        field()
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQuery("") }, modifier = Modifier.size(40.dp)) {
                            Icon(GalleryIcons.Close, stringResource(R.string.clear_search), modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = {
            onSearch()
            focusManager.clearFocus()
        }),
    )
}

private const val MAX_SUGGESTIONS = 12

/** What to look for before anything is written. */
@Composable
private fun SearchSuggestions(recent: List<String>, search: SearchHeader, onQuery: (String) -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        listOf(
            R.string.recent_searches to recent,
            R.string.people to search.people.keys.sorted(),
            R.string.places to search.places.mapNotNull { it.place?.name }.distinct(),
            R.string.albums to search.albums,
        ).forEach { (title, entries) ->
            if (entries.isNotEmpty()) {
                Text(
                    stringResource(title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp).semantics { heading() },
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    entries.take(MAX_SUGGESTIONS).forEach { entry ->
                        SuggestionChip(
                            onClick = { onQuery(entry) },
                            label = { Text(entry, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            shape = CircleShape,
                            colors = SuggestionChipDefaults.suggestionChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                                labelColor = MaterialTheme.colorScheme.onSurface,
                            ),
                            border = null,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RowScope.HeaderTitle(
    text: String,
    style: TextStyle = MaterialTheme.typography.titleLarge,
    weight: FontWeight = FontWeight.SemiBold,
) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onBackground,
        style = style,
        fontWeight = weight,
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
internal fun LibraryMenu(onMap: () -> Unit, onPeople: () -> Unit, onSettings: () -> Unit) = OverflowMenu { close ->
    MenuAction(R.string.map, GalleryIcons.Map) { close(); onMap() }
    MenuAction(R.string.people, GalleryIcons.Person) { close(); onPeople() }
    MenuAction(R.string.settings, GalleryIcons.Settings) { close(); onSettings() }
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
    onBatch: () -> Unit,
) {
    // Albums are of the library, and what is in the trash is not in it.
    val inLibrary = selected.none { it.isTrashed }
    val single = selected.singleOrNull()?.takeIf { inLibrary }
    OverflowMenu { close ->
        if (inLibrary) {
            MenuAction(R.string.move_to_album, GalleryIcons.Album) { close(); onMoveToAlbum() }
            MenuAction(R.string.copy_to_album, GalleryIcons.Copy) { close(); onCopyToAlbum() }
            MenuAction(R.string.create_album, GalleryIcons.Album) { close(); onCreateAlbum() }
            if (Creation.BATCH.takes(selected) && Creation.BATCH.of(selected) == selected) {
                MenuAction(R.string.batch_edit, GalleryIcons.Adjust) { close(); onBatch() }
            }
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
internal fun SelectionBar(
    selected: List<MediaItem>,
    onShare: (List<MediaItem>) -> Unit,
    onCompare: (List<MediaItem>) -> Unit,
    onCreate: () -> Unit,
    onTrash: (List<MediaItem>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val inLibrary = selected.none { it.isTrashed }
    val restores = selected.isNotEmpty() && selected.all { it.isTrashed }
    FloatingBar(modifier.padding(horizontal = 16.dp, vertical = 10.dp).widthIn(max = 420.dp).fillMaxWidth()) {
        BarAction(GalleryIcons.Share, stringResource(R.string.share)) { onShare(selected) }
        if (inLibrary) {
            BarAction(GalleryIcons.Compare, stringResource(R.string.compare), enabled = selected.size == 2) {
                onCompare(selected)
            }
            BarAction(GalleryIcons.Creations, stringResource(R.string.create), onClick = onCreate)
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
    BarItem(icon, label, color, description = description) { source ->
        clickable(source, null, enabled, role = Role.Button, onClick = onClick)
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
