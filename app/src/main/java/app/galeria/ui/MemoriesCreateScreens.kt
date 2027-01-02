package app.galeria.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.MediaItem
import app.galeria.data.MemoryGrouper
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.ZoneId

@Composable
internal fun MemoriesScreen(items: List<MediaItem>, onOpen: (MediaItem) -> Unit, slideshowSeconds: Int = 4) {
    val memories = remember(items) { MemoryGrouper.group(items, LocalDate.now(), ZoneId.systemDefault()) }
    var playingYear by rememberSaveable { mutableStateOf<Int?>(null) }
    val playing = memories.firstOrNull { it.year == playingYear }
    var annualVisible by rememberSaveable { mutableStateOf(false) }
    if (annualVisible) {
        AnnualReviewScreen(items = items, onOpen = onOpen, onClose = { annualVisible = false })
        return
    }
    if (playing != null) {
        OnDark {
            Slideshow(items = playing.items, title = stringResource(R.string.memory_of_year, playing.year), slideshowSeconds = slideshowSeconds) {
                playingYear = null
            }
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        item { DestinationTitle(stringResource(R.string.memories)) }
        item {
            OutlinedButton(onClick = { annualVisible = true }, modifier = Modifier.padding(bottom = 16.dp)) {
                Text(stringResource(R.string.annual_summary))
            }
        }
        if (memories.isEmpty()) {
            item {
                MessageDestination(
                    stringResource(R.string.no_memories_title),
                    stringResource(R.string.no_memories_message),
                )
            }
        } else {
            items(memories, key = { it.year }) { memory ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(stringResource(R.string.on_this_day), color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
                                Text(memory.year.toString(), style = MaterialTheme.typography.headlineMedium)
                            }
                            IconButton(onClick = { playingYear = memory.year }) {
                                Icon(GalleryIcons.Slideshow, stringResource(R.string.play_memory))
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(memory.items, key = { it.uri }) { item ->
                                Box(modifier = Modifier.width(180.dp).height(180.dp)) {
                                    MediaGridCell(item, onClick = { onOpen(item) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun Slideshow(items: List<MediaItem>, title: String, slideshowSeconds: Int = 4, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val pager = rememberPagerState(pageCount = { items.size })
    LaunchedEffect(pager.currentPage, items) {
        if (items.isNotEmpty()) {
            delay(slideshowSeconds * 1000L)
            pager.animateScrollToPage((pager.currentPage + 1) % items.size)
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            MediaImage(items[page], modifier = Modifier.fillMaxSize())
        }
        Row(
            modifier = Modifier.fillMaxWidth().background(Color(0x88000000)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(GalleryIcons.Close, stringResource(R.string.close_slideshow)) }
            Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            Text("${pager.currentPage + 1}/${items.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun CreateScreen(
    selectedItems: List<MediaItem>,
    running: Creation?,
    onCreate: (Creation) -> Unit,
) {
    val wide: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
    LazyVerticalGrid(
        // The names need more room with a larger font.
        columns = GridCells.Adaptive((84 * LocalDensity.current.fontScale).dp),
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(span = wide) { DestinationTitle(stringResource(R.string.create)) }
        item(span = wide) {
            Text(
                stringResource(if (selectedItems.isEmpty()) R.string.create_help else R.string.create_help_selected),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (selectedItems.isNotEmpty()) {
            item(span = wide) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(selectedItems, key = { it.uri }) { item ->
                        Box(modifier = Modifier.size(72.dp)) { MediaGridCell(item, onClick = {}) }
                    }
                }
            }
        }
        items(Creation.entries) { creation -> CreationTile(creation, enabled = running == null) { onCreate(creation) } }
        if (running != null) {
            item(span = wide) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(if (running == Creation.VIDEO) R.string.exporting else R.string.saving))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
        item(span = wide) {
            Text(
                stringResource(R.string.ai_notice),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun CreationTile(creation: Creation, enabled: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
            .padding(vertical = 8.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(56.dp).background(creation.color, CircleShape), contentAlignment = Alignment.Center) {
            Icon(creation.icon, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Text(
            stringResource(creation.labelRes),
            color = MaterialTheme.colorScheme.onBackground,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
