package app.galeria.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.Paint
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.CropFrame
import app.galeria.data.CropHandle
import app.galeria.data.CropSpec
import app.galeria.data.EditGeometry
import app.galeria.data.ImageEditState
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.launch

/**
 * What the crop tool looks at: a point of the turned photo, in the middle of the view, and how large a pixel is.
 * [turn] tells for which orientation of the photo.
 */
private data class CropCamera(val x: Float, val y: Float, val zoom: Float, val turn: Int)

/**
 * The [photo] as it was taken under the frame of the crop. Turning, mirroring and straightening only move it,
 * so none of them waits for another preview.
 */
@Composable
internal fun CropView(
    photo: Bitmap,
    state: ImageEditState,
    onCrop: (CropSpec?) -> Unit,
    /** When the finger is lifted. */
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    // Wide enough for a handle not to start the back gesture of the system.
    val margin = with(density) { 32.dp.toPx() }
    val reach = with(density) { 28.dp.toPx() }
    val scope = rememberCoroutineScope()
    var size by remember { mutableStateOf(IntSize.Zero) }
    val geometry = remember(photo.width, photo.height, state) { EditGeometry(photo.width, photo.height, state) }
    val turn = state.rotationDegrees + if (state.flipHorizontal) 1 else 0
    val fitted = CropCamera(
        geometry.frame.centerX,
        geometry.frame.centerY,
        minOf(
            (size.width - 2 * margin) / geometry.frame.width,
            (size.height - 2 * margin) / geometry.frame.height,
        ).coerceAtLeast(0.001f),
        turn,
    )
    // While a handle is dragged the photo stays still, and then it moves to where the new frame is centered.
    var held by remember { mutableStateOf<CropCamera?>(null) }
    val holding = remember { Animatable(0f) }
    val camera = held?.takeIf { it.turn == turn }?.let { from ->
        val part = holding.value
        CropCamera(
            fitted.x + (from.x - fitted.x) * part,
            fitted.y + (from.y - fitted.y) * part,
            fitted.zoom + (from.zoom - fitted.zoom) * part,
            turn,
        )
    } ?: fitted
    val frame = geometry.frame.inView(camera, state.straighten, size)
    val currentGeometry by rememberUpdatedState(geometry)
    val currentCamera by rememberUpdatedState(camera)
    val currentFrame by rememberUpdatedState(frame)
    val currentOnCrop by rememberUpdatedState(onCrop)
    val currentOnFinished by rememberUpdatedState(onFinished)
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG) }
    Box(modifier.clipToBounds().onSizeChanged { size = it }) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                var handle: CropHandle? = null
                var start = CropFrame(0f, 0f, 1f, 1f)
                var total = Offset.Zero
                val release = {
                    currentOnFinished()
                    if (handle != null) {
                        scope.launch {
                            holding.animateTo(0f)
                            held = null
                        }
                    }
                }
                detectDragGestures(
                    onDragStart = { offset ->
                        handle = handleAt(currentFrame, offset, reach)
                        start = currentGeometry.frame
                        total = Offset.Zero
                        if (handle != null) {
                            held = currentCamera
                            scope.launch { holding.snapTo(1f) }
                        }
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        val crop = currentGeometry.crop
                        val zoom = currentCamera.zoom
                        val dragged = handle
                        val next = if (dragged == null) {
                            crop.move(currentGeometry.frame, amount.x / zoom, amount.y / zoom)
                        } else {
                            total += amount
                            crop.resize(start, dragged, total.x / zoom, total.y / zoom, currentGeometry.ratio)
                        }
                        currentOnCrop(crop.spec(next))
                    },
                    onDragEnd = { release() },
                    onDragCancel = { release() },
                )
            },
        ) {
            if (size == IntSize.Zero) return@Canvas
            val matrix = geometry.matrix(geometry.frame).apply {
                postScale(camera.zoom, camera.zoom)
                postTranslate(frame.left, frame.top)
            }
            drawIntoCanvas { it.nativeCanvas.drawBitmap(photo, matrix, paint) }
            drawFrame(frame)
        }
        // The canvas takes the gestures. These only tell a screen reader where the handles are.
        CropHandle.entries.forEach { handle ->
            val label = stringResource(handle.labelRes)
            val grow = stringResource(R.string.crop_grow)
            val shrink = stringResource(R.string.crop_shrink)
            fun step(sign: Int): Boolean {
                val now = currentGeometry.frame
                val next = currentGeometry.crop.resize(
                    now,
                    handle,
                    sign * handle.x * now.width * 0.05f,
                    sign * handle.y * now.height * 0.05f,
                    currentGeometry.ratio,
                )
                currentOnCrop(currentGeometry.crop.spec(next))
                currentOnFinished()
                return true
            }
            Box(
                Modifier
                    .offset {
                        val half = 24.dp.toPx()
                        IntOffset(
                            (frame.center.x + handle.x * frame.width / 2f - half).roundToInt(),
                            (frame.center.y + handle.y * frame.height / 2f - half).roundToInt(),
                        )
                    }
                    .size(48.dp)
                    .systemGestureExclusion()
                    .semantics {
                        contentDescription = label
                        customActions = listOf(
                            CustomAccessibilityAction(grow) { step(1) },
                            CustomAccessibilityAction(shrink) { step(-1) },
                        )
                    },
            )
        }
    }
}

