package app.galeria.ui

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import app.galeria.R
import app.galeria.data.AutoAdjust
import app.galeria.data.CropRatio
import app.galeria.data.EditGeometry
import app.galeria.data.EditHistory
import app.galeria.data.ImageEditState
import app.galeria.data.ImageEditorRenderer
import app.galeria.data.ImageFilter
import app.galeria.data.MediaItem
import app.galeria.data.OriginalMedia
import app.galeria.data.TextOverlay
import app.galeria.data.WatermarkSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** More could not be read on a photo. */
private const val MAX_TEXT = 200

private enum class EditorDialog { NONE, TEXT, EDIT_TEXT, WATERMARK, DISCARD }

/** What a narrow top bar holds besides the name of the save button: three icons, the back button and the margins. */
private val BesideSave = 250.dp

/** A rendered edit. The crop tool gets it [uncropped] and turns it by itself. */
private class EditorPreview(val bitmap: Bitmap, val uncropped: Boolean)

@Composable
internal fun EditorScreen(
    item: MediaItem,
    onClose: () -> Unit,
    onSaved: () -> Unit,
    /** For a save that ends once another item has taken the editor. [error] is null when it worked. */
    onSavedInBackground: (error: Throwable?) -> Unit,
    /** True once another item is waiting for the editor, even before a frame has put it here. */
    isReplaced: () -> Boolean = { false },
    save: (MediaItem, ImageEditState) -> Unit = LocalContext.current.let { context ->
        { edited, state ->
            ImageEditorRenderer.save(context.contentResolver, edited, state, OriginalMedia.canReadLocation(context))
        }
    },
) {
    val context = LocalContext.current
    // Outside the key, so that changing the item does not leave a save without its report.
    val saves = remember { ViewModelProvider(context as ComponentActivity)[EditorSaves::class.java] }
    var error by rememberSaveable(item.uri) { mutableStateOf<String?>(null) }
    val saveFailed = stringResource(R.string.save_failed)
    val finished = saves.finished
    LaunchedEffect(finished) {
        finished.forEach {
            when {
                it.uri != item.uri || isReplaced() -> onSavedInBackground(it.failure)
                it.failure == null -> onSaved()
                else -> {
                    Log.w("EditorScreen", "Cannot save the edited copy", it.failure)
                    error = saveFailed
                }
            }
        }
        saves.reported(finished)
    }
    // Everything about an edit belongs to its item: another one starts clean.
    key(item.uri) {
        ItemEditor(
            item = item,
            saving = saves.isRunning(item.uri),
            error = error,
            onClose = onClose,
            onSave = { state ->
                error = null
                saves.start(item.uri) { save(item, state) }
            },
        )
    }
}

