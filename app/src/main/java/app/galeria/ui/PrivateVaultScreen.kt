package app.galeria.ui

import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.PlayerView
import app.galeria.R
import app.galeria.data.VaultEntry
import kotlin.math.roundToInt

/**
 * Keeps the window out of screenshots and Recents while [secure]. The flag is set during composition, before
 * the content below is drawn, and removed once the frames that replace that content have been drawn.
 */
@Composable
internal fun SecureWindow(secure: Boolean) {
    val window = LocalActivity.current?.window ?: return
    if (secure) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    LaunchedEffect(window, secure) {
        if (!secure) {
            repeat(2) { withFrameNanos { } }
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }
}

/** Set for as long as [VaultImportDialog] is on screen. */
internal val VaultViewModel.importing: VaultOperation.Importing?
    get() = operation as? VaultOperation.Importing
        ?: pendingImport?.let { VaultOperation.Importing(it.items.size, it.items.size) }

/** Covers the gallery from the first copy until the system asks about the originals. */
@Composable
internal fun VaultImportDialog(vault: VaultViewModel) {
    val importing = vault.importing ?: return
    AlertDialog(
        onDismissRequest = {},
        confirmButton = {},
        title = { Text(stringResource(R.string.move_to_private)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(stringResource(R.string.vault_importing, importing.number, importing.total))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        },
    )
}

@Composable
internal fun PrivateVaultScreen(vault: VaultViewModel) {
    var deleting by remember { mutableStateOf<VaultEntry?>(null) }
    var deletingOrphan by remember { mutableStateOf<String?>(null) }
    val grid = rememberLazyGridState()
    val idle = vault.operation == null
    vault.preview?.let {
        OnDark {
            VaultPreviewScreen(it, vault)
        }
        return
    }
    BackHandler(onBack = vault::lock)
    LazyVerticalGrid(
        columns = GridCells.Adaptive(180.dp),
        state = grid,
        contentPadding = PaddingValues(18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = vault::lock) { Icon(GalleryIcons.Back, stringResource(R.string.vault_exit)) }
                    DestinationTitle(stringResource(R.string.album_private))
                }
                VaultProgress(vault.operation)
                vault.migration?.let {
                    Text(stringResource(R.string.vault_migrating, it.number, it.total))
                    LinearProgressIndicator(
                        progress = { (it.number - 1f) / it.total },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                }
                TextButton(enabled = !vault.preparing, onClick = vault::newCode) { Text(stringResource(R.string.vault_code_replace)) }
            }
        }
        when (val content = vault.content) {
            VaultContent.Loading -> item(span = { GridItemSpan(maxLineSpan) }) {
                Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
            VaultContent.Failed -> item(span = { GridItemSpan(maxLineSpan) }) {
                MessageDestination(
                    stringResource(R.string.album_private),
                    stringResource(R.string.vault_open_failed),
                    stringResource(R.string.retry),
                    vault::refresh,
                )
            }
            is VaultContent.Loaded -> {
                if (content.entries.isEmpty() && vault.orphans.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        MessageDestination(stringResource(R.string.vault_empty_title), stringResource(R.string.vault_empty_message))
                    }
                }
                items(content.entries, key = { it.fileName }) { entry ->
                    val picture by produceState<VaultPicture?>(initialValue = null, entry.fileName) { value = vault.thumbnail(entry) }
                    Column {
                        VaultThumbnail(
                            entry,
                            picture,
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f).clickable { vault.openPreview(entry) },
                        )
                        Text(entry.item.displayName, maxLines = 1, modifier = Modifier.padding(top = 6.dp))
                        // The two labels do not fit in one line in every language.
                        FlowRow {
                            if ((picture as? VaultPicture.Failed)?.failure != VaultFailure.EarlierVault) {
                                TextButton(enabled = idle, onClick = { vault.restore(entry) }) { Text(stringResource(R.string.restore)) }
                            }
                            TextButton(enabled = idle, onClick = { deleting = entry }) { Text(stringResource(R.string.delete)) }
                        }
                    }
                }
                items(vault.orphans, key = { it.fileName }) { orphan ->
                    val message = if (orphan.earlierVault) R.string.vault_item_earlier_vault else R.string.vault_item_damaged
                    Column {
                        Box(
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(stringResource(message), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, modifier = Modifier.padding(12.dp))
                        }
                        Row {
                            TextButton(enabled = idle, onClick = { deletingOrphan = orphan.fileName }) { Text(stringResource(R.string.delete)) }
                        }
                    }
                }
            }
        }
    }
    deletingOrphan?.let { fileName ->
        AlertDialog(
            onDismissRequest = { deletingOrphan = null },
            title = { Text(stringResource(R.string.delete_permanently)) },
            text = { Text(stringResource(R.string.vault_delete_unreadable_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    deletingOrphan = null
                    vault.deleteOrphan(fileName)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deletingOrphan = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    deleting?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.delete_permanently)) },
            text = { Text(stringResource(R.string.vault_delete_confirm, entry.item.displayName)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    vault.delete(entry)
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun VaultProgress(operation: VaultOperation?) {
    val message = when (operation) {
        VaultOperation.Restoring -> R.string.vault_restoring
        VaultOperation.Deleting -> R.string.vault_deleting
        // Importing has its own dialog.
        else -> return
    }
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(stringResource(message))
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
    }
}

@Composable
private fun VaultThumbnail(entry: VaultEntry, picture: VaultPicture?, modifier: Modifier) {
    Box(modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
        when (picture) {
            null -> Unit
            is VaultPicture.Ready -> VaultBitmap(picture, entry, ContentScale.Crop)
            is VaultPicture.Failed -> Text(
                stringResource(picture.failure.message),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(12.dp),
            )
        }
        if (entry.item.mimeType.startsWith("video/") && picture !is VaultPicture.Failed) {
            Icon(GalleryIcons.Video, stringResource(R.string.vault_private_video), modifier = Modifier.size(40.dp))
        }
    }
}

/**
 * Runs [release] when the activity stops for good, which is when the vault locks. Nothing recomposes while
 * stopped, so whatever is decrypted has to be dropped here and not when the content leaves.
 */
@Composable
internal fun ReleaseOnStop(key: Any, release: () -> Unit) {
    val activity = LocalActivity.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(key, activity, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && activity?.isChangingConfigurations != true) release()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

/** Draws the picture while it has a bitmap, without keeping the bitmap itself. */
private class VaultPainter(private val picture: VaultPicture.Ready) : Painter() {
    override val intrinsicSize =
        picture.bitmap?.let { Size(it.width.toFloat(), it.height.toFloat()) } ?: Size.Unspecified

    override fun DrawScope.onDraw() {
        val image = picture.bitmap?.asImageBitmap() ?: return
        drawImage(image, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
    }
}

@Composable
private fun VaultBitmap(picture: VaultPicture.Ready, entry: VaultEntry, scale: ContentScale) {
    ReleaseOnStop(picture, picture::release)
    Image(
        painter = remember(picture) { VaultPainter(picture) },
        contentDescription = entry.item.displayName,
        modifier = Modifier.fillMaxSize(),
        contentScale = scale,
    )
}

@Composable
private fun VaultPreviewScreen(preview: VaultPreview, vault: VaultViewModel) {
    val entry = preview.entry
    var restorable by remember(preview) { mutableStateOf(true) }
    val onFailure = { failure: VaultFailure -> if (failure == VaultFailure.EarlierVault) restorable = false }
    BackHandler(onBack = vault::closePreview)
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (entry.item.mimeType.startsWith("video/")) VaultVideo(preview, vault, onFailure) else VaultImage(entry, vault, onFailure)
        Column(modifier = Modifier.fillMaxWidth().background(Color(0x99000000)).padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = vault::closePreview) { Icon(GalleryIcons.Back, stringResource(R.string.close)) }
                Text(entry.item.displayName, modifier = Modifier.weight(1f), maxLines = 1)
                if (restorable) {
                    TextButton(enabled = vault.operation == null, onClick = { vault.restore(entry) }) {
                        Text(stringResource(R.string.restore))
                    }
                }
            }
            VaultProgress(vault.operation)
        }
    }
}

@Composable
private fun VaultImage(entry: VaultEntry, vault: VaultViewModel, onFailure: (VaultFailure) -> Unit) {
    val screenSide = LocalResources.current.displayMetrics.let { maxOf(it.widthPixels, it.heightPixels) }
    var attempt by remember(entry.fileName) { mutableIntStateOf(0) }
    val picture by produceState<VaultPicture?>(initialValue = null, entry.fileName, attempt) {
        value = null
        val loaded = vault.image(entry, screenSide)
        if (loaded is VaultPicture.Failed) onFailure(loaded.failure)
        value = loaded
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (val shown = picture) {
            null -> CircularProgressIndicator()
            is VaultPicture.Ready -> VaultBitmap(shown, entry, ContentScale.Fit)
            is VaultPicture.Failed -> VaultFailureMessage(shown.failure) { attempt++ }
        }
    }
}

@Composable
private fun VaultFailureMessage(failure: VaultFailure, onRetry: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
        Text(stringResource(failure.message), textAlign = TextAlign.Center)
        if (failure == VaultFailure.Unreadable) {
            TextButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}

/** Ends loading and frees what is buffered. The player itself is released when it leaves the composition. */
internal fun Player.dropMedia() {
    stop()
    clearMediaItems()
}

@OptIn(UnstableApi::class)
@Composable
private fun VaultVideo(preview: VaultPreview, vault: VaultViewModel, onFailure: (VaultFailure) -> Unit) {
    val context = LocalContext.current
    var failure by remember(preview) { mutableStateOf<VaultFailure?>(null) }
    val playback = remember(preview) { VaultPlayback { vault.openReader(preview.entry) } }
    val player = remember(preview) {
        val media = androidx.media3.common.MediaItem.fromUri("vault:${preview.entry.fileName}")
        ExoPlayer.Builder(context).build().apply {
            setMediaSource(ProgressiveMediaSource.Factory(playback).createMediaSource(media), preview.positionMillis)
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = preview.playWhenReady
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    failure = vaultFailure(error).also(onFailure)
                }
            })
            prepare()
        }
    }
    ReleaseOnStop(player) {
        player.dropMedia()
        vault.closeInBackground(playback)
    }
    DisposableEffect(player) {
        onDispose {
            preview.positionMillis = player.currentPosition
            preview.playWhenReady = player.playWhenReady
            player.release()
            vault.closeInBackground(playback)
        }
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (val shown = failure) {
            null -> AndroidView(
                factory = { viewContext ->
                    PlayerView(viewContext).apply {
                        (videoSurfaceView as? SurfaceView)?.setSecure(true)
                        this.player = player
                    }
                },
                update = { it.player = player },
                modifier = Modifier.fillMaxSize(),
            )
            else -> VaultFailureMessage(shown) {
                failure = null
                player.prepare()
            }
        }
    }
}