private val CropHandle.labelRes: Int
    @StringRes get() = when (this) {
        CropHandle.TOP_LEFT -> R.string.crop_top_left
        CropHandle.TOP -> R.string.crop_top
        CropHandle.TOP_RIGHT -> R.string.crop_top_right
        CropHandle.RIGHT -> R.string.crop_right
        CropHandle.BOTTOM_RIGHT -> R.string.crop_bottom_right
        CropHandle.BOTTOM -> R.string.crop_bottom
        CropHandle.BOTTOM_LEFT -> R.string.crop_bottom_left
        CropHandle.LEFT -> R.string.crop_left
    }

private fun CropFrame.inView(camera: CropCamera, degrees: Float, size: IntSize): Rect {
    val radians = Math.toRadians(degrees.toDouble())
    val dx = (centerX - camera.x) * camera.zoom
    val dy = (centerY - camera.y) * camera.zoom
    val x = size.width / 2f + (dx * cos(radians) - dy * sin(radians)).toFloat()
    val y = size.height / 2f + (dx * sin(radians) + dy * cos(radians)).toFloat()
    val halfWidth = width * camera.zoom / 2f
    val halfHeight = height * camera.zoom / 2f
    return Rect(x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight)
}

/** Null away from the edges, where a drag moves the photo. */
private fun handleAt(frame: Rect, touch: Offset, reach: Float): CropHandle? {
    fun edge(value: Float, first: Float, last: Float): Int {
        val nearest = if (abs(value - first) < abs(value - last)) -1 else 1
        return if (abs(value - if (nearest < 0) first else last) <= reach) nearest else 0
    }
    if (!frame.inflate(reach).contains(touch)) return null
    val x = edge(touch.x, frame.left, frame.right)
    val y = edge(touch.y, frame.top, frame.bottom)
    return CropHandle.entries.firstOrNull { it.x == x && it.y == y }
}

