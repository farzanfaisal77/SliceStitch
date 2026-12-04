package com.farzan.slicestitch.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

/** How the image is fitted into the viewport before any pinch-zoom is applied. */
internal data class Fit(val scale: Float, val topLeft: Offset, val size: Size)

/** Minimum height (in image pixels) of the slice being removed. */
private const val MIN_SLICE_PX = 1f

private const val MAX_ZOOM = 8f

private fun computeFit(imageWidth: Float, imageHeight: Float, viewWidth: Float, viewHeight: Float): Fit {
    if (imageWidth <= 0f || imageHeight <= 0f || viewWidth <= 0f || viewHeight <= 0f) {
        return Fit(1f, Offset.Zero, Size.Zero)
    }
    val scale = minOf(viewWidth / imageWidth, viewHeight / imageHeight)
    val width = imageWidth * scale
    val height = imageHeight * scale
    return Fit(scale, Offset((viewWidth - width) / 2f, (viewHeight - height) / 2f), Size(width, height))
}

/**
 * Keeps the zoomed image covering the viewport (or centered when smaller than it).
 *
 * screenPoint = imagePoint * fitScale * zoom + offset, with `offset` clamped here.
 */
private fun clampOffset(offset: Offset, zoom: Float, fit: Fit, viewport: IntSize): Offset {
    if (viewport.width <= 0 || viewport.height <= 0) return Offset.Zero
    if (fit.size.width <= 0f || fit.size.height <= 0f) return Offset.Zero

    fun clampAxis(off: Float, baseTopLeft: Float, baseSize: Float, view: Float): Float {
        val scaledSize = baseSize * zoom
        return if (scaledSize >= view) {
            val minOffset = view - scaledSize - baseTopLeft * zoom
            val maxOffset = -baseTopLeft * zoom
            off.coerceIn(minOffset, maxOffset)
        } else {
            (view - scaledSize) / 2f - baseTopLeft * zoom
        }
    }

    return Offset(
        clampAxis(offset.x, fit.topLeft.x, fit.size.width, viewport.width.toFloat()),
        clampAxis(offset.y, fit.topLeft.y, fit.size.height, viewport.height.toFloat()),
    )
}

/**
 * Interactive editor for the horizontal slice to remove.
 *
 * The slice always spans the full image width: only two horizontal lines exist
 * and they can be dragged up/down. Touching anywhere else pans; two fingers
 * pinch-zoom; double-tap resets the view.
 *
 * [topY]/[bottomY] are in image pixel coordinates.
 */
