package app.galeria.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.GalleryContentFilter
import app.galeria.data.GallerySettings
import app.galeria.data.SortOrder

private const val SOURCE_URL = "https://github.com/gnacho/gallery"

@Composable
internal fun SettingsScreen(
    settings: GallerySettings,
    hiddenAlbums: Set<Long>,
    onSettings: (GallerySettings) -> Unit,
    onUnhideAlbum: (Long) -> Unit,
    onLink: (String) -> Unit,
    onClose: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(GalleryIcons.Back, stringResource(R.string.back), onClick = onClose)
            DestinationTitle(stringResource(R.string.settings))
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ListCard {
                SettingToggle(R.string.show_videos, stringResource(R.string.show_videos_subtitle), settings.showVideos) {
                    onSettings(settings.copy(showVideos = it))
                }
                SettingDivider()
                SettingToggle(
                    R.string.hide_small_images,
                    stringResource(R.string.hide_small_images_subtitle, GalleryContentFilter.SMALL_SIDE),
                    settings.hideSmallImages,
                ) { onSettings(settings.copy(hideSmallImages = it)) }
                SettingDivider()
                Column(modifier = Modifier.padding(16.dp)) {
                    SettingText(stringResource(R.string.sort_order), stringResource(R.string.sort_order_subtitle))
                    FlowRow(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SortOrder.entries.forEach { order ->
                            FilterChip(
                                selected = settings.sortOrder == order,
                                onClick = { onSettings(settings.copy(sortOrder = order)) },
                                label = { Text(stringResource(order.labelRes())) },
                            )
                        }
                    }
                }
            }
            ListCard {
                SettingToggle(R.string.rotate_viewer, stringResource(R.string.rotate_viewer_subtitle), settings.rotateViewer) {
                    onSettings(settings.copy(rotateViewer = it))
                }
                SettingDivider()
                SettingToggle(R.string.autoplay_videos, stringResource(R.string.autoplay_videos_subtitle), settings.autoplayVideos) {
                    onSettings(settings.copy(autoplayVideos = it))
                }
                SettingDivider()
                Column(modifier = Modifier.padding(16.dp)) {
                    val title = stringResource(R.string.slideshow_interval)
                    val seconds = pluralStringResource(R.plurals.slideshow_seconds, settings.slideshowSeconds, settings.slideshowSeconds)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SettingText(title, stringResource(R.string.slideshow_interval_subtitle), Modifier.weight(1f))
                        Text(seconds, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp))
                    }
                    Slider(
                        value = settings.slideshowSeconds.toFloat(),
                        onValueChange = { onSettings(settings.copy(slideshowSeconds = it.toInt().coerceIn(2, 15))) },
                        valueRange = 2f..15f,
                        steps = 12,
                        modifier = Modifier.semantics {
                            contentDescription = title
                            stateDescription = seconds
                        },
                    )
                }
            }
            ListCard {
                SettingToggle(R.string.side_panel, stringResource(R.string.side_panel_subtitle), settings.sidePanel) {
                    onSettings(settings.copy(sidePanel = it))
                }
                SettingDivider()
                SettingToggle(R.string.dynamic_color, stringResource(R.string.dynamic_color_subtitle), settings.dynamicColor) {
                    onSettings(settings.copy(dynamicColor = it))
                }
            }
            ListCard {
                SettingToggle(R.string.memories, stringResource(R.string.memories_subtitle), settings.memories) {
                    onSettings(settings.copy(memories = it))
                }
                SettingDivider()
                SettingToggle(R.string.private_entry, stringResource(R.string.private_entry_subtitle), settings.privateEntry) {
                    onSettings(settings.copy(privateEntry = it))
                }
                SettingDivider()
                Column(modifier = Modifier.padding(16.dp)) {
                    SettingText(
                        stringResource(R.string.hidden_albums),
                        stringResource(if (hiddenAlbums.isEmpty()) R.string.no_hidden_albums else R.string.hidden_albums_subtitle),
                    )
                    hiddenAlbums.sorted().forEach { albumId ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(R.string.hidden_album_item, albumId), modifier = Modifier.weight(1f))
                            IconButton(onClick = { onUnhideAlbum(albumId) }) {
                                Icon(GalleryIcons.Visibility, contentDescription = stringResource(R.string.unhide_album, albumId))
                            }
                        }
                    }
                }
            }
            ListCard {
                val context = LocalContext.current
                val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
                SettingText(
                    stringResource(R.string.about, stringResource(R.string.app_name)),
                    stringResource(R.string.about_version, version),
                    Modifier.padding(16.dp),
                )
                SettingDivider()
                SettingLink(R.string.about_license, stringResource(R.string.about_license_name)) { onLink("$SOURCE_URL/blob/main/LICENSE") }
                SettingDivider()
                SettingLink(R.string.about_source, SOURCE_URL.removePrefix("https://")) { onLink(SOURCE_URL) }
                SettingDivider()
                SettingLink(R.string.about_feedback, stringResource(R.string.about_feedback_subtitle)) { onLink("$SOURCE_URL/issues") }
            }
        }
    }
}

@Composable
private fun SettingToggle(@StringRes title: Int, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
            .heightIn(min = 48.dp)
            .padding(16.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingText(stringResource(title), subtitle, Modifier.weight(1f))
        // The whole row is the switch.
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingLink(@StringRes title: Int, subtitle: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SettingText(stringResource(title), subtitle, Modifier.weight(1f))
        Icon(GalleryIcons.Forward, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingText(title: String, subtitle: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(
            subtitle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun SettingDivider() = HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

@StringRes
private fun SortOrder.labelRes(): Int = when (this) {
    SortOrder.DATE_DESC -> R.string.sort_date_desc
    SortOrder.DATE_ASC -> R.string.sort_date_asc
    SortOrder.NAME_ASC -> R.string.sort_name_asc
}
