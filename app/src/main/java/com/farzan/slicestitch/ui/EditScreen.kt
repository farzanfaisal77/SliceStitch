package com.farzan.slicestitch.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.farzan.slicestitch.EditState
import kotlin.math.roundToInt

@Composable
fun EditScreen(
    state: EditState,
    onTopYChange: (Float) -> Unit,
    onBottomYChange: (Float) -> Unit,
    onResetLines: () -> Unit,
    onNewImage: () -> Unit,
    onStitch: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val source = state.source ?: return
    val image = source.asImageBitmap()

    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Mark the slice",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "Drag the two lines • pinch to zoom • double-tap to reset",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onNewImage) { Text("New image") }
        }

        SliceCanvas(
            image = image,
            topY = state.topY,
            bottomY = state.bottomY,
            onTopYChange = onTopYChange,
            onBottomYChange = onBottomYChange,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StitchPreview(
                image = image,
                topY = state.topY,
                bottomY = state.bottomY,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .clip(RoundedCornerShape(14.dp)),
            )

            val cutPx = (state.bottomY - state.topY).roundToInt()
            val outHeight = (image.height - cutPx).coerceAtLeast(0)
            Text(
                text = "Removing $cutPx px → output ${image.width} × $outHeight px",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onResetLines, modifier = Modifier.weight(1f)) {
                    Text("Reset lines")
                }
                Button(onClick = onStitch, modifier = Modifier.weight(2f)) {
                    Text("Stitch result")
                }
            }
        }
    }
}

/**
 * Live miniature of the stitched output: the part above the cut on top, the
 * part below it underneath. Cheap because it only draws two scaled sub-images.
 */
@Composable
private fun StitchPreview(
    image: ImageBitmap,
    topY: Float,
    bottomY: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.background(MaterialTheme.colorScheme.surfaceVariant)) {
        val topSrc = topY.roundToInt().coerceIn(0, image.height)
        val bottomSrc = bottomY.roundToInt().coerceIn(topSrc, image.height)
        val keptHeight = image.height - (bottomSrc - topSrc)
        if (keptHeight <= 0) return@Canvas

        val scale = minOf(size.width / image.width, size.height / keptHeight)
        val drawnWidth = image.width * scale
        val drawnHeight = keptHeight * scale
        val left = (size.width - drawnWidth) / 2f
        val top = (size.height - drawnHeight) / 2f
        val topPartHeight = (topSrc * scale).roundToInt()

        if (topSrc > 0) {
            drawImage(
                image = image,
                srcOffset = IntOffset(0, 0),
                srcSize = IntSize(image.width, topSrc),
                dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                dstSize = IntSize(drawnWidth.roundToInt(), topPartHeight),
                filterQuality = FilterQuality.Medium,
            )
        }
        if (bottomSrc < image.height) {
            drawImage(
                image = image,
                srcOffset = IntOffset(0, bottomSrc),
                srcSize = IntSize(image.width, image.height - bottomSrc),
                dstOffset = IntOffset(left.roundToInt(), top.roundToInt() + topPartHeight),
                dstSize = IntSize(
                    drawnWidth.roundToInt(),
                    ((image.height - bottomSrc) * scale).roundToInt(),
                ),
                filterQuality = FilterQuality.Medium,
            )
        }
    }
}
