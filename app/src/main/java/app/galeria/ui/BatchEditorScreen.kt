package app.galeria.ui

import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.BatchProgress
import app.galeria.data.EditHistory
import app.galeria.data.ImageEditState
import app.galeria.data.ImageEditorRenderer
import app.galeria.data.MediaItem
import app.galeria.data.WatermarkSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The tools that mean the same for any photo. */
private val BatchTools = listOf(EditorTool.ADJUST, EditorTool.FILTER, EditorTool.BORDER, EditorTool.WATERMARK)

/** The same edit for all of [items]. [batch] is there from the start of the save until its summary is closed. */
@Composable
internal fun BatchEditorScreen(
    items: List<MediaItem>,
    batch: BatchProgress?,
    onSave: (ImageEditState) -> Unit,
    onCancel: () -> Unit,
    onFinished: () -> Unit,
    onClose: () -> Unit,
) {
    var history by rememberSaveable(stateSaver = EditHistorySaver) { mutableStateOf(EditHistory()) }
    val state = history.state
    val markup = rememberSaveable(saver = MarkupState.Saver) { MarkupState() }
    var tool by rememberSaveable { mutableStateOf(EditorTool.ADJUST) }
    var adjustment by rememberSaveable { mutableStateOf(Adjustment.BRIGHTNESS) }
    var discarding by rememberSaveable { mutableStateOf(false) }
    // What is being written for the watermark, or null while its dialog is closed.
    var draftWatermark by rememberSaveable { mutableStateOf<String?>(null) }
    val pager = rememberPagerState { items.size }
    val scope = rememberCoroutineScope()
    val close = { if (state.hasChanges) discarding = true else onClose() }
    BackHandler(onBack = close)
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        EditorPanes(
            sideways = maxHeight < 480.dp && maxWidth > maxHeight,
            topBar = {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundButton(GalleryIcons.Back, stringResource(R.string.close_editor), onClick = close)
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = { history = history.undo() }, enabled = history.canUndo) {
                        Icon(GalleryIcons.Undo, stringResource(R.string.undo))
                    }
                    IconButton(onClick = { history = history.redo() }, enabled = history.canRedo) {
                        Icon(GalleryIcons.Redo, stringResource(R.string.redo))
                    }
                    Button(
                        onClick = { onSave(state) },
                        enabled = state.hasChanges && batch == null,
                        colors = ButtonDefaults.buttonColors(containerColor = EditorAccent, contentColor = Color.Black),
                        modifier = Modifier.padding(start = 8.dp),
                    ) { Text(stringResource(R.string.save), maxLines = 1) }
                }
            },
            photo = { modifier ->
                Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
                    HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), key = { items.getOrNull(it)?.uri ?: it }) { page ->
                        items.getOrNull(page)?.let { BatchPreview(it, state) }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } },
                            enabled = pager.currentPage > 0,
                        ) { Icon(GalleryIcons.Previous, stringResource(R.string.previous_photo)) }
                        Text(stringResource(R.string.batch_position, pager.currentPage + 1, items.size))
                        IconButton(
                            onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
                            enabled = pager.currentPage < items.lastIndex,
                        ) { Icon(GalleryIcons.Forward, stringResource(R.string.next_photo)) }
                    }
                }
            },
            controls = {
                // As tall for every tool, as in the editor.
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 144.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.Bottom),
                ) {
                    ToolOptions(
                        tool = tool,
                        state = state,
                        source = null,
                        adjustment = adjustment,
                        onAdjustment = { adjustment = it },
                        markup = markup,
                        actions = EditActions(
                            change = { history = history.change(it) },
                            drag = { history = history.drag(it) },
                            settle = { history = history.settle() },
                        ),
                        onAddText = {},
                        onEditText = {},
                        onSticker = {},
                        onEditWatermark = { draftWatermark = state.watermark?.takeIf { !it.lunar }?.text.orEmpty() },
                        auto = false,
                    )
                }
                EditorToolbar(selected = tool, onTool = { tool = it }, tools = BatchTools)
            },
        )
    }
    draftWatermark?.let { draft ->
        EditorTextDialog(
            title = stringResource(R.string.watermark_dialog),
            label = stringResource(R.string.watermark_text_label),
            action = stringResource(R.string.apply),
            text = draft,
            onText = { draftWatermark = it },
            onDismiss = { draftWatermark = null },
            onConfirm = {
                history = history.change(state.copy(watermark = WatermarkSpec(draft.trim())))
                draftWatermark = null
            },
        )
    }
    if (discarding) {
        AlertDialog(
            onDismissRequest = { discarding = false },
            title = { Text(stringResource(R.string.discard_changes)) },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.discard)) } },
            dismissButton = { TextButton(onClick = { discarding = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    batch?.let { BatchDialog(it, onCancel, onFinished) }
}

@Composable
private fun BatchPreview(item: MediaItem, state: ImageEditState) {
    val resolver = LocalContext.current.contentResolver
    val source by produceState<Result<Bitmap>?>(null, item.uri) {
        value = withContext(Dispatchers.IO) {
            val size = Size(ImageEditorRenderer.PREVIEW_SIZE, ImageEditorRenderer.PREVIEW_SIZE)
            runCatching { resolver.loadThumbnail(Uri.parse(item.uri), size, null) }
        }
    }
    val latest by rememberUpdatedState(state)
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(source) {
        val photo = source?.getOrNull() ?: return@LaunchedEffect
        // One at a time and always the latest, as in the editor.
        snapshotFlow { latest }.collect { edit ->
            preview = withContext(Dispatchers.Default) { ImageEditorRenderer.render(photo, edit) }
        }
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val shown = preview
        when {
            shown != null -> Image(shown.asImageBitmap(), item.displayName, Modifier.fillMaxSize().padding(horizontal = 8.dp))
            source?.isFailure == true -> ToolHint(stringResource(R.string.photos_unreadable))
            else -> CircularProgressIndicator()
        }
    }
}

@Composable
private fun BatchDialog(batch: BatchProgress, onCancel: () -> Unit, onFinished: () -> Unit) {
    var cancelling by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        // Only its buttons close it, so that a touch outside does not stop the batch or hide what failed.
        onDismissRequest = {},
        title = { Text(stringResource(if (batch.finished) R.string.batch_finished else R.string.batch_running)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (batch.finished) {
                    Text(pluralStringResource(R.plurals.batch_saved, batch.saved, batch.saved))
                    val left = batch.total - batch.done
                    if (left > 0) Text(pluralStringResource(R.plurals.batch_left, left, left))
                    if (batch.failed.isNotEmpty()) {
                        Text(
                            pluralStringResource(R.plurals.batch_failed, batch.failed.size, batch.failed.size),
                            color = MaterialTheme.colorScheme.error,
                        )
                        batch.failed.forEach { Text(it) }
                    }
                } else {
                    Text(stringResource(R.string.batch_position, batch.done, batch.total))
                    LinearProgressIndicator(progress = { batch.done / batch.total.toFloat() }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            if (batch.finished) {
                TextButton(onClick = onFinished) { Text(stringResource(R.string.close)) }
            } else {
                TextButton(
                    onClick = {
                        cancelling = true
                        onCancel()
                    },
                    enabled = !cancelling,
                ) { Text(stringResource(if (cancelling) R.string.cancelling else R.string.cancel)) }
            }
        },
    )
}
