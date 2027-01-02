package app.galeria.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.magnifier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.galeria.R
import app.galeria.data.BlurSpec
import app.galeria.data.EditGeometry
import app.galeria.data.EditHistory
import app.galeria.data.ImageEditState
import app.galeria.data.NormalizedPoint
import app.galeria.data.StrokeShape
import app.galeria.data.TextOverlay
import app.galeria.data.TextPainter
import app.galeria.data.normalizedDegrees
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Where the result is in the view. */
private class ResultPlace(view: IntSize, val geometry: EditGeometry) {
    val scale = minOf(view.width / geometry.outputWidth.toFloat(), view.height / geometry.outputHeight.toFloat())
    val left = (view.width - geometry.outputWidth * scale) / 2f
    val top = (view.height - geometry.outputHeight * scale) / 2f
    val bounds = Rect(left, top, left + geometry.outputWidth * scale, top + geometry.outputHeight * scale)

    /** From 0 to 1. */
    fun pointAt(offset: Offset) = NormalizedPoint(
        ((offset.x - left) / bounds.width).coerceIn(0f, 1f),
        ((offset.y - top) / bounds.height).coerceIn(0f, 1f),
    )

    fun inView(x: Float, y: Float): Offset = geometry.toOutput(x, y).let { Offset(left + it.x * scale, top + it.y * scale) }

    /** Where a point of the photo gets by moving it on the result, without leaving it. */
    fun moved(x: Float, y: Float, by: Offset): NormalizedPoint =
        pointAt(inView(x, y) + by).let { geometry.toPhoto(it.x, it.y) }
}