@Composable
fun SliceCanvas(
    image: ImageBitmap,
    topY: Float,
    bottomY: Float,
    onTopYChange: (Float) -> Unit,
    onBottomYChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Always-current copies so the gesture handlers never read stale values.
    val currentTop by rememberUpdatedState(topY)
    val currentBottom by rememberUpdatedState(bottomY)
    val currentOnTopChange by rememberUpdatedState(onTopYChange)
    val currentOnBottomChange by rememberUpdatedState(onBottomYChange)

    var viewport by remember { mutableStateOf(IntSize.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    val fit = remember(image, viewport) {
        computeFit(
            imageWidth = image.width.toFloat(),
            imageHeight = image.height.toFloat(),
            viewWidth = viewport.width.toFloat(),
            viewHeight = viewport.height.toFloat(),
        )
    }

    LaunchedEffect(fit) {
        zoom = 1f
        offset = Offset.Zero
    }

    val lineColor = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val textMeasurer = rememberTextMeasurer()

    Canvas(
        modifier
            .onSizeChanged { viewport = it }
            .pointerInput(image) {
                detectTapGestures(onDoubleTap = {
                    zoom = 1f
                    offset = Offset.Zero
                })
            }
            // Line dragging: consumes the tracked pointer so the pan/zoom handler below cancels.
            .pointerInput(fit) {
                val imageHeight = image.height.toFloat()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val left = fit.topLeft.x * zoom + offset.x
                    val right = left + fit.size.width * zoom
                    if (down.position.x < left || down.position.x > right) return@awaitEachGesture

                    val topScreenY = (fit.topLeft.y + currentTop * fit.scale) * zoom + offset.y
                    val bottomScreenY = (fit.topLeft.y + currentBottom * fit.scale) * zoom + offset.y
                    val distanceTop = abs(down.position.y - topScreenY)
                    val distanceBottom = abs(down.position.y - bottomScreenY)
                    val hitRadius = 28f
                    if (distanceTop > hitRadius && distanceBottom > hitRadius) return@awaitEachGesture

                    val draggingTop = distanceTop <= distanceBottom
                    val pointerId = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change: PointerInputChange = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) break
                        val dragY = (change.position - change.previousPosition).y
                        if (dragY != 0f) {
                            change.consume()
                            val deltaImage = dragY / (fit.scale * zoom)
                            if (draggingTop) {
                                currentOnTopChange(
                                    (currentTop + deltaImage).coerceIn(0f, currentBottom - MIN_SLICE_PX)
                                )
                            } else {
                                currentOnBottomChange(
                                    (currentBottom + deltaImage).coerceIn(currentTop + MIN_SLICE_PX, imageHeight)
                                )
                            }
                        }
                        if (event.changes.all { !it.pressed }) break
                    }
                }
            }

            .pointerInput(fit) {
                detectTransformGestures { centroid, pan, gestureZoom, _ ->
                    val oldZoom = zoom
                    val newZoom = (oldZoom * gestureZoom).coerceIn(1f, MAX_ZOOM)
                    var nextOffset = if (newZoom != oldZoom && oldZoom > 0f) {
                        val ratio = newZoom / oldZoom
                        centroid - (centroid - offset) * ratio
                    } else {
                        offset
                    }
                    nextOffset += pan
                    nextOffset = clampOffset(nextOffset, newZoom, fit, viewport)
                    zoom = newZoom
                    offset = nextOffset
                }
            },
    ) {
        val z = zoom
        val tx = fit.topLeft.x * z + offset.x
        val ty = fit.topLeft.y * z + offset.y
        val drawnWidth = fit.size.width * z
        val drawnHeight = fit.size.height * z
        if (drawnWidth <= 0f || drawnHeight <= 0f) return@Canvas

        withTransform({
            translate(tx, ty)
            scale(z, z, pivot = Offset.Zero)
        }) {
            drawImage(
                image = image,
                srcOffset = IntOffset.Zero,
                srcSize = IntSize(image.width, image.height),
                dstOffset = IntOffset.Zero,
                dstSize = IntSize(fit.size.width.roundToInt(), fit.size.height.roundToInt()),
                filterQuality = FilterQuality.High,
            )
        }

        val yTop = (fit.topLeft.y + topY * fit.scale) * z + offset.y
        val yBottom = (fit.topLeft.y + bottomY * fit.scale) * z + offset.y

        // Shade the slice that will be removed.
        drawRect(
            color = Color.Black.copy(alpha = 0.55f),
            topLeft = Offset(tx, yTop),
            size = Size(drawnWidth, yBottom - yTop),
        )

        val stroke = 2.dp.toPx()
        val dash = PathEffect.dashPathEffect(floatArrayOf(16f, 10f))
        listOf(yTop, yBottom).forEach { y ->
            drawLine(
                color = lineColor,
                start = Offset(tx, y),
                end = Offset(tx + drawnWidth, y),
                strokeWidth = stroke,
                pathEffect = dash,
                cap = StrokeCap.Round,
            )
        }

        // Grip pill in the middle of each line.
        val centerX = tx + drawnWidth / 2f
        val pillWidth = 64.dp.toPx()
        val pillHeight = 26.dp.toPx()
        listOf(yTop, yBottom).forEach { y ->
            drawRoundRect(
                color = lineColor,
                topLeft = Offset(centerX - pillWidth / 2f, y - pillHeight / 2f),
                size = Size(pillWidth, pillHeight),
                cornerRadius = CornerRadius(pillHeight / 2f),
            )
            val gripHalfWidth = pillWidth * 0.22f
            val gripSpacing = pillHeight * 0.24f
            (-1..1).forEach { row ->
                drawLine(
                    color = onPrimary,
                    start = Offset(centerX - gripHalfWidth, y + row * gripSpacing),
                    end = Offset(centerX + gripHalfWidth, y + row * gripSpacing),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }

        val cutHeight = yBottom - yTop
        if (cutHeight > 56.dp.toPx()) {
            val label = textMeasurer.measure(
                text = "Removed",
                style = TextStyle(
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 12.sp,
                    letterSpacing = 1.5.sp,
                ),
            )
            drawText(
                textLayoutResult = label,
                topLeft = Offset(
                    tx + (drawnWidth - label.size.width) / 2f,
                    yTop + (cutHeight - label.size.height) / 2f,
                ),
            )
        }

        // Subtle border around the image bounds.
        drawRect(
            color = Color.White.copy(alpha = 0.25f),
            topLeft = Offset(tx, ty),
            size = Size(drawnWidth, drawnHeight),
            style = Stroke(width = 1.dp.toPx()),
        )

    }
}
