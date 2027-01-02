package app.galeria.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.galeria.R
import app.galeria.data.BlurSpec
import app.galeria.data.BorderSpec
import app.galeria.data.EditGeometry
import app.galeria.data.FrameStyle
import app.galeria.data.ImageEditState
import app.galeria.data.StrokeShape
import app.galeria.data.TextOverlay
import app.galeria.data.TextPainter

/** What the row over the options of a tool sets. */
internal enum class MarkupOption { LIST, COLOR, SIZE, TURN, STRENGTH, ERASER }

internal enum class EditorColor(val argb: Int, @param:StringRes val labelRes: Int) {
    WHITE(0xFFFFFFFF.toInt(), R.string.color_white),
    BLACK(0xFF000000.toInt(), R.string.color_black),
    GRAY(0xFF8E8E93.toInt(), R.string.color_gray),
    RED(0xFFFF0000.toInt(), R.string.color_red),
    ORANGE(0xFFFF9500.toInt(), R.string.color_orange),
    YELLOW(0xFFFFE600.toInt(), R.string.color_yellow),
    GREEN(0xFF34C759.toInt(), R.string.color_green),
    LIGHT_BLUE(0xFF4FC3F7.toInt(), R.string.color_light_blue),
    BLUE(0xFF1E66F5.toInt(), R.string.color_blue),
    PURPLE(0xFF9C4DF4.toInt(), R.string.color_purple),
    PINK(0xFFFF5FA2.toInt(), R.string.color_pink),
}

/** How the tools that put something on the photo are set, which is not part of the edit. */
internal class MarkupState {
    var draw by mutableStateOf(MarkupOption.LIST)
    var text by mutableStateOf(MarkupOption.COLOR)
    var sticker by mutableStateOf(MarkupOption.LIST)
    var frame by mutableStateOf(MarkupOption.COLOR)
    var blur by mutableStateOf(MarkupOption.STRENGTH)
    var shape by mutableStateOf(StrokeShape.FREEHAND)
    var drawColor by mutableIntStateOf(EditorColor.RED.argb)
    var textColor by mutableIntStateOf(EditorColor.WHITE.argb)

    /** A percentage of the short side of the result, as the other sizes here. */
    var drawSize by mutableFloatStateOf(DRAW_SIZE)

    /** The position in the texts of the edit, or [NOTHING]. */
    var selected by mutableIntStateOf(NOTHING)

    fun selectedIn(state: ImageEditState, sticker: Boolean): TextOverlay? =
        state.texts.getOrNull(selected)?.takeIf { it.sticker == sticker }

    companion object {
        const val NOTHING = -1
        const val DRAW_SIZE = 2f
        val TEXT_SIZES = 2f..100f
        val BLUR_SIZES = 5f..100f

        val Saver = Saver<MarkupState, ArrayList<Any>>(
            save = {
                arrayListOf(
                    it.draw.name, it.text.name, it.sticker.name, it.frame.name, it.blur.name,
                    it.shape.name, it.drawColor, it.textColor, it.drawSize, it.selected,
                )
            },
            restore = { saved ->
                runCatching {
                    fun option(index: Int) = MarkupOption.valueOf(saved[index] as String)
                    MarkupState().apply {
                        draw = option(0)
                        text = option(1)
                        sticker = option(2)
                        frame = option(3)
                        blur = option(4)
                        shape = StrokeShape.valueOf(saved[5] as String)
                        drawColor = saved[6] as Int
                        textColor = saved[7] as Int
                        drawSize = saved[8] as Float
                        selected = saved[9] as Int
                    }
                }.getOrNull()
            },
        )
    }
}

/** What an option does to the edit: at once, or while it is dragged and when it is let go. */
internal class EditActions(
    val change: (ImageEditState) -> Unit,
    val drag: (ImageEditState) -> Unit,
    val settle: () -> Unit,
)

internal fun ImageEditState.withText(index: Int, text: TextOverlay): ImageEditState =
    copy(texts = texts.mapIndexed { position, other -> if (position == index) text else other })

/** In the middle of what is seen, upright, and small enough to fit in its width. */
internal fun newText(
    text: String,
    color: Int,
    sticker: Boolean,
    state: ImageEditState,
    geometry: EditGeometry,
    photoWidth: Int,
    photoHeight: Int,
): TextOverlay {
    val center = geometry.toPhoto(0.5f, 0.5f)
    val wanted = TextOverlay(
        text = text,
        x = center.x,
        y = center.y,
        color = color,
        sizeFraction = (if (sticker) 0.25f else 0.12f) * geometry.sizeScale,
        rotation = geometry.toPhotoAngle(0f),
        mirrored = state.flipHorizontal,
        sticker = sticker,
    )
    val width = TextPainter(wanted, photoWidth, photoHeight).width
    return wanted.copy(sizeFraction = wanted.sizeFraction * minOf(1f, 0.9f * geometry.outputWidth / width))
}

