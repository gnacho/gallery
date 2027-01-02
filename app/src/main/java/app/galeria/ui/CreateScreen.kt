package app.galeria.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.galeria.R
import app.galeria.data.InstantFilm
import app.galeria.data.InstantTemplate
import app.galeria.data.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun CreateScreen(
    selectedItems: List<MediaItem>,
    running: Creation?,
    onCreate: (Creation, InstantTemplate?) -> Unit,
    onMap: () -> Unit,
    onPeople: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderTitle(stringResource(R.string.create), MaterialTheme.typography.titleMedium, FontWeight.Medium)
            LibraryMenu(onMap, onPeople, onSettings)
        }
        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (selectedItems.isNotEmpty()) {
                Text(
                    stringResource(R.string.create_help_selected),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                LazyRow(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(selectedItems, key = { it.uri }) { item ->
                        Box(modifier = Modifier.size(72.dp)) { MediaGridCell(item, onClick = {}) }
                    }
                }
            }
            if (running != null) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(stringResource(if (running == Creation.VIDEO) R.string.exporting else R.string.saving))
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
            CreationTiles(enabled = running == null) { onCreate(it, null) }
            Text(
                stringResource(R.string.templates),
                color = MaterialTheme.colorScheme.onBackground,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 12.dp).semantics { heading() },
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                InstantTemplate.entries.forEach { template ->
                    TemplateCard(template, enabled = running == null) { onCreate(Creation.INSTANT, template) }
                }
            }
            Spacer(Modifier.size(16.dp))
        }
    }
}

/** Keeps apart the names of two columns. */
private val TileMargin = 2.dp

/** Four in a row, or three where a name would not fit in its column without being split. */
@Composable
internal fun CreationTiles(
    enabled: Boolean,
    names: List<String> = Creation.entries.map { stringResource(it.labelRes) },
    onCreate: (Creation) -> Unit,
) {
    val large = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Normal, letterSpacing = 0.sp)
    val small = large.copy(fontSize = 11.sp, lineHeight = 14.sp)
    val measurer = rememberTextMeasurer()
    val words = names.flatMap { it.split(' ') }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
        val width = constraints.maxWidth
        val gap = with(LocalDensity.current) { (TileMargin * 2).roundToPx() }
        val (columns, style) = listOf(4 to large, 4 to small, 3 to large).firstOrNull { (columns, style) ->
            words.all { measurer.measure(it, style).size.width <= width / columns - gap }
        } ?: (3 to small)
        Column {
            Creation.entries.chunked(columns).forEach { row ->
                Row {
                    row.forEach { creation ->
                        CreationTile(creation, names[creation.ordinal], enabled, style, Modifier.weight(1f)) { onCreate(creation) }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun CreationTile(
    creation: Creation,
    name: String,
    enabled: Boolean,
    style: TextStyle,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(48.dp).background(creation.color, CircleShape), contentAlignment = Alignment.Center) {
            Icon(creation.icon, null, tint = creation.tint, modifier = Modifier.size(29.dp))
        }
        Text(
            name,
            color = MaterialTheme.colorScheme.onBackground,
            style = style.copy(hyphens = Hyphens.Auto),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(start = TileMargin, end = TileMargin, top = 8.dp),
        )
    }
}

/** An example of what the template gives, made with the same renderer as the real ones. */
@Composable
private fun TemplateCard(template: InstantTemplate, enabled: Boolean, onClick: () -> Unit) {
    val print by produceState<ImageBitmap?>(null, template) {
        value = withContext(Dispatchers.Default) { examplePrint(template).asImageBitmap() }
    }
    val table = if (template == InstantTemplate.STRIP) StripTable else Color(template.table)
    Box(
        modifier = Modifier
            .size(width = 112.dp, height = 156.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(table)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .alpha(if (enabled) 1f else 0.38f),
    ) {
        print?.let {
            Image(
                it,
                null,
                Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(width = 92.dp, height = 112.dp).rotate(-4f),
            )
        }
        Text(
            stringResource(template.labelRes),
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000))))
                .padding(start = 12.dp, end = 12.dp, top = 24.dp, bottom = 10.dp),
        )
    }
}

/** The paper of a strip has no table of its own to lie on. */
private val StripTable = Color(0xFFB98A86)

private class Scene(val sky: Int, val horizon: Int, val sun: Int, val far: Int, val near: Int)

private val Sunset = Scene(0xFF5B6FB5.toInt(), 0xFFFFC08A.toInt(), 0xFFFFF0C9.toInt(), 0xFF8A5A78.toInt(), 0xFF3E3150.toInt())
private val Moonlight = Scene(0xFF0E1A3A.toInt(), 0xFF3E5C98.toInt(), 0xFFF3F1E0.toInt(), 0xFF24386A.toInt(), 0xFF101B36.toInt())
private val Meadow = Scene(0xFF6DB7EA.toInt(), 0xFFDDF1FA.toInt(), 0xFFFFE28A.toInt(), 0xFF7FB98A.toInt(), 0xFF3F8159.toInt())

private fun examplePrint(template: InstantTemplate): Bitmap {
    val scenes = when (template) {
        InstantTemplate.CLASSIC -> listOf(Sunset)
        InstantTemplate.NIGHT -> listOf(Moonlight)
        InstantTemplate.WIDE -> listOf(Meadow)
        InstantTemplate.STRIP -> listOf(Meadow, Sunset, Moonlight)
    }
    return InstantFilm.render(scenes.map(::draw), template, width = EXAMPLE_SIDE)
}

private const val EXAMPLE_SIDE = 360

private fun draw(scene: Scene): Bitmap {
    val side = EXAMPLE_SIDE.toFloat()
    val bitmap = Bitmap.createBitmap(EXAMPLE_SIDE, EXAMPLE_SIDE, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    paint.shader = LinearGradient(0f, 0f, 0f, side * 0.75f, scene.sky, scene.horizon, Shader.TileMode.CLAMP)
    canvas.drawPaint(paint)
    paint.shader = null
    paint.color = scene.sun
    canvas.drawCircle(side * 0.68f, side * 0.36f, side * 0.09f, paint)
    fun hill(color: Int, left: Float, peak: Float, right: Float) {
        paint.color = color
        canvas.drawPath(
            Path().apply {
                moveTo(0f, side)
                lineTo(0f, side * left)
                cubicTo(side * 0.3f, side * peak, side * 0.6f, side * (peak + 0.3f), side, side * right)
                lineTo(side, side)
                close()
            },
            paint,
        )
    }
    hill(scene.far, 0.62f, 0.36f, 0.5f)
    hill(scene.near, 0.84f, 0.56f, 0.72f)
    return bitmap
}