/** The preview and, depending on the tool, what a finger does on it. Everything goes through [onHistory]. */
@Composable
internal fun EditedPhoto(
    preview: Bitmap,
    photo: Bitmap,
    tool: EditorTool,
    markup: MarkupState,
    /** Not the value: several touches may come before the next composition. */
    history: () -> EditHistory,
    onHistory: (EditHistory) -> Unit,
) {
    var magnifierPosition by remember { mutableStateOf<Offset?>(null) }
    var viewSize by remember { mutableStateOf(IntSize.Zero) }
    val state = history().state
    fun place() = ResultPlace(viewSize, EditGeometry(photo.width, photo.height, history().state))
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Image(
            bitmap = preview.asImageBitmap(),
            contentDescription = stringResource(R.string.edit_preview),
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { viewSize = it }
                // Not keyed on the preview: a new one would restart the handler and lose the stroke under way.
                .pointerInput(tool, photo) {
                    when (tool) {
                        EditorTool.DRAW, EditorTool.MOSAIC -> detectStrokes(
                            place = ::place,
                            onFinger = { magnifierPosition = it },
                            onPoints = { place, points ->
                                val settled = history().settled
                                onHistory(history().drag(settled.withStroke(tool, markup, place.geometry, points)))
                            },
                            onEnd = { onHistory(history().settle()) },
                            onCancel = { onHistory(history().drag(history().settled)) },
                        )
                        EditorTool.TEXT, EditorTool.STICKER -> {
                            val sticker = tool == EditorTool.STICKER
                            val margin = 24.dp.toPx()
                            detectTransforms(
                                onStart = { touch ->
                                    val start = history().settle().state
                                    val place = place()
                                    val touched = start.texts.indexOfLast {
                                        it.sticker == sticker && it.isUnder(touch, place, photo, margin)
                                    }
                                    if (touched >= 0) markup.selected = touched
                                    val text = markup.selectedIn(start, sticker)
                                    val index = markup.selected
                                    Transform(
                                        onTap = { if (touched < 0) markup.selected = MarkupState.NOTHING },
                                        onChange = { pan, zoom, turn ->
                                            if (text != null) {
                                                onHistory(history().drag(start.withText(index, text.transformed(place, pan, zoom, turn))))
                                            }
                                        },
                                    )
                                },
                                onEnd = { onHistory(history().settle()) },
                            )
                        }
                        EditorTool.BLUR -> detectTransforms(
                            onStart = {
                                val start = history().settle().state
                                val place = place()
                                Transform(
                                    onTap = {},
                                    onChange = { pan, zoom, turn ->
                                        start.blur?.let {
                                            onHistory(history().drag(start.copy(blur = it.transformed(place, pan, zoom, turn))))
                                        }
                                    },
                                )
                            },
                            onEnd = { onHistory(history().settle()) },
                        )
                        else -> Unit
                    }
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
        if (viewSize == IntSize.Zero) return@Box
        val place = place()
        when (tool) {
            EditorTool.TEXT, EditorTool.STICKER -> {
                val sticker = tool == EditorTool.STICKER
                markup.selectedIn(state, sticker)?.let { text ->
                    Canvas(Modifier.fillMaxSize()) { drawOutline(text, place, photo) }
                }
                state.texts.forEachIndexed { index, text ->
                    if (text.sticker != sticker) return@forEachIndexed
                    val painter = remember(text, photo) { TextPainter(text, photo.width, photo.height) }
                    MovableNode(
                        label = text.text,
                        center = place.inView(text.x, text.y),
                        size = maxOf(painter.width, painter.height) * place.scale,
                        selected = index == markup.selected,
                        onSelect = { markup.selected = index },
                        onMove = { by ->
                            onHistory(history().change(state.withText(index, text.transformed(place, place.step(by), 1f, 0f))))
                        },
                    )
                }
            }
            EditorTool.BLUR -> state.blur?.let { blur ->
                Canvas(Modifier.fillMaxSize()) { drawSharpArea(blur, place, photo) }
                MovableNode(
                    label = stringResource(R.string.blur_sharp_area),
                    center = place.inView(blur.x, blur.y),
                    size = 0f,
                    selected = null,
                    onSelect = null,
                    onMove = { by -> onHistory(history().change(state.copy(blur = blur.transformed(place, place.step(by), 1f, 0f)))) },
                )
            }
            else -> Unit
        }
    }
}

private fun ImageEditState.withStroke(
    tool: EditorTool,
    markup: MarkupState,
    geometry: EditGeometry,
    points: List<NormalizedPoint>,
): ImageEditState {
    if (tool == EditorTool.MOSAIC) {
        return geometry.mosaic(points.first(), points.last())?.let { copy(mosaics = mosaics + it) } ?: this
    }
    val erasing = markup.draw == MarkupOption.ERASER
    if (erasing && drawings.isEmpty()) return this
    val stroke = geometry.stroke(
        points = points,
        color = markup.drawColor,
        widthFraction = markup.drawSize / 100f,
        shape = if (erasing) StrokeShape.FREEHAND else markup.shape,
        eraser = erasing,
    )
    return if (stroke == null) this else copy(drawings = drawings + stroke)
}

private fun TextOverlay.transformed(place: ResultPlace, pan: Offset, zoom: Float, turn: Float): TextOverlay {
    val center = place.moved(x, y, pan)
    val scale = place.geometry.sizeScale
    val sizes = MarkupState.TEXT_SIZES
    return copy(
        x = center.x,
        y = center.y,
        sizeFraction = (sizeFraction * zoom).coerceIn(sizes.start / 100f * scale, sizes.endInclusive / 100f * scale),
        rotation = place.geometry.turned(rotation, turn),
    )
}

private fun BlurSpec.transformed(place: ResultPlace, pan: Offset, zoom: Float, turn: Float): BlurSpec {
    val center = place.moved(x, y, pan)
    val scale = place.geometry.sizeScale
    val sizes = MarkupState.BLUR_SIZES
    return copy(
        x = center.x,
        y = center.y,
        radiusFraction = (radiusFraction * zoom).coerceIn(sizes.start / 100f * scale, sizes.endInclusive / 100f * scale),
        rotation = place.geometry.turned(rotation, turn),
    )
}

/** An angle of the photo after turning what is seen by [turn] degrees. */
private fun EditGeometry.turned(rotation: Float, turn: Float): Float =
    if (turn == 0f) rotation else toPhotoAngle(normalizedDegrees(toOutputAngle(rotation) + turn))

private fun TextOverlay.isUnder(touch: Offset, place: ResultPlace, photo: Bitmap, margin: Float): Boolean {
    val painter = TextPainter(this, photo.width, photo.height)
    val offset = place.geometry.offsetIn(
        NormalizedPoint(x, y),
        rotation,
        (touch.x - place.left) / place.scale,
        (touch.y - place.top) / place.scale,
    )
    return abs(offset.x) * place.scale <= maxOf(painter.width * place.scale / 2f, margin) &&
        abs(offset.y) * place.scale <= maxOf(painter.height * place.scale / 2f, margin)
}

/** One finger draws from the first touch on, so that a tap leaves a dot. */
private suspend fun PointerInputScope.detectStrokes(
    place: () -> ResultPlace,
    onFinger: (Offset?) -> Unit,
    onPoints: (ResultPlace, List<NormalizedPoint>) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
) = awaitEachGesture {
    val down = awaitFirstDown()
    down.consume()
    val current = place()
    val points = mutableListOf(current.pointAt(down.position))
    fun add(offset: Offset) {
        val point = current.pointAt(offset)
        val last = points.last()
        // Closer than this they cannot be told apart.
        if (maxOf(abs(point.x - last.x), abs(point.y - last.y)) >= 0.002f) points += point
    }
    try {
        onPoints(current, points)
        val lifted = drag(down.id) { change ->
            change.historical.forEach { add(it.position) }
            add(change.position)
            change.consume()
            onFinger(change.position)
            onPoints(current, points)
        }
        if (lifted) onEnd() else onCancel()
    } finally {
        onFinger(null)
    }
}

/** What a gesture does, counted from its start. */
private class Transform(val onTap: () -> Unit, val onChange: (pan: Offset, zoom: Float, turn: Float) -> Unit)

/** Moves with one finger, and also scales and turns with two. */
private suspend fun PointerInputScope.detectTransforms(onStart: (Offset) -> Transform, onEnd: () -> Unit) = awaitEachGesture {
    val transform = onStart(awaitFirstDown().position)
    var moving = false
    var pan = Offset.Zero
    var zoom = 1f
    var turn = 0f
    do {
        val event = awaitPointerEvent()
        pan += event.calculatePan()
        zoom *= event.calculateZoom()
        turn += event.calculateRotation()
        moving = moving || pan.getDistance() > viewConfiguration.touchSlop || event.changes.count { it.pressed } > 1
        if (moving) {
            transform.onChange(pan, zoom, turn)
            event.changes.forEach { if (it.positionChanged()) it.consume() }
        }
    } while (event.changes.any { it.pressed })
    if (moving) onEnd() else transform.onTap()
}

/** A twentieth of the result in a direction. */
private fun ResultPlace.step(direction: Offset) = Offset(direction.x * bounds.width, direction.y * bounds.height) * 0.05f

/** The preview takes the gestures. This only lets a screen reader find something on it, choose it and move it. */
@Composable
private fun MovableNode(
    label: String,
    center: Offset,
    size: Float,
    selected: Boolean?,
    onSelect: (() -> Unit)?,
    onMove: (Offset) -> Unit,
) {
    val side = maxOf(with(LocalDensity.current) { size.toDp() }, 48.dp)
    val moves = listOf(
        stringResource(R.string.nudge_left) to Offset(-1f, 0f),
        stringResource(R.string.nudge_right) to Offset(1f, 0f),
        stringResource(R.string.nudge_up) to Offset(0f, -1f),
        stringResource(R.string.nudge_down) to Offset(0f, 1f),
    )
    Box(
        Modifier
            .offset {
                val half = side.toPx() / 2f
                IntOffset((center.x - half).roundToInt(), (center.y - half).roundToInt())
            }
            .size(side)
            .semantics {
                contentDescription = label
                selected?.let { this.selected = it }
                onSelect?.let { select ->
                    onClick {
                        select()
                        true
                    }
                }
                customActions = moves.map { (name, by) ->
                    CustomAccessibilityAction(name) {
                        onMove(by)
                        true
                    }
                }
            },
    )
}

/** A light line over a dark one, to be seen on any photo. */
private fun DrawScope.drawGuide(path: Path, place: ResultPlace) =
    clipRect(place.bounds.left, place.bounds.top, place.bounds.right, place.bounds.bottom) {
        drawPath(path, Color.Black.copy(alpha = 0.5f), style = Stroke(3.dp.toPx()))
        drawPath(path, Color.White, style = Stroke(1.5.dp.toPx()))
    }

private fun DrawScope.drawOutline(text: TextOverlay, place: ResultPlace, photo: Bitmap) {
    val painter = TextPainter(text, photo.width, photo.height)
    val x = painter.width / 2f
    val y = painter.height / 2f
    val corners = floatArrayOf(-x, -y, x, -y, x, y, -x, y)
    Matrix().apply {
        setRotate(text.rotation)
        postTranslate(text.x * photo.width, text.y * photo.height)
        postConcat(place.geometry.toOutput)
        postScale(place.scale, place.scale)
        postTranslate(place.left, place.top)
    }.mapPoints(corners)
    drawGuide(
        Path().apply {
            moveTo(corners[0], corners[1])
            for (index in 2 until corners.size step 2) lineTo(corners[index], corners[index + 1])
            close()
        },
        place,
    )
}

private fun DrawScope.drawSharpArea(blur: BlurSpec, place: ResultPlace, photo: Bitmap) {
    val center = place.inView(blur.x, blur.y)
    val radius = blur.radiusFraction * minOf(photo.width, photo.height) * place.scale
    drawGuide(
        Path().apply {
            if (blur.linear) {
                val radians = Math.toRadians(place.geometry.toOutputAngle(blur.rotation).toDouble())
                val along = Offset(cos(radians).toFloat(), sin(radians).toFloat())
                val across = Offset(-along.y, along.x) * radius
                val far = along * (size.width + size.height)
                for (side in listOf(across, -across)) {
                    (center + side - far).let { moveTo(it.x, it.y) }
                    (center + side + far).let { lineTo(it.x, it.y) }
                }
            } else {
                addOval(Rect(center, radius))
            }
        },
        place,
    )
}