@Composable
private fun ItemEditor(
    item: MediaItem,
    saving: Boolean,
    error: String?,
    onClose: () -> Unit,
    onSave: (ImageEditState) -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    var history by rememberSaveable(stateSaver = EditHistorySaver) { mutableStateOf(EditHistory()) }
    val state = history.state
    val markup = rememberSaveable(saver = MarkupState.Saver) { MarkupState() }
    var tool by rememberSaveable { mutableStateOf(EditorTool.ADJUST) }
    var adjustment by rememberSaveable { mutableStateOf(Adjustment.BRIGHTNESS) }
    var dialog by rememberSaveable { mutableStateOf(EditorDialog.NONE) }
    var draftText by rememberSaveable { mutableStateOf("") }
    var draftWatermark by rememberSaveable { mutableStateOf("") }
    val actions = EditActions(
        change = { history = history.change(it) },
        drag = { history = history.drag(it) },
        settle = { history = history.settle() },
    )
    val goTo = { next: EditHistory ->
        // The selection is a position, which would now be that of another text.
        if (next.state.texts.size != history.state.texts.size) markup.selected = MarkupState.NOTHING
        history = next
    }
    val close = { if (state.hasChanges) dialog = EditorDialog.DISCARD else onClose() }
    // Consumed while saving: the editor has to be here to report how it ends.
    BackHandler { if (!saving) close() }
    val source by produceState<Bitmap?>(initialValue = null, item.uri) {
        value = runCatching {
            withContext(Dispatchers.IO) {
                resolver.loadThumbnail(
                    Uri.parse(item.uri),
                    Size(ImageEditorRenderer.PREVIEW_SIZE, ImageEditorRenderer.PREVIEW_SIZE),
                    null,
                )
            }
        }.getOrNull()
    }
    val addText = { text: String, color: Int, sticker: Boolean ->
        source?.let {
            val added = newText(text, color, sticker, state, EditGeometry(it.width, it.height, state), it.width, it.height)
            actions.change(state.copy(texts = state.texts + added))
            markup.selected = state.texts.size
        }
    }
    var preview by remember { mutableStateOf<EditorPreview?>(null) }
    LaunchedEffect(source) {
        val photo = source ?: return@LaunchedEffect
        // What is drawn or moved over the photo does not need its pixels again.
        var plain: Pair<ImageEditState, Bitmap>? = null
        // One at a time and always the latest: a slider asks for more of them than can be rendered.
        snapshotFlow { history.state.let { if (tool == EditorTool.CROP) it.uncropped() to true else it to false } }
            .collect { (edit, uncropped) ->
                val bitmap = withContext(Dispatchers.Default) {
                    val key = edit.undecorated()
                    val pixels = plain?.takeIf { it.first == key }?.second
                        ?: ImageEditorRenderer.renderPhoto(photo, key).also { plain = key to it }
                    pixels.copy(Bitmap.Config.ARGB_8888, true)
                        .also { ImageEditorRenderer.decorate(it, photo.width, photo.height, edit) }
                }
                preview = EditorPreview(bitmap, uncropped)
            }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val controls: @Composable () -> Unit = {
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 20.dp))
            }
            // As tall for every tool, so that the photo does not change its size with each of them.
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(min = 144.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
            ) {
                ToolOptions(
                    tool = tool,
                    state = state,
                    source = source,
                    adjustment = adjustment,
                    onAdjustment = { adjustment = it },
                    markup = markup,
                    actions = actions,
                    onAddText = {
                        draftText = ""
                        dialog = EditorDialog.TEXT
                    },
                    onEditText = {
                        draftText = it.text
                        dialog = EditorDialog.EDIT_TEXT
                    },
                    onSticker = { addText(it, EditorColor.WHITE.argb, true) },
                    onEditWatermark = {
                        draftWatermark = state.watermark?.takeIf { !it.lunar }?.text.orEmpty()
                        dialog = EditorDialog.WATERMARK
                    },
                )
            }
            EditorToolbar(selected = tool, onTool = { tool = it })
        }
        val photo: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                val shown = preview
                when {
                    shown == null -> CircularProgressIndicator()
                    shown.uncropped && tool == EditorTool.CROP -> CropView(
                        photo = shown.bitmap,
                        state = state,
                        onCrop = { actions.drag(history.state.copy(crop = it)) },
                        onFinished = actions.settle,
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Leaving the crop tool, until the cropped preview arrives.
                    shown.uncropped -> Unit
                    else -> source?.let {
                        EditedPhoto(
                            preview = shown.bitmap,
                            photo = it,
                            tool = tool,
                            markup = markup,
                            history = { history },
                            onHistory = { next -> history = next },
                        )
                    }
                }
            }
        }
        val sideways = maxHeight < 480.dp && maxWidth > maxHeight
        val narrow = sideways || maxWidth < 420.dp
        val topBar: @Composable () -> Unit = {
            BoxWithConstraints {
                val saveLabel = stringResource(if (saving) R.string.saving else R.string.save)
                val saveWidth = rememberTextMeasurer().measure(saveLabel, MaterialTheme.typography.labelLarge, maxLines = 1).size.width
                val saveFits = !narrow || saveWidth <= with(LocalDensity.current) { (maxWidth - BesideSave).roundToPx() }
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundButton(GalleryIcons.Back, stringResource(R.string.close_editor)) { if (!saving) close() }
                    // Scrolls rather than pushing out the button to save, when the letters are large.
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState(), reverseScrolling = true),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { goTo(history.undo()) }, enabled = history.canUndo && !saving) {
                            Icon(GalleryIcons.Undo, stringResource(R.string.undo))
                        }
                        IconButton(onClick = { goTo(history.redo()) }, enabled = history.canRedo && !saving) {
                            Icon(GalleryIcons.Redo, stringResource(R.string.redo))
                        }
                        val reset = { goTo(history.change(ImageEditState())) }
                        val canReset = state.hasChanges && !saving
                        if (narrow) {
                            IconButton(onClick = reset, enabled = canReset) {
                                Icon(GalleryIcons.Restore, stringResource(R.string.reset))
                            }
                        } else {
                            TextButton(
                                onClick = reset,
                                enabled = canReset,
                                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                            ) {
                                Text(stringResource(R.string.reset))
                            }
                        }
                    }
                    Button(
                        onClick = { onSave(state) },
                        enabled = source != null && !saving,
                        colors = ButtonDefaults.buttonColors(containerColor = EditorAccent, contentColor = Color.Black),
                        contentPadding = if (narrow) PaddingValues(horizontal = 16.dp) else ButtonDefaults.ContentPadding,
                        modifier = Modifier.padding(start = 8.dp),
                    ) {
                        if (saveFits) Text(saveLabel, maxLines = 1) else Icon(GalleryIcons.Check, saveLabel)
                    }
                }
            }
        }
        EditorPanes(sideways, topBar, photo, controls)
    }
    when (dialog) {
        EditorDialog.NONE -> Unit
        EditorDialog.TEXT, EditorDialog.EDIT_TEXT -> EditorTextDialog(
            title = stringResource(if (dialog == EditorDialog.TEXT) R.string.add_text else R.string.edit_text),
            label = stringResource(R.string.text_on_image),
            action = stringResource(if (dialog == EditorDialog.TEXT) R.string.add else R.string.apply),
            text = draftText,
            onText = { draftText = it },
            onDismiss = { dialog = EditorDialog.NONE },
            onConfirm = {
                val selected = markup.selectedIn(state, sticker = false)
                if (dialog == EditorDialog.TEXT) {
                    addText(draftText.trim(), markup.textColor, false)
                } else if (selected != null) {
                    actions.change(state.withText(markup.selected, selected.copy(text = draftText.trim())))
                }
                dialog = EditorDialog.NONE
            },
            singleLine = false,
        )
        EditorDialog.WATERMARK -> EditorTextDialog(
            title = stringResource(R.string.watermark_dialog),
            label = stringResource(R.string.watermark_text_label),
            action = stringResource(R.string.apply),
            text = draftWatermark,
            onText = { draftWatermark = it },
            onDismiss = { dialog = EditorDialog.NONE },
            onConfirm = {
                actions.change(state.copy(watermark = WatermarkSpec(draftWatermark.trim())))
                dialog = EditorDialog.NONE
            },
        )
        EditorDialog.DISCARD -> AlertDialog(
            onDismissRequest = { dialog = EditorDialog.NONE },
            title = { Text(stringResource(R.string.discard_changes)) },
            confirmButton = {
                TextButton(onClick = {
                    dialog = EditorDialog.NONE
                    onClose()
                }) { Text(stringResource(R.string.discard)) }
            },
            dismissButton = {
                TextButton(onClick = { dialog = EditorDialog.NONE }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

/** What the open tool offers, over the toolbar. */
@Composable
internal fun ToolOptions(
    tool: EditorTool,
    state: ImageEditState,
    source: Bitmap?,
    adjustment: Adjustment,
    onAdjustment: (Adjustment) -> Unit,
    markup: MarkupState,
    actions: EditActions,
    onAddText: () -> Unit,
    onEditText: (TextOverlay) -> Unit,
    onSticker: (String) -> Unit,
    onEditWatermark: () -> Unit,
    /** Whether the photo can be measured to adjust it by itself. */
    auto: Boolean = true,
) {
    val onState = actions.change
    val geometry = source?.let { EditGeometry(it.width, it.height, state) }
    when (tool) {
        EditorTool.CROP -> {
            Row(Modifier.widthIn(max = 480.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onState(state.rotateCounterClockwise()) }) {
                    Icon(GalleryIcons.Rotate, stringResource(R.string.rotate))
                }
                StraightenRuler(
                    degrees = state.straighten,
                    onDegrees = { actions.drag(state.copy(straighten = it)) },
                    onFinished = actions.settle,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onState(state.toggleFlip()) }) {
                    Icon(GalleryIcons.Flip, stringResource(R.string.flip_horizontal))
                }
                IconButton(onClick = { onState(state.toggleVerticalFlip()) }) {
                    Icon(GalleryIcons.Flip, stringResource(R.string.flip_vertical), Modifier.rotate(90f))
                }
            }
            EditorOptions {
                CropRatio.entries.forEach { ratio ->
                    val label = when (ratio) {
                        CropRatio.FREE -> stringResource(R.string.crop_free)
                        CropRatio.ORIGINAL -> stringResource(R.string.filter_original)
                        else -> stringResource(R.string.crop_ratio, ratio.horizontal, ratio.vertical)
                    }
                    EditorChip(label, selected = state.cropRatio == ratio) {
                        geometry?.let {
                            val crop = when (val value = geometry.ratioOf(ratio)) {
                                // Free keeps the frame, to go on from it.
                                null -> state.crop
                                else -> geometry.crop.spec(geometry.crop.largest(value))
                            }
                            onState(state.copy(cropRatio = ratio, crop = crop))
                        }
                    }
                }
            }
        }
        EditorTool.ADJUST -> {
            EditorSlider(
                label = stringResource(adjustment.labelRes),
                value = adjustment.value(state),
                range = adjustment.lowest.toFloat()..100f,
                neutral = 0f,
                onValue = { actions.drag(adjustment.change(state, it)) },
                onFinished = actions.settle,
            )
            EditorOptions {
                if (auto) {
                    val measured = remember(source) { source?.let(AutoAdjust::of) } ?: AutoAdjust.NONE
                    val applied = measured != AutoAdjust.NONE && measured.isIn(state)
                    RoundOption(GalleryIcons.Ai, stringResource(R.string.auto), selected = applied) {
                        onState((if (applied) AutoAdjust.NONE else measured).applyTo(state))
                    }
                }
                Adjustment.entries.forEach { option ->
                    RoundOption(
                        icon = option.icon,
                        label = stringResource(option.labelRes),
                        selected = option == adjustment,
                        changed = option.value(state) != 0f,
                    ) { onAdjustment(option) }
                }
            }
        }
        EditorTool.FILTER -> {
            if (state.filter != ImageFilter.ORIGINAL) {
                EditorSlider(
                    label = stringResource(R.string.filter_intensity),
                    value = state.filterIntensity * 100f,
                    range = 0f..100f,
                    neutral = 100f,
                    onValue = { actions.drag(state.copy(filterIntensity = it / 100f)) },
                    onFinished = actions.settle,
                )
            }
            EditorOptions {
                ImageFilter.entries.forEach { filter ->
                    val label = when (filter) {
                        ImageFilter.ORIGINAL -> stringResource(R.string.filter_original)
                        ImageFilter.MONO -> stringResource(R.string.filter_mono)
                        ImageFilter.SEPIA -> stringResource(R.string.filter_sepia)
                        ImageFilter.VIVID -> stringResource(R.string.filter_vivid)
                    }
                    EditorChip(label, selected = state.filter == filter) { onState(state.copy(filter = filter)) }
                }
            }
        }
        EditorTool.DRAW -> DrawOptions(markup)
        EditorTool.MOSAIC -> ToolHint(stringResource(R.string.mosaic_hint))
        EditorTool.TEXT -> geometry?.let { TextOptions(state, markup, it, actions, onAddText, onEditText) }
        EditorTool.STICKER -> geometry?.let { StickerOptions(state, markup, it, actions, onSticker) }
        EditorTool.BLUR -> geometry?.let { BlurOptions(state, markup, it, actions) }
        EditorTool.BORDER -> FrameOptions(state, markup, actions)
        EditorTool.WATERMARK -> EditorOptions {
            val lunarNight = stringResource(R.string.lunar_night)
            EditorChip(stringResource(R.string.watermark_none), selected = state.watermark == null) {
                onState(state.copy(watermark = null))
            }
            EditorChip(
                stringResource(R.string.watermark_text_label),
                selected = state.watermark?.lunar == false,
                onClick = onEditWatermark,
            )
            EditorChip(lunarNight, selected = state.watermark?.lunar == true) {
                onState(state.copy(watermark = WatermarkSpec(lunarNight, lunar = true)))
            }
        }
    }
}

@Composable
internal fun EditorTextDialog(
    title: String,
    label: String,
    action: String,
    text: String,
    onText: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    singleLine: Boolean = true,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { onText(it.take(MAX_TEXT)) },
                label = { Text(label) },
                singleLine = singleLine,
                maxLines = if (singleLine) 1 else 5,
            )
        },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = onConfirm) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
