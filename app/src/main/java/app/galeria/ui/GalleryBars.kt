package app.galeria.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.AlbumSummary

/** A round button on a grey disc, as the actions at the top of a screen. */
@Composable
internal fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = modifier.padding(start = 6.dp),
        colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) { Icon(icon, label) }
}

/** The floating bar of a narrow screen: the three destinations and, apart, search. */
@Composable
internal fun GalleryBottomBar(
    selected: GalleryDestination,
    onDestination: (GalleryDestination) -> Unit,
    onSearch: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .background(MaterialTheme.colorScheme.surfaceContainer, CircleShape)
                .padding(6.dp),
        ) {
            GalleryDestination.navigation.forEach { destination ->
                val color = contentColor(destination == selected)
                Column(
                    modifier = Modifier.weight(1f).navigationItem(destination, selected, CircleShape) {
                        onDestination(destination)
                    }.padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(destination.icon(), null, tint = color, modifier = Modifier.size(22.dp))
                    Text(
                        stringResource(destination.labelRes),
                        color = color,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        IconButton(
            onClick = onSearch,
            modifier = Modifier.size(56.dp),
            colors = IconButtonDefaults.iconButtonColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) { Icon(GalleryIcons.Search, stringResource(R.string.search)) }
    }
}

/** The side panel of a wide screen. Closed, it keeps only the icons of the destinations. */
@Composable
internal fun GallerySidePanel(
    selected: GalleryDestination,
    open: Boolean,
    albums: List<AlbumSummary>,
    onToggle: () -> Unit,
    onDestination: (GalleryDestination) -> Unit,
    onAlbum: (Long) -> Unit,
) {
    Column(
        modifier = Modifier.width(if (open) 200.dp else 72.dp).fillMaxHeight().padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (open) {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
            }
            IconButton(onClick = onToggle) {
                Icon(GalleryIcons.Panel, stringResource(if (open) R.string.collapse_panel else R.string.expand_panel))
            }
        }
        Spacer(Modifier.size(8.dp))
        GalleryDestination.navigation.forEach { destination ->
            val color = contentColor(destination == selected)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationItem(destination, selected, RoundedCornerShape(16.dp)) { onDestination(destination) }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    destination.icon(),
                    if (open) null else stringResource(destination.labelRes),
                    tint = color,
                    modifier = Modifier.size(24.dp),
                )
                if (open) {
                    Text(
                        stringResource(destination.labelRes),
                        color = color,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 14.dp),
                    )
                }
            }
        }
        if (open && albums.isNotEmpty()) {
            Text(
                stringResource(R.string.albums),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 12.dp, top = 16.dp, bottom = 4.dp),
            )
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(albums, key = { it.id }) { album ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .selectable(selected = false, role = Role.Button) { onAlbum(album.id) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Decoration: the row is already named by the album.
                        MediaImage(album.cover, Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).clearAndSetSemantics {})
                        Text(
                            album.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                        )
                        Text(
                            album.count.toString(),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun contentColor(selected: Boolean): Color =
    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface

@Composable
private fun Modifier.navigationItem(
    destination: GalleryDestination,
    selected: GalleryDestination,
    shape: androidx.compose.ui.graphics.Shape,
    onClick: () -> Unit,
): Modifier = testTag("nav_${destination.name}")
    .clip(shape)
    .background(if (destination == selected) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent)
    .selectable(selected = destination == selected, role = Role.Tab, onClick = onClick)

private fun GalleryDestination.icon(): ImageVector = when (this) {
    GalleryDestination.Photos -> GalleryIcons.Photos
    GalleryDestination.Albums -> GalleryIcons.Albums
    GalleryDestination.Create -> GalleryIcons.Create
    GalleryDestination.Memories -> GalleryIcons.Memories
}
