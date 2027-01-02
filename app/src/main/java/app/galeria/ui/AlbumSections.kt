package app.galeria.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.AlbumGrid
import app.galeria.data.Creations
import app.galeria.data.LocationCluster
import app.galeria.data.LocationGrouper
import app.galeria.data.MediaItem
import app.galeria.data.MediaLocation
import app.galeria.data.MemoryGrouper
import app.galeria.data.MemorySection
import app.galeria.data.PeopleOrganizer
import app.galeria.data.PersonGroup
import java.time.LocalDate
import java.time.ZoneId

/** What the albums show below the covers. An empty one is not shown. */
internal data class AlbumSections(
    val memories: List<MemorySection> = emptyList(),
    val people: List<PersonGroup> = emptyList(),
    val places: List<LocationCluster> = emptyList(),
    val creations: List<MediaItem> = emptyList(),
    val motionPhotos: List<MediaItem> = emptyList(),
) {
    companion object {
        /** About 11 km, for the photos out of any town. */
        private const val PLACES_PER_DEGREE = 10

        /** From [items], the ones the library shows. [rawItems] are the same with the folders they are really in. */
        fun of(
            items: List<MediaItem>,
            rawItems: List<MediaItem>,
            people: Map<String, Set<String>>,
            locations: List<MediaLocation>,
            today: LocalDate = LocalDate.now(),
            zone: ZoneId = ZoneId.systemDefault(),
            withMemories: Boolean = true,
            motionPhotos: Set<String> = emptySet(),
        ): AlbumSections {
            val shown = items.associateBy { it.uri }
            return AlbumSections(
                memories = if (withMemories) MemoryGrouper.group(items, today, zone) else emptyList(),
                people = PeopleOrganizer.groups(items, people).filter { it.items.isNotEmpty() },
                places = LocationGrouper.groupByPlace(
                    locations.mapNotNull { location -> shown[location.item.uri]?.let { location.copy(item = it) } },
                    PLACES_PER_DEGREE,
                ),
                creations = Creations.of(rawItems).mapNotNull { shown[it.uri] },
                motionPhotos = items.filter { it.uri in motionPhotos },
            )
        }
    }
}

internal val SECTION_CARD_WIDTH = 104.dp

/** A title with an arrow that opens all of it, over a row with its [contents]. */
@Composable
internal fun <T> AlbumSection(title: String, contents: List<T>, onAll: () -> Unit, card: @Composable (T) -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = stringResource(R.string.view_all), onClick = onAll)
                .heightIn(min = 48.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            Icon(GalleryIcons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(contents.take(SECTION_ITEMS)) { card(it) }
        }
    }
}

private const val SECTION_ITEMS = 20

@Composable
internal fun SectionCard(item: MediaItem, name: String?, onClick: () -> Unit, width: Dp = SECTION_CARD_WIDTH) {
    Column(modifier = Modifier.width(width).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick)) {
        MediaImage(item, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(16.dp)))
        if (name != null) {
            Text(
                name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
            )
        }
    }
}

/** The sizes of the grid, side by side at the top of the menu. */
@Composable
internal fun GridPicker(grid: AlbumGrid, onGrid: (AlbumGrid) -> Unit) {
    Row(
        modifier = Modifier.padding(horizontal = 8.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AlbumGrid.entries.forEach { entry ->
            val selected = entry == grid
            val (icon, label) = when (entry) {
                AlbumGrid.HUGE -> GalleryIcons.GridHuge to R.string.grid_huge
                AlbumGrid.LARGE -> GalleryIcons.GridLarge to R.string.grid_large
                AlbumGrid.MEDIUM -> GalleryIcons.GridMedium to R.string.grid_medium
                AlbumGrid.SMALL -> GalleryIcons.GridSmall to R.string.grid_small
            }
            Icon(
                icon,
                stringResource(label),
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
                    .selectable(selected = selected, role = Role.RadioButton) { onGrid(entry) }
                    .padding(12.dp),
            )
        }
    }
}
