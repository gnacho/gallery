package app.galeria.ui

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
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
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.InstantFilm
import app.galeria.data.InstantTemplate
import app.galeria.data.MediaItem
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** It is written in one line, which a longer text would make too small to read. */
private const val MAX_CAPTION = 60

@get:StringRes
internal val InstantTemplate.labelRes: Int
    get() = when (this) {
        InstantTemplate.CLASSIC -> R.string.template_classic
        InstantTemplate.NIGHT -> R.string.template_night
        InstantTemplate.WIDE -> R.string.template_wide
        InstantTemplate.STRIP -> R.string.template_strip
    }

private data class PrintOptions(val template: InstantTemplate, val dates: List<String>, val text: String)

@Composable
internal fun InstantFilmScreen(
    items: List<MediaItem>,
    saving: Boolean,
    onSave: (Bitmap) -> Unit,
    onClose: () -> Unit,
    /** The one to start with, if it takes these photos. */
    chosen: InstantTemplate? = null,
) {
    val resolver = LocalContext.current.contentResolver
    val locale = LocalConfiguration.current.locales[0]
    var template by rememberSaveable { mutableStateOf(chosen?.takeIf { items.size in it.photos } ?: InstantTemplate.CLASSIC) }
    var dated by rememberSaveable { mutableStateOf(false) }
    var text by rememberSaveable { mutableStateOf("") }
    // What is being written, or null while its dialog is closed.
    var draft by rememberSaveable { mutableStateOf<String?>(null) }
    // Consumed while saving: the screen closes by itself when it ends well.
    BackHandler { if (!saving) onClose() }
    val dates = remember(items, locale) {
        val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
        items.map { item ->
            item.dateTakenMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(formatter) }.orEmpty()
        }
    }
    val options = PrintOptions(template, if (dated) dates else emptyList(), text)
    val photos by produceState<Result<List<Bitmap>>?>(null, items) {
        value = withContext(Dispatchers.IO) { runCatching { InstantFilm.load(resolver, items) } }
    }
    var print by remember { mutableStateOf<Pair<PrintOptions, Bitmap>?>(null) }
    LaunchedEffect(photos, options) {
        val loaded = photos?.getOrNull() ?: return@LaunchedEffect
        print = options to withContext(Dispatchers.Default) {
            InstantFilm.render(loaded, options.template, options.dates, options.text)
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        EditorPanes(
            sideways = maxHeight < 480.dp && maxWidth > maxHeight,
            topBar = {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundButton(GalleryIcons.Back, stringResource(R.string.back)) { if (!saving) onClose() }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = { print?.let { onSave(it.second) } },
                        // What is saved is what is on screen, once it has the last change.
                        enabled = print?.first == options && !saving,
                        colors = ButtonDefaults.buttonColors(containerColor = EditorAccent, contentColor = Color.Black),
                    ) { Text(stringResource(if (saving) R.string.saving else R.string.save), maxLines = 1) }
                }
            },
            photo = { modifier ->
                Box(modifier.padding(16.dp), contentAlignment = Alignment.Center) {
                    val shown = print
                    when {
                        shown != null -> Image(
                            shown.second.asImageBitmap(),
                            stringResource(R.string.edit_preview),
                            Modifier.fillMaxSize(),
                        )
                        photos?.isFailure == true -> ToolHint(stringResource(R.string.photos_unreadable))
                        else -> CircularProgressIndicator()
                    }
                }
            },
            controls = {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EditorOptions {
                        InstantTemplate.entries.filter { items.size in it.photos }.forEach { option ->
                            val icon = when (option) {
                                InstantTemplate.CLASSIC -> GalleryIcons.FrameInstant
                                InstantTemplate.NIGHT -> GalleryIcons.Shadows
                                InstantTemplate.WIDE -> GalleryIcons.Rectangle
                                InstantTemplate.STRIP -> GalleryIcons.GridHuge
                            }
                            RoundOption(icon, stringResource(option.labelRes), selected = option == template) { template = option }
                        }
                    }
                    EditorOptions {
                        if (dates.any { it.isNotEmpty() }) {
                            EditorChip(stringResource(R.string.template_date), selected = dated) { dated = !dated }
                        }
                        EditorChip(stringResource(R.string.text_tool), selected = text.isNotEmpty()) { draft = text }
                        if (text.isNotEmpty()) {
                            EditorChip(stringResource(R.string.template_remove_text), selected = false) { text = "" }
                        }
                    }
                }
            },
        )
    }
    draft?.let { written ->
        EditorTextDialog(
            title = stringResource(R.string.add_text),
            label = stringResource(R.string.text_on_image),
            action = stringResource(R.string.apply),
            text = written,
            onText = { draft = it.take(MAX_CAPTION) },
            onDismiss = { draft = null },
            onConfirm = {
                text = written.trim()
                draft = null
            },
        )
    }
}
