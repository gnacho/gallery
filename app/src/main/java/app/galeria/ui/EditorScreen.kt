package app.galeria.ui

import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.magnifier
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import app.galeria.R
import app.galeria.data.AutoAdjust
import app.galeria.data.BorderSpec
import app.galeria.data.CropRatio
import app.galeria.data.EditGeometry
import app.galeria.data.ImageEditState
import app.galeria.data.ImageEditorRenderer
import app.galeria.data.ImageFilter
import app.galeria.data.MediaItem
import app.galeria.data.NormalizedPoint
import app.galeria.data.OriginalMedia
import app.galeria.data.TextOverlay
import app.galeria.data.WatermarkSpec
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class EditorDialog { NONE, TEXT, WATERMARK, DISCARD }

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
    val failureWithoutMessage = stringResource(R.string.save_failed)
    val finished = saves.finished
    LaunchedEffect(finished) {
        finished.forEach {
            when {
                it.uri != item.uri || isReplaced() -> onSavedInBackground(it.failure)
                it.failure == null -> onSaved()
                else -> error = it.failure.message ?: failureWithoutMessage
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
    var state by rememberSaveable(stateSaver = ImageEditStateSaver) { mutableStateOf(ImageEditState()) }
    var tool by rememberSaveable { mutableStateOf(EditorTool.ADJUST) }
    var adjustment by rememberSaveable { mutableStateOf(Adjustment.BRIGHTNESS) }
    var dialog by rememberSaveable { mutableStateOf(EditorDialog.NONE) }
    var draftText by rememberSaveable { mutableStateOf("") }
    var draftWatermark by rememberSaveable { mutableStateOf("") }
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
    var preview by remember { mutableStateOf<EditorPreview?>(null) }
    LaunchedEffect(source) {
        val photo = source ?: return@LaunchedEffect
        // One at a time and always the latest: a slider asks for more of them than can be rendered.
        snapshotFlow { if (tool == EditorTool.CROP) state.uncropped() to true else state to false }
            .collect { (edit, uncropped) ->
                preview = EditorPreview(
                    withContext(Dispatchers.Default) { ImageEditorRenderer.render(photo, edit) },
                    uncropped,
                )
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
                    onState = { state = it },
                    onAddText = { dialog = EditorDialog.TEXT },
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
                        onCrop = { state = state.copy(crop = it) },
                        modifier = Modifier.fillMaxSize(),
                    )
                    // Leaving the crop tool, until the cropped preview arrives.
                    shown.uncropped -> Unit
                    else -> EditedPhoto(
                        preview = shown.bitmap,
                        tool = tool,
                        onStroke = { points ->
                            source?.let {
                                val stroke = EditGeometry(it.width, it.height, state).stroke(points, android.graphics.Color.RED)
                                state = state.copy(drawings = state.drawings + stroke)
                            }
                        },
                        onMosaic = { first, last ->
                            source?.let { EditGeometry(it.width, it.height, state).mosaic(first, last) }
                                ?.let { state = state.copy(mosaics = state.mosaics + it) }
                        },
                    )
                }
            }
        }
        val topBar: @Composable () -> Unit = {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RoundButton(GalleryIcons.Back, stringResource(R.string.close_editor)) { if (!saving) close() }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = { state = state.reset() },
                    enabled = state.hasChanges && !saving,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                ) {
                    Text(stringResource(R.string.reset))
                }
                Button(
                    onClick = { onSave(state) },
                    enabled = source != null && !saving,
                    colors = ButtonDefaults.buttonColors(containerColor = EditorAccent, contentColor = Color.Black),
                    modifier = Modifier.padding(start = 8.dp),
                ) { Text(stringResource(if (saving) R.string.saving else R.string.save)) }
            }
        }
        if (maxHeight < 480.dp && maxWidth > maxHeight) {
            // A phone on its side has no height for the photo and the controls.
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
    when (dialog) {
        EditorDialog.NONE -> Unit
        EditorDialog.TEXT -> EditorTextDialog(
            title = stringResource(R.string.add_text),
            label = stringResource(R.string.text_on_image),
            action = stringResource(R.string.add),
            text = draftText,
            onText = { draftText = it },
            onDismiss = { dialog = EditorDialog.NONE },
            onConfirm = {
                state = state.copy(
                    texts = state.texts + TextOverlay(draftText, 0.08f, 0.85f, android.graphics.Color.WHITE, 0.12f),
                )
                draftText = ""
                dialog = EditorDialog.NONE
            },
        )
        EditorDialog.WATERMARK -> EditorTextDialog(
            title = stringResource(R.string.watermark_dialog),
            label = stringResource(R.string.watermark_text_label),
            action = stringResource(R.string.apply),
            text = draftWatermark,
            onText = { draftWatermark = it },
            onDismiss = { dialog = EditorDialog.NONE },
            onConfirm = {
                state = state.copy(watermark = WatermarkSpec(draftWatermark.trim()))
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

/** The preview, on which a drag draws or pixelates. The points go from 0 to 1. */
@Composable
private fun EditedPhoto(
    preview: Bitmap,
    tool: EditorTool,
    onStroke: (List<NormalizedPoint>) -> Unit,
    onMosaic: (NormalizedPoint, NormalizedPoint) -> Unit,
) {
    var draft by remember { mutableStateOf<List<NormalizedPoint>>(emptyList()) }
    var magnifierPosition by remember { mutableStateOf<Offset?>(null) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val currentPreview by rememberUpdatedState(preview)
    val currentOnStroke by rememberUpdatedState(onStroke)
    val currentOnMosaic by rememberUpdatedState(onMosaic)
    fun pointAt(offset: Offset): NormalizedPoint {
        val scale = minOf(
            viewSize.width / currentPreview.width.toFloat(),
            viewSize.height / currentPreview.height.toFloat(),
        )
        val contentWidth = currentPreview.width * scale
        val contentHeight = currentPreview.height * scale
        return NormalizedPoint(
            ((offset.x - (viewSize.width - contentWidth) / 2f) / contentWidth).coerceIn(0f, 1f),
            ((offset.y - (viewSize.height - contentHeight) / 2f) / contentHeight).coerceIn(0f, 1f),
        )
    }
    Image(
        bitmap = preview.asImageBitmap(),
        contentDescription = stringResource(R.string.edit_preview),
        modifier = Modifier
            .fillMaxSize()
            .onSizeChanged { viewSize = it }
            // Not keyed on the preview: a new one would restart the handler and lose the stroke under way.
            .pointerInput(tool) {
                if (tool != EditorTool.DRAW && tool != EditorTool.MOSAIC) return@pointerInput
                detectDragGestures(
                    onDragStart = { offset ->
                        magnifierPosition = offset
                        draft = listOf(pointAt(offset))
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        magnifierPosition = change.position
                        val point = pointAt(change.position)
                        val last = draft.last()
                        draft = when {
                            tool == EditorTool.MOSAIC -> listOf(draft.first(), point)
                            // Points that cannot be told apart would only make the saved state larger.
                            maxOf(abs(point.x - last.x), abs(point.y - last.y)) < 0.002f -> draft
                            else -> draft + point
                        }
                    },
                    onDragEnd = {
                        if (tool == EditorTool.DRAW) currentOnStroke(draft) else currentOnMosaic(draft.first(), draft.last())
                        magnifierPosition = null
                    },
                    onDragCancel = { magnifierPosition = null },
                )
            }
            .then(
                if (magnifierPosition == null) Modifier else Modifier.magnifier(
                    // Read once more after the finger is lifted, before this modifier is gone.
                    sourceCenter = { magnifierPosition ?: Offset.Unspecified },
                    magnifierCenter = {
                        magnifierPosition?.let {
                            Offset(it.x, (it.y - 72.dp.toPx()).coerceAtLeast(0f))
                        } ?: Offset.Unspecified
                    },
                    zoom = 3f,
                ),
            ),
        contentScale = ContentScale.Fit,
    )
}

/** What the open tool offers, over the toolbar. */
@Composable
private fun ToolOptions(
    tool: EditorTool,
    state: ImageEditState,
    source: Bitmap?,
    adjustment: Adjustment,
    onAdjustment: (Adjustment) -> Unit,
    onState: (ImageEditState) -> Unit,
    onAddText: () -> Unit,
    onEditWatermark: () -> Unit,
) {
    when (tool) {
        EditorTool.CROP -> {
            Row(Modifier.widthIn(max = 480.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { onState(state.rotateCounterClockwise()) }) {
                    Icon(GalleryIcons.Rotate, stringResource(R.string.rotate))
                }
                StraightenRuler(state.straighten, { onState(state.copy(straighten = it)) }, Modifier.weight(1f))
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
                        source?.let {
                            val geometry = EditGeometry(it.width, it.height, state)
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
                onValue = { onState(adjustment.change(state, it)) },
            )
            EditorOptions {
                val auto = remember(source) { source?.let(AutoAdjust::of) } ?: AutoAdjust.NONE
                val applied = auto != AutoAdjust.NONE && auto.isIn(state)
                RoundOption(GalleryIcons.Ai, stringResource(R.string.auto), selected = applied) {
                    onState((if (applied) AutoAdjust.NONE else auto).applyTo(state))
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
                    onValue = { onState(state.copy(filterIntensity = it / 100f)) },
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
        EditorTool.DRAW -> ToolHint(stringResource(R.string.draw_red_hint))
        EditorTool.MOSAIC -> ToolHint(stringResource(R.string.mosaic_hint))
        EditorTool.TEXT -> EditorOptions {
            EditorChip(stringResource(R.string.add_text), selected = false, onClick = onAddText)
        }
        EditorTool.BORDER -> EditorOptions {
            EditorChip(stringResource(R.string.border_none), selected = state.border == null) {
                onState(state.copy(border = null))
            }
            EditorChip(stringResource(R.string.border_white), selected = state.border != null) {
                onState(state.copy(border = BorderSpec(0.03f, android.graphics.Color.WHITE)))
            }
        }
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
private fun ToolHint(text: String) = Text(
    text,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign = TextAlign.Center,
    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
)

@Composable
private fun EditorTextDialog(
    title: String,
    label: String,
    action: String,
    text: String,
    onText: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(value = text, onValueChange = onText, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(enabled = text.isNotBlank(), onClick = onConfirm) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
