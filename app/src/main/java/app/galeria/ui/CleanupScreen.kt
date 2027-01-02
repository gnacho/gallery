package app.galeria.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.Cleanup
import app.galeria.data.CleanupResult
import app.galeria.data.MediaItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal enum class CleanupKind(@param:StringRes val title: Int, @param:StringRes val help: Int, val icon: ImageVector) {
    DUPLICATES(R.string.cleanup_duplicates, R.string.cleanup_duplicates_help, GalleryIcons.Copy),
    LARGE(R.string.cleanup_large, R.string.cleanup_large_help, GalleryIcons.Video),
    SCREENSHOTS(R.string.cleanup_screenshots, R.string.cleanup_screenshots_help, GalleryIcons.Photo),
    ;

    fun of(result: CleanupResult): List<MediaItem> = when (this) {
        DUPLICATES -> result.duplicates.flatten()
        LARGE -> result.large
        SCREENSHOTS -> result.screenshots
    }
}

/** Suggestions of what to delete among [items], what the library shows: hidden albums and the vault stay out. */
@Composable
internal fun CleanupScreen(
    cleanup: CleanupViewModel,
    items: List<MediaItem>,
    onTrash: (List<MediaItem>) -> Unit,
    onOpen: (MediaItem) -> Unit,
    onClose: () -> Unit,
) {
    val found = cleanup.result
    val result = remember(found, items) { found?.within(items) }
    val kind = cleanup.opened
    BackHandler { if (kind != null) cleanup.open(null) else onClose() }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (kind != null) cleanup.open(null) else onClose() }) {
                Icon(GalleryIcons.Back, stringResource(R.string.back))
            }
            Text(
                stringResource(kind?.title ?: R.string.cleanup),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(vertical = 14.dp).semantics { heading() },
            )
        }
        if (kind != null && result != null) {
            CleanupFiles(kind, result, cleanup.selected, { cleanup.selected = it }, onTrash, onOpen)
        } else {
            CleanupSummary(cleanup, result, onAnalyze = { cleanup.analyze(items) })
        }
    }
}

@Composable
private fun CleanupSummary(cleanup: CleanupViewModel, result: CleanupResult?, onAnalyze: () -> Unit) {
    val progress = cleanup.progress
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(stringResource(R.string.cleanup_help), color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (progress != null) {
            Text(stringResource(R.string.cleanup_searching, (progress * 100).toInt()))
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
            OutlinedButton(onClick = cleanup::cancel) { Text(stringResource(R.string.cancel)) }
            return@Column
        }
        if (result == null) {
            Button(onClick = onAnalyze) { Text(stringResource(R.string.cleanup_search)) }
            return@Column
        }
        ListCard {
            CleanupKind.entries.forEach { kind ->
                val skipped = kind == CleanupKind.DUPLICATES && cleanup.duplicatesSkipped
                val files = kind.of(result)
                // Of the duplicates, what would go: one of each stays.
                val extra = if (kind == CleanupKind.DUPLICATES) result.duplicates.flatMap { it.drop(1) } else files
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = files.isNotEmpty()) { cleanup.open(kind) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(kind.icon, null)
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 14.dp)) {
                        Text(stringResource(kind.title))
                        Text(
                            when {
                                skipped -> stringResource(R.string.cleanup_needs_location)
                                files.isEmpty() -> stringResource(R.string.cleanup_nothing)
                                else -> pluralStringResource(
                                    R.plurals.cleanup_files, extra.size, extra.size, formatBytes(extra.sumOf { it.sizeBytes }),
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (files.isNotEmpty()) Icon(GalleryIcons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        OutlinedButton(onClick = onAnalyze) { Text(stringResource(R.string.cleanup_search_again)) }
    }
}

@Composable
private fun CleanupFiles(
    kind: CleanupKind,
    result: CleanupResult,
    selected: Set<String>,
    onSelected: (Set<String>) -> Unit,
    onTrash: (List<MediaItem>) -> Unit,
    onOpen: (MediaItem) -> Unit,
) {
    val files = remember(kind, result) { kind.of(result) }
    val groups = if (kind == CleanupKind.DUPLICATES) result.duplicates else emptyList()
    // What is shown as marked is what would go, never more.
    val marked = remember(files, groups, selected) { Cleanup.deletable(files, groups, selected) }
    val markedUris = remember(marked) { marked.mapTo(HashSet()) { it.uri } }

    fun LazyGridScope.tiles(tiles: List<MediaItem>, keeps: Boolean) {
        items(tiles, key = { it.uri }) { item ->
            val checked = item.uri in markedUris
            CleanupTile(
                item = item,
                kind = kind,
                checked = checked,
                // The only copy that is not marked.
                kept = keeps && !checked && tiles.count { it.uri !in markedUris } == 1,
                onToggle = { onSelected(if (checked) markedUris - item.uri else markedUris + item.uri) },
                onOpen = { onOpen(item) },
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column {
                    Text(stringResource(kind.help), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (files.isEmpty()) {
                        Text(stringResource(R.string.cleanup_nothing), modifier = Modifier.padding(top = 16.dp))
                    } else {
                        TextButton(
                            onClick = { onSelected(if (marked.isEmpty()) files.mapTo(HashSet()) { it.uri } else emptySet()) },
                        ) { Text(stringResource(if (marked.isEmpty()) R.string.select_all else R.string.cleanup_select_none)) }
                    }
                }
            }
            if (kind == CleanupKind.DUPLICATES) {
                groups.forEach { copies ->
                    item(key = "group ${copies.first().uri}", span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            pluralStringResource(
                                R.plurals.cleanup_copies, copies.size, copies.size, formatBytes(copies.first().sizeBytes),
                            ),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 8.dp).semantics { heading() },
                        )
                    }
                    tiles(copies, keeps = true)
                }
            } else {
                tiles(files, keeps = false)
            }
        }
        if (files.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    pluralStringResource(
                        R.plurals.cleanup_marked, marked.size, marked.size, formatBytes(marked.sumOf { it.sizeBytes }),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = { onTrash(marked) }, enabled = marked.isNotEmpty()) {
                    Text(stringResource(R.string.move_to_trash))
                }
            }
        }
    }
}

@Composable
private fun CleanupTile(
    item: MediaItem,
    kind: CleanupKind,
    checked: Boolean,
    kept: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val locale = LocalConfiguration.current.locales[0]
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                role = Role.Checkbox,
                onLongClickLabel = stringResource(R.string.cleanup_view),
                onLongClick = onOpen,
                // The one that stays is opened: there is nothing to mark.
                onClickLabel = if (kept) stringResource(R.string.cleanup_view) else null,
                onClick = if (kept) onOpen else onToggle,
            )
            .semantics { toggleableState = ToggleableState(checked) },
    ) {
        Box {
            MediaImage(item, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)))
            val mark = Modifier.align(Alignment.BottomEnd).padding(6.dp).size(24.dp)
            if (checked) {
                Icon(
                    GalleryIcons.Checked,
                    null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = mark.background(Color.White, CircleShape),
                )
            } else if (!kept) {
                Box(modifier = mark.background(Color(0x66000000), CircleShape).border(1.5.dp, Color.White, CircleShape))
            }
        }
        val detail = when {
            kept -> stringResource(R.string.cleanup_kept)
            kind == CleanupKind.SCREENSHOTS -> item.dateTakenMillis?.let {
                Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale))
            }
            else -> formatBytes(item.sizeBytes)
        }
        Column(modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)) {
            Text(
                item.bucketName ?: item.displayName,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) {
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (kept) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
