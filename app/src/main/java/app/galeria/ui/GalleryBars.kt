package app.galeria.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.galeria.R
import app.galeria.data.AlbumSummary

/** What floats over the content, all with the same fine edge. */
internal val floatingColor: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainerHigh
internal val floatingBorder: BorderStroke
    @Composable get() = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f))

/** A round button on a grey disc, as the actions at the top of a screen. */
@Composable
internal fun RoundButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    OutlinedIconButton(
        onClick = onClick,
        modifier = modifier.padding(start = 6.dp),
        colors = IconButtonDefaults.outlinedIconButtonColors(containerColor = floatingColor),
        border = floatingBorder,
    ) { Icon(icon, label) }
}

/** The height of a floating bar and of the buttons beside it, with room for the label in a larger font. */
@Composable
private fun barHeight(): Dp = with(LocalDensity.current) { (38.dp + BarLineHeight.toDp()).coerceAtLeast(52.dp) }

private val BarLineHeight = 13.sp

/** The actions of a floating bar, each one a [BarItem]. */
@Composable
internal fun FloatingBar(
    modifier: Modifier = Modifier,
    color: Color = floatingColor,
    /** Keeps the names at both ends away from the round corners. */
    inset: Dp = 6.dp,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .height(barHeight())
            .background(color, CircleShape)
            .border(floatingBorder, CircleShape)
            .padding(horizontal = inset, vertical = 2.dp),
        content = content,
    )
}

/** A round button beside a [FloatingBar], as tall as it is. */
@Composable
internal fun FloatingButton(icon: ImageVector, label: String, color: Color = floatingColor, onClick: () -> Unit) {
    OutlinedIconButton(
        onClick = onClick,
        modifier = Modifier.size(barHeight()),
        colors = IconButtonDefaults.outlinedIconButtonColors(containerColor = color),
        border = floatingBorder,
    ) { Icon(icon, label) }
}

/**
 * An icon with its name below. Only the [background] and the touch feedback have the round shape: clipping the item
 * to it would cut the corners of the name. [action] makes it clickable, reporting to the given source.
 */
@Composable
internal fun RowScope.BarItem(
    icon: ImageVector,
    label: String,
    color: Color,
    background: Color = Color.Transparent,
    description: String? = null,
    action: Modifier.(MutableInteractionSource) -> Modifier,
) {
    val source = remember { MutableInteractionSource() }
    Box(modifier = Modifier.weight(1f).fillMaxHeight().action(source), contentAlignment = Alignment.Center) {
        Box(Modifier.matchParentSize().clip(CircleShape).background(background).indication(source, ripple()))
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, description, tint = color, modifier = Modifier.size(24.dp))
            Text(
                label,
                color = color,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Normal,
                    lineHeight = BarLineHeight,
                    letterSpacing = 0.sp,
                ),
                maxLines = 1,
                softWrap = false,
                // Smaller before cut, where a large font leaves no room.
                autoSize = TextAutoSize.StepBased(minFontSize = 5.sp, maxFontSize = 10.sp, stepSize = 0.25.sp),
            )
        }
    }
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
        FloatingBar(Modifier.weight(1f), inset = 2.dp) {
            GalleryDestination.navigation.forEach { destination ->
                BarItem(
                    icon = destination.icon(),
                    label = stringResource(destination.labelRes),
                    color = contentColor(destination == selected),
                    background = itemBackground(destination == selected),
                ) { source ->
                    testTag("nav_${destination.name}")
                        .selectable(destination == selected, source, null, role = Role.Tab) { onDestination(destination) }
                }
            }
        }
        FloatingButton(GalleryIcons.Search, stringResource(R.string.search), onClick = onSearch)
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
                    .testTag("nav_${destination.name}")
                    .clip(RoundedCornerShape(16.dp))
                    .background(itemBackground(destination == selected))
                    .selectable(selected = destination == selected, role = Role.Tab) { onDestination(destination) }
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
private fun itemBackground(selected: Boolean): Color =
    if (selected) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f) else Color.Transparent

private fun GalleryDestination.icon(): ImageVector = when (this) {
    GalleryDestination.Photos -> GalleryIcons.Photos
    GalleryDestination.Albums -> GalleryIcons.Albums
    GalleryDestination.Create -> GalleryIcons.Creations
    GalleryDestination.Memories -> GalleryIcons.Memories
}