@Composable
internal fun DrawOptions(markup: MarkupState) {
    when (markup.draw) {
        MarkupOption.COLOR -> Palette(markup.drawColor) { markup.drawColor = it }
        MarkupOption.SIZE, MarkupOption.ERASER -> EditorSlider(
            label = stringResource(R.string.size),
            // In tenths, which are easier to read than fractions.
            value = markup.drawSize * 10f,
            range = 2f..150f,
            neutral = MarkupState.DRAW_SIZE * 10f,
            onValue = { markup.drawSize = it / 10f },
            onFinished = {},
        )
        else -> EditorOptions {
            StrokeShape.entries.forEach { shape ->
                val (icon, label) = when (shape) {
                    StrokeShape.FREEHAND -> GalleryIcons.Freehand to R.string.shape_freehand
                    StrokeShape.LINE -> GalleryIcons.Line to R.string.shape_line
                    StrokeShape.ARROW -> GalleryIcons.Arrow to R.string.shape_arrow
                    StrokeShape.RECTANGLE -> GalleryIcons.Rectangle to R.string.shape_rectangle
                    StrokeShape.CIRCLE -> GalleryIcons.Circle to R.string.shape_circle
                }
                val selected = shape == markup.shape
                Box(
                    Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .selectable(selected, role = Role.RadioButton) { markup.shape = shape },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        icon,
                        stringResource(label),
                        tint = if (selected) EditorAccent else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
    EditorOptions {
        RoundOption(GalleryIcons.Draw, stringResource(R.string.shapes), markup.draw == MarkupOption.LIST) {
            markup.draw = MarkupOption.LIST
        }
        ColorOption(markup.draw == MarkupOption.COLOR, markup.drawColor) { markup.draw = MarkupOption.COLOR }
        RoundOption(GalleryIcons.LineSize, stringResource(R.string.size), markup.draw == MarkupOption.SIZE) {
            markup.draw = MarkupOption.SIZE
        }
        RoundOption(GalleryIcons.Eraser, stringResource(R.string.eraser), markup.draw == MarkupOption.ERASER) {
            markup.draw = MarkupOption.ERASER
        }
    }
}

@Composable
internal fun TextOptions(
    state: ImageEditState,
    markup: MarkupState,
    geometry: EditGeometry,
    actions: EditActions,
    onAdd: () -> Unit,
    onEdit: (TextOverlay) -> Unit,
) {
    val selected = markup.selectedIn(state, sticker = false)
    when {
        selected == null -> if (state.texts.any { !it.sticker }) ToolHint(stringResource(R.string.text_select_hint))
        markup.text == MarkupOption.COLOR -> Palette(selected.color) {
            markup.textColor = it
            actions.change(state.withText(markup.selected, selected.copy(color = it)))
        }
        else -> TextSlider(markup.text, selected, state, markup, geometry, actions)
    }
    EditorOptions {
        RoundOption(GalleryIcons.Create, stringResource(R.string.add_text), selected = null, onClick = onAdd)
        if (selected != null) {
            RoundOption(GalleryIcons.Edit, stringResource(R.string.edit), selected = null) { onEdit(selected) }
            ColorOption(markup.text == MarkupOption.COLOR, selected.color) { markup.text = MarkupOption.COLOR }
            TextSettings(markup.text, { markup.text = it }, state, markup, actions)
        }
    }
}

@Composable
internal fun StickerOptions(
    state: ImageEditState,
    markup: MarkupState,
    geometry: EditGeometry,
    actions: EditActions,
    onAdd: (String) -> Unit,
) {
    val selected = markup.selectedIn(state, sticker = true)
    val option = if (selected == null) MarkupOption.LIST else markup.sticker
    if (selected == null || option == MarkupOption.LIST) {
        EditorOptions {
            STICKERS.forEach { emoji ->
                Box(
                    Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onAdd(emoji) },
                    contentAlignment = Alignment.Center,
                ) { Text(emoji, fontSize = 28.sp) }
            }
        }
    } else {
        TextSlider(option, selected, state, markup, geometry, actions)
    }
    EditorOptions {
        RoundOption(GalleryIcons.Sticker, stringResource(R.string.stickers), option == MarkupOption.LIST) {
            markup.sticker = MarkupOption.LIST
        }
        if (selected != null) TextSettings(option, { markup.sticker = it }, state, markup, actions)
    }
}

/** What a text and a sticker have in common. */
@Composable
private fun TextSettings(
    option: MarkupOption,
    onOption: (MarkupOption) -> Unit,
    state: ImageEditState,
    markup: MarkupState,
    actions: EditActions,
) {
    RoundOption(GalleryIcons.ItemSize, stringResource(R.string.size), option == MarkupOption.SIZE) {
        onOption(MarkupOption.SIZE)
    }
    RoundOption(GalleryIcons.Turn, stringResource(R.string.turn), option == MarkupOption.TURN) {
        onOption(MarkupOption.TURN)
    }
    RoundOption(GalleryIcons.Delete, stringResource(R.string.delete), selected = null) {
        actions.change(state.copy(texts = state.texts.filterIndexed { index, _ -> index != markup.selected }))
        markup.selected = MarkupState.NOTHING
    }
}

@Composable
private fun TextSlider(
    option: MarkupOption,
    selected: TextOverlay,
    state: ImageEditState,
    markup: MarkupState,
    geometry: EditGeometry,
    actions: EditActions,
) {
    fun update(text: TextOverlay) = actions.drag(state.withText(markup.selected, text))
    if (option == MarkupOption.TURN) {
        TurnSlider(selected.rotation, geometry, { update(selected.copy(rotation = it)) }, actions.settle)
    } else {
        SizeSlider(
            size = selected.sizeFraction,
            range = MarkupState.TEXT_SIZES,
            neutral = if (selected.sticker) 25f else 12f,
            geometry = geometry,
            onSize = { update(selected.copy(sizeFraction = it)) },
            onFinished = actions.settle,
        )
    }
}

@Composable
private fun SizeSlider(
    size: Float,
    range: ClosedFloatingPointRange<Float>,
    neutral: Float,
    geometry: EditGeometry,
    onSize: (Float) -> Unit,
    onFinished: () -> Unit,
) = EditorSlider(
    label = stringResource(R.string.size),
    value = (size / geometry.sizeScale * 100f).coerceIn(range),
    range = range,
    neutral = neutral,
    onValue = { onSize(it / 100f * geometry.sizeScale) },
    onFinished = onFinished,
)

@Composable
private fun TurnSlider(rotation: Float, geometry: EditGeometry, onRotation: (Float) -> Unit, onFinished: () -> Unit) = EditorSlider(
    label = stringResource(R.string.turn),
    value = geometry.toOutputAngle(rotation),
    range = -180f..180f,
    neutral = 0f,
    onValue = { onRotation(geometry.toPhotoAngle(it)) },
    onFinished = onFinished,
)

@Composable
internal fun FrameOptions(state: ImageEditState, markup: MarkupState, actions: EditActions) {
    val border = state.border
    when {
        border == null -> Unit
        markup.frame == MarkupOption.COLOR -> Palette(border.color) { actions.change(state.copy(border = border.copy(color = it))) }
        else -> EditorSlider(
            label = stringResource(R.string.thickness),
            value = (border.widthFraction * 100f),
            range = 1f..15f,
            neutral = 3f,
            onValue = { actions.drag(state.copy(border = border.copy(widthFraction = it / 100f))) },
            onFinished = actions.settle,
        )
    }
    EditorOptions {
        RoundOption(GalleryIcons.None, stringResource(R.string.border_none), border == null) {
            actions.change(state.copy(border = null))
        }
        FrameStyle.entries.forEach { style ->
            val (icon, label) = when (style) {
                FrameStyle.SOLID -> GalleryIcons.FrameSolid to R.string.frame_solid
                FrameStyle.ROUNDED -> GalleryIcons.FrameRounded to R.string.frame_rounded
                FrameStyle.LINE -> GalleryIcons.FrameLine to R.string.frame_line
                FrameStyle.DOUBLE -> GalleryIcons.FrameDouble to R.string.frame_double
                FrameStyle.INSTANT -> GalleryIcons.FrameInstant to R.string.frame_instant
            }
            RoundOption(icon, stringResource(label), border?.style == style) {
                actions.change(
                    state.copy(border = border?.copy(style = style) ?: BorderSpec(0.03f, EditorColor.WHITE.argb, style)),
                )
            }
        }
        if (border != null) {
            OptionDivider()
            ColorOption(markup.frame == MarkupOption.COLOR, border.color) { markup.frame = MarkupOption.COLOR }
            RoundOption(GalleryIcons.LineSize, stringResource(R.string.thickness), markup.frame == MarkupOption.SIZE) {
                markup.frame = MarkupOption.SIZE
            }
        }
    }
}

@Composable
internal fun BlurOptions(state: ImageEditState, markup: MarkupState, geometry: EditGeometry, actions: EditActions) {
    val blur = state.blur
    // A circle has nothing to turn.
    val option = if (blur?.linear == false && markup.blur == MarkupOption.TURN) MarkupOption.STRENGTH else markup.blur
    fun update(next: BlurSpec) = actions.drag(state.copy(blur = next))
    when {
        blur == null -> Unit
        option == MarkupOption.TURN -> TurnSlider(blur.rotation, geometry, { update(blur.copy(rotation = it)) }, actions.settle)
        option == MarkupOption.SIZE -> SizeSlider(
            size = blur.radiusFraction,
            range = MarkupState.BLUR_SIZES,
            neutral = 30f,
            geometry = geometry,
            onSize = { update(blur.copy(radiusFraction = it)) },
            onFinished = actions.settle,
        )
        else -> EditorSlider(
            label = stringResource(R.string.intensity),
            value = blur.intensity * 100f,
            range = 0f..100f,
            neutral = 50f,
            onValue = { update(blur.copy(intensity = it / 100f)) },
            onFinished = actions.settle,
        )
    }
    EditorOptions {
        RoundOption(GalleryIcons.None, stringResource(R.string.blur_none), blur == null) { actions.change(state.copy(blur = null)) }
        listOf(
            Triple(false, GalleryIcons.BlurCircular, R.string.blur_circular),
            Triple(true, GalleryIcons.BlurLinear, R.string.blur_linear),
        ).forEach { (linear, icon, label) ->
            RoundOption(icon, stringResource(label), blur?.linear == linear) {
                val center = geometry.toPhoto(0.5f, 0.5f)
                actions.change(
                    state.copy(
                        blur = blur?.copy(linear = linear) ?: BlurSpec(
                            linear = linear,
                            x = center.x,
                            y = center.y,
                            radiusFraction = 0.3f * geometry.sizeScale,
                            rotation = geometry.toPhotoAngle(0f),
                        ),
                    ),
                )
            }
        }
        if (blur != null) {
            OptionDivider()
            RoundOption(GalleryIcons.Strength, stringResource(R.string.intensity), option == MarkupOption.STRENGTH) {
                markup.blur = MarkupOption.STRENGTH
            }
            RoundOption(GalleryIcons.ItemSize, stringResource(R.string.size), option == MarkupOption.SIZE) {
                markup.blur = MarkupOption.SIZE
            }
            if (blur.linear) {
                RoundOption(GalleryIcons.Turn, stringResource(R.string.turn), option == MarkupOption.TURN) {
                    markup.blur = MarkupOption.TURN
                }
            }
        }
    }
}

@Composable
private fun OptionDivider() = VerticalDivider(Modifier.height(44.dp))

/** An option that shows the color that it changes. */
@Composable
private fun ColorOption(selected: Boolean, argb: Int, onClick: () -> Unit) =
    RoundOption(GalleryIcons.Palette, stringResource(R.string.color), selected, swatch = Color(argb), onClick = onClick)

@Composable
private fun Palette(selected: Int, onColor: (Int) -> Unit) = EditorOptions {
    EditorColor.entries.forEach { color ->
        val label = stringResource(color.labelRes)
        val chosen = color.argb == selected
        Box(
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .selectable(chosen, role = Role.RadioButton) { onColor(color.argb) }
                .semantics { contentDescription = label },
            contentAlignment = Alignment.Center,
        ) {
            if (chosen) Box(Modifier.size(42.dp).border(2.dp, EditorAccent, CircleShape))
            Box(
                Modifier
                    .size(32.dp)
                    .background(Color(color.argb), CircleShape)
                    .border(1.dp, MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f), CircleShape),
            )
        }
    }
}

/** From the emoji font of the system, so that the app carries no pictures of others. */
internal val STICKERS: List<String> = (
    "😀 😂 😍 😎 🥳 😢 😡 👍 👏 🙏 ❤️ ⭐ 🔥 🎉 🎂 🎁 🌈 ☀️ 🌙 🌸 🐶 🐱 🦋 ⚽ 🎵 ✈️ 🏖️ 💯"
    ).split(' ')
