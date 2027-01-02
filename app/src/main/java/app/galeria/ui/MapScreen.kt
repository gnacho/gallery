package app.galeria.ui

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toDrawable
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.galeria.R
import app.galeria.data.LocationCluster
import app.galeria.data.LocationGrouper
import app.galeria.data.MediaItem
import app.galeria.data.PlaceNames
import java.text.NumberFormat
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.events.DelayedMapListener
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

private const val FIRST_ZOOM = 5
private const val MOVED_AFTER_MILLIS = 150L

/** With more groups than these, only those near what is seen are drawn. */
private const val ALL_SHOWN = 200

@Composable
internal fun MapScreen(
    items: List<MediaItem>,
    places: PlacesViewModel,
    onClose: () -> Unit,
    onOpen: (MediaItem) -> Unit,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    var clusters by remember { mutableStateOf<List<LocationCluster>>(emptyList()) }
    var selected by remember { mutableStateOf<LocationCluster?>(null) }
    var asked by remember { mutableStateOf(false) }
    // What is found while it is open must not move the map from where the user has taken it.
    var centered by remember { mutableStateOf(false) }
    var zoom by remember { mutableIntStateOf(FIRST_ZOOM) }
    // Nothing until the map moves for the first time.
    var visible by remember { mutableStateOf<BoundingBox?>(null) }
    val cellPixels = with(LocalDensity.current) { 64.dp.toPx() }
    val map = remember {
        Configuration.getInstance().apply {
            load(context, context.getSharedPreferences("osmdroid", 0))
            userAgentValue = context.packageName
        }
        MapView(context).apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            controller.setZoom(FIRST_ZOOM.toDouble())
            controller.setCenter(GeoPoint(40.4168, -3.7038))
            addMapListener(DelayedMapListener(object : MapListener {
                override fun onScroll(event: ScrollEvent?) = moved()
                override fun onZoom(event: ZoomEvent?) = moved()
                private fun moved(): Boolean {
                    zoom = zoomLevelDouble.roundToInt()
                    visible = boundingBox.increaseByScale(2f)
                    return false
                }
            }, MOVED_AFTER_MILLIS))
        }
    }

    LaunchedEffect(items) {
        places.find(items)
        asked = true
    }
    LaunchedEffect(items, places.found, zoom) {
        val found = places.found
        clusters = withContext(Dispatchers.Default) {
            val shown = items.associateBy { it.uri }
            LocationGrouper.group(
                found.mapNotNull { location -> shown[location.item.uri]?.let { location.copy(item = it) } },
                LocationGrouper.cellsPerDegree(zoom, cellPixels),
            )
        }
        val seen = selected?.items?.mapTo(HashSet()) { it.id }.orEmpty()
        selected = clusters.firstOrNull { cluster -> cluster.items.any { it.id in seen } } ?: clusters.firstOrNull()
    }
    val loading = !asked || places.finding
    val near = remember(clusters, visible) {
        if (clusters.size <= ALL_SHOWN) return@remember clusters
        val area = visible ?: return@remember clusters.take(ALL_SHOWN)
        clusters.filter { area.contains(it.latitude, it.longitude) }
    }
    val badge = CountBadge(
        density = LocalDensity.current,
        background = MaterialTheme.colorScheme.inverseSurface.toArgb(),
        text = MaterialTheme.colorScheme.inverseOnSurface.toArgb(),
        selectedBackground = MaterialTheme.colorScheme.primary.toArgb(),
        selectedText = MaterialTheme.colorScheme.onPrimary.toArgb(),
    )
    LaunchedEffect(near, selected, badge) {
        map.overlays.clear()
        // The last one is drawn over the others.
        near.sortedBy { it == selected }.forEach { cluster ->
            map.overlays.add(
                Marker(map).apply {
                    position = GeoPoint(cluster.latitude, cluster.longitude)
                    icon = badge.draw(cluster.items.size, cluster == selected).toDrawable(resources)
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setInfoWindow(null)
                    setOnMarkerClickListener { _, _ ->
                        selected = cluster
                        true
                    }
                },
            )
        }
        clusters.firstOrNull()?.takeUnless { centered }?.let {
            map.controller.animateTo(GeoPoint(it.latitude, it.longitude))
            centered = true
        }
        map.invalidate()
    }
    DisposableEffect(map) {
        map.onResume()
        onDispose {
            map.onPause()
            map.onDetach()
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { Icon(GalleryIcons.Back, stringResource(R.string.back)) }
            Text(stringResource(R.string.map), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            Text(pluralStringResource(R.plurals.located_count, clusters.sumOf { it.items.size }, clusters.sumOf { it.items.size }), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            // The map draws outside of its bounds unless it is clipped.
            AndroidView(factory = { map }, modifier = Modifier.fillMaxSize().clipToBounds())
            val progress = places.progress
            if (loading && progress != null) {
                LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
            } else if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter))
            }
            if (!loading && clusters.isEmpty()) {
                Text(
                    stringResource(R.string.no_location_photos),
                    modifier = Modifier.align(Alignment.Center).background(Color(0xCC000000), RoundedCornerShape(12.dp)).padding(16.dp),
                    color = Color.White,
                )
            }
        }
        selected?.let { cluster ->
            val place by produceState<String?>(null, cluster) {
                value = null
                value = withContext(Dispatchers.IO) {
                    runCatching { PlaceNames.get(context).nearest(cluster.latitude, cluster.longitude)?.name }.getOrNull()
                }
            }
            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                place?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground) }
                Text(
                    pluralStringResource(R.plurals.cluster_near, cluster.items.size, cluster.items.size, cluster.latitude, cluster.longitude),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                LazyRow(
                    contentPadding = PaddingValues(end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(cluster.items, key = { it.id }) { item ->
                        MediaImage(
                            item = item,
                            modifier = Modifier.size(88.dp).clip(RoundedCornerShape(10.dp)).clickable { onOpen(item) },
                        )
                    }
                }
            }
        }
    }
}

/** How many photos a point of the map has. */
private data class CountBadge(
    val density: Density,
    val background: Int,
    val text: Int,
    val selectedBackground: Int,
    val selectedText: Int,
) {
    fun draw(count: Int, selected: Boolean): Bitmap = with(density) {
        val label = NumberFormat.getIntegerInstance().format(count)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 14.sp.toPx()
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        val height = 36.dp.toPx()
        val width = maxOf(height, paint.measureText(label) + 20.dp.toPx())
        val border = 2.dp.toPx()
        createBitmap(width.roundToInt(), height.roundToInt()).also { bitmap ->
            val canvas = Canvas(bitmap)
            paint.color = android.graphics.Color.WHITE
            canvas.drawRoundRect(0f, 0f, width, height, height / 2, height / 2, paint)
            paint.color = if (selected) selectedBackground else background
            canvas.drawRoundRect(border, border, width - border, height - border, height / 2, height / 2, paint)
            paint.color = if (selected) selectedText else text
            canvas.drawText(label, width / 2, height / 2 - (paint.ascent() + paint.descent()) / 2, paint)
        }
    }
}