private fun DrawScope.drawFrame(frame: Rect) {
    val shade = Color.Black.copy(alpha = 0.6f)
    drawRect(shade, Offset.Zero, Size(size.width, frame.top.coerceAtLeast(0f)))
    drawRect(shade, Offset(0f, frame.bottom), Size(size.width, (size.height - frame.bottom).coerceAtLeast(0f)))
    drawRect(shade, Offset(0f, frame.top), Size(frame.left.coerceAtLeast(0f), frame.height))
    drawRect(shade, Offset(frame.right, frame.top), Size((size.width - frame.right).coerceAtLeast(0f), frame.height))
    val line = 1.dp.toPx()
    for (third in 1..2) {
        val x = frame.left + frame.width * third / 3f
        val y = frame.top + frame.height * third / 3f
        drawLine(Color.White.copy(alpha = 0.5f), Offset(x, frame.top), Offset(x, frame.bottom), line)
        drawLine(Color.White.copy(alpha = 0.5f), Offset(frame.left, y), Offset(frame.right, y), line)
    }
    drawRect(Color.White, frame.topLeft, frame.size, style = Stroke(line))
    val thick = 4.dp.toPx()
    val length = minOf(20.dp.toPx(), frame.width / 4f, frame.height / 4f)
    val outer = frame.inflate(thick / 2f)
    CropHandle.entries.forEach { handle ->
        val x = outer.center.x + handle.x * outer.width / 2f
        val y = outer.center.y + handle.y * outer.height / 2f
        // A corner goes along both of its edges towards the inside, and a side is centered on its own.
        val along = if (handle.x == 0) length / 2f else -handle.x * length
        val down = if (handle.y == 0) length / 2f else -handle.y * length
        if (handle.y != 0) {
            drawLine(Color.White, Offset(if (handle.x == 0) x - along else x, y), Offset(x + along, y), thick, StrokeCap.Square)
        }
        if (handle.x != 0) {
            drawLine(Color.White, Offset(x, if (handle.y == 0) y - down else y), Offset(x, y + down), thick, StrokeCap.Square)
        }
    }
}

/** A ruler that is dragged under a fixed mark, from -45 to 45 degrees. It holds on to zero. */
@Composable
internal fun StraightenRuler(
    degrees: Float,
    onDegrees: (Float) -> Unit,
    /** When the finger is lifted. */
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val limit = ImageEditState.MAX_STRAIGHTEN
    val label = stringResource(R.string.straighten)
    val shown = stringResource(R.string.degrees_value, degrees)
    val current by rememberUpdatedState(degrees)
    val currentOnDegrees by rememberUpdatedState(onDegrees)
    val currentOnFinished by rememberUpdatedState(onFinished)
    Column(
        modifier
            .height(56.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = shown
                progressBarRangeInfo = ProgressBarRangeInfo(degrees, -limit..limit, steps = 89)
                setProgress {
                    currentOnDegrees(it.coerceIn(-limit, limit))
                    currentOnFinished()
                    true
                }
            }
            .pointerInput(Unit) {
                var dragged = 0f
                detectHorizontalDragGestures(
                    onDragStart = { dragged = current },
                    onDragEnd = { currentOnFinished() },
                    onDragCancel = { currentOnFinished() },
                ) { change, amount ->
                    change.consume()
                    dragged = (dragged - amount / DEGREE_WIDTH.toPx()).coerceIn(-limit, limit)
                    currentOnDegrees(if (abs(dragged) < 0.5f) 0f else (dragged * 10).roundToInt() / 10f)
                }
            },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(shown, color = EditorAccent, style = MaterialTheme.typography.labelLarge)
        Canvas(Modifier.fillMaxWidth().height(32.dp).clipToBounds()) {
            val middle = size.width / 2f
            for (mark in -limit.toInt()..limit.toInt()) {
                val x = middle + (mark - degrees) * DEGREE_WIDTH.toPx()
                if (x < 0f || x > size.width) continue
                val fade = 1f - abs(x - middle) / middle * 0.8f
                val tall = mark % 10 == 0
                val half = (if (tall) 9.dp else 6.dp).toPx()
                drawLine(
                    Color.White.copy(alpha = if (tall) fade else fade * 0.6f),
                    Offset(x, center.y - half),
                    Offset(x, center.y + half),
                    (if (tall) 2.dp else 1.dp).toPx(),
                )
            }
            drawLine(EditorAccent, Offset(middle, 0f), Offset(middle, size.height), 2.dp.toPx())
        }
    }
}

private val DEGREE_WIDTH = 7.dp
