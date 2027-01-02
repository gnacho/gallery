package app.galeria.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.ImageEditState
import kotlin.math.roundToInt

/** What is active in the editor, and its main action. */
internal val EditorAccent = Color(0xFFFFCC33)

internal enum class EditorTool(@param:StringRes val labelRes: Int, val icon: ImageVector) {
    CROP(R.string.crop, GalleryIcons.Crop),
    ADJUST(R.string.adjust, GalleryIcons.Adjust),
    FILTER(R.string.filters, GalleryIcons.Filters),
    DRAW(R.string.draw_tool, GalleryIcons.Draw),
    MOSAIC(R.string.mosaic_tool, GalleryIcons.Mosaic),
    TEXT(R.string.text_tool, GalleryIcons.Text),
    STICKER(R.string.sticker_tool, GalleryIcons.Sticker),
    BLUR(R.string.blur_tool, GalleryIcons.Blur),
    BORDER(R.string.border, GalleryIcons.Border),
    WATERMARK(R.string.watermark, GalleryIcons.Watermark),
}

/** A slider from [lowest] to 100 in which zero changes nothing. */
internal enum class Adjustment(
    @param:StringRes val labelRes: Int,
    val icon: ImageVector,
    val lowest: Int,
    val value: (ImageEditState) -> Float,
    val change: ImageEditState.(Float) -> ImageEditState,
) {
    BRIGHTNESS(R.string.brightness, GalleryIcons.Brightness, -100, { it.brightness }, { copy(brightness = it) }),
    CONTRAST(
        R.string.contrast,
        GalleryIcons.Contrast,
        -100,
        // From half to twice the contrast.
        { if (it.contrast < 1f) (it.contrast - 1f) * 200f else (it.contrast - 1f) * 100f },
        { copy(contrast = if (it < 0f) 1f + it / 200f else 1f + it / 100f) },
    ),
    HIGHLIGHTS(R.string.highlights, GalleryIcons.Highlights, -100, { it.highlights }, { copy(highlights = it) }),
    SHADOWS(R.string.shadows, GalleryIcons.Shadows, -100, { it.shadows }, { copy(shadows = it) }),
    SATURATION(
        R.string.saturation,
        GalleryIcons.Saturation,
        -100,
        { (it.saturation - 1f) * 100f },
        { copy(saturation = 1f + it / 100f) },
    ),
    WARMTH(R.string.warmth, GalleryIcons.Warmth, -100, { it.warmth }, { copy(warmth = it) }),
    TINT(R.string.tint, GalleryIcons.Tint, -100, { it.tint }, { copy(tint = it) }),
    SHARPNESS(R.string.sharpness, GalleryIcons.Sharpness, 0, { it.sharpness }, { copy(sharpness = it) }),
    BLACK_AND_WHITE(
        R.string.black_and_white,
        GalleryIcons.BlackAndWhite,
        0,
        { it.blackAndWhite },
        { copy(blackAndWhite = it) },
    ),
}

@Composable
internal fun EditorToolbar(
    selected: EditorTool,
    onTool: (EditorTool) -> Unit,
    modifier: Modifier = Modifier,
    tools: List<EditorTool> = EditorTool.entries,
) {
    // Also after folding, which leaves room for fewer tools.
    val shown = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) { shown.bringIntoView() }
    Box(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Row(
            Modifier
                .clip(RoundedCornerShape(28.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .horizontalScroll(rememberScrollState())
                .selectableGroup()
                .padding(horizontal = 8.dp),
        ) {
            tools.forEach { tool ->
                val color = if (tool == selected) EditorAccent else MaterialTheme.colorScheme.onSurface
                Column(
                    Modifier
                        .then(if (tool == selected) Modifier.bringIntoViewRequester(shown) else Modifier)
                        .clip(RoundedCornerShape(20.dp))
                        .selectable(tool == selected, role = Role.Tab) { onTool(tool) }
                        .widthIn(min = 68.dp)
                        .heightIn(min = 56.dp)
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(tool.icon, null, tint = color, modifier = Modifier.size(22.dp))
                    Text(stringResource(tool.labelRes), color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                }
            }
        }
    }
}

/** A phone on its side, [sideways], has no height for the photo and the controls. */
@Composable
internal fun EditorPanes(
    sideways: Boolean,
    topBar: @Composable () -> Unit,
    photo: @Composable (Modifier) -> Unit,
    controls: @Composable () -> Unit,
) {
    if (sideways) {
        Row(Modifier.fillMaxSize()) {
            photo(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                topBar()
                controls()
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            topBar()
            photo(Modifier.weight(1f).fillMaxWidth())
            controls()
        }
    }
}

/** The row over the options of a tool, for what is set by dragging. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditorSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    neutral: Float,
    onValue: (Float) -> Unit,
    /** When the finger is lifted. */
    onFinished: () -> Unit,
) {
    val shown = value.roundToInt().toString()
    val rest = MaterialTheme.colorScheme.surfaceContainerHighest
    Row(Modifier.widthIn(max = 480.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            shown,
            color = EditorAccent,
            style = MaterialTheme.typography.labelLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(min = 40.dp),
        )
        Slider(
            value = value,
            onValueChange = { onValue(it.roundToInt().toFloat()) },
            onValueChangeFinished = onFinished,
            valueRange = range,
            modifier = Modifier.weight(1f).semantics {
                contentDescription = label
                stateDescription = shown
            },
            thumb = { Box(Modifier.size(22.dp).background(EditorAccent, CircleShape)) },
            track = {
                // Filled from zero, which is in the middle when there are values on both sides.
                Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                    fun at(point: Float) =
                        Offset((point - range.start) / (range.endInclusive - range.start) * size.width, center.y)
                    drawLine(rest, at(range.start), at(range.endInclusive), size.height, StrokeCap.Round)
                    drawLine(EditorAccent, at(0f.coerceIn(range)), at(value), size.height, StrokeCap.Round)
                }
            },
        )
        IconButton(
            onClick = {
                onValue(neutral)
                onFinished()
            },
            enabled = value.roundToInt() != neutral.roundToInt(),
        ) {
            Icon(GalleryIcons.Restore, stringResource(R.string.reset_value, label))
        }
    }
}

/** The options of a tool: in the middle if they fit, and otherwise scrolling. */
@Composable
internal fun EditorOptions(content: @Composable RowScope.() -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/**
 * A round option with its name below. [selected] is null for one that only does something, [changed] marks the ones
 * that do something to the photo, and a [swatch] takes the place of the icon.
 */
@Composable
internal fun RoundOption(
    icon: ImageVector,
    label: String,
    selected: Boolean?,
    changed: Boolean = false,
    swatch: Color? = null,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .then(
                if (selected == null) Modifier.clickable(role = Role.Button, onClick = onClick)
                else Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
            )
            .widthIn(min = 68.dp, max = 92.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
            .padding(vertical = 4.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .background(if (selected == true) EditorAccent else MaterialTheme.colorScheme.surfaceContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (swatch != null) {
                Box(Modifier.size(24.dp).background(swatch, CircleShape).border(2.dp, if (selected == true) Color.Black else Color.White, CircleShape))
            } else {
                Icon(
                    icon,
                    null,
                    tint = if (selected == true) Color.Black else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
        Text(
            label,
            color = if (changed) EditorAccent else MaterialTheme.colorScheme.onSurface,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
internal fun ToolHint(text: String) = Text(
    text,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
)

@Composable
internal fun EditorChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = EditorAccent, selectedLabelColor = Color.Black),
    )
}
