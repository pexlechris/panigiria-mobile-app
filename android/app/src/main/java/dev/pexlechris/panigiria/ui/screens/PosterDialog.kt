package dev.pexlechris.panigiria.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.max
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Size

private val CLOSE_SIZE = 36.dp

/** Thickness of the black frame around the image. */
private val FRAME = 10.dp

/** The button is centered this far outside the frame corner: it overlaps the frame but not the image. */
private val CLOSE_OUTSET = 5.dp

/**
 * Poster popup: the image with a thin black frame, centered, with a margin of at least 10% of the
 * shorter screen side. While zooming in, the frame grows with the image up to the available area.
 * Close button on the top-right corner of the frame (never over the image), pinch/double-tap to zoom.
 */
@Composable
fun PosterDialog(model: Any, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            // At least enough room on every side for the close button, also while zoomed in.
            val margin = max(min(maxWidth, maxHeight) * 0.1f, 28.dp)
            val areaWidth = maxWidth - margin * 2 - FRAME * 2
            val areaHeight = maxHeight - margin * 2 - FRAME * 2
            // Width / height of the image, null until it loads.
            var ratio by remember(model) { mutableStateOf<Float?>(null) }
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }

            val r = ratio
            val imageSize = if (r == null) {
                DpSize(160.dp, 160.dp)
            } else {
                val fitWidth = min(areaWidth, areaHeight * r)
                DpSize(min(fitWidth * scale, areaWidth), min(fitWidth / r * scale, areaHeight))
            }
            val frameSize = DpSize(imageSize.width + FRAME * 2, imageSize.height + FRAME * 2)
            val context = LocalContext.current
            // Full resolution: the frame is still small when the request starts, and zoom needs the detail.
            val request = remember(model, context) {
                ImageRequest.Builder(context).data(model).size(Size.ORIGINAL).build()
            }
            Box(
                modifier = Modifier
                    .size(frameSize)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
                contentAlignment = Alignment.Center,
            ) {
                var loading by remember { mutableStateOf(true) }
                var failed by remember { mutableStateOf(false) }
                val transform = rememberTransformableState { zoom, pan, _ ->
                    scale = (scale * zoom).coerceIn(1f, 5f)
                    offset = if (scale == 1f) Offset.Zero else offset + pan
                }

                AsyncImage(
                    model = request,
                    contentDescription = "Αφίσα",
                    contentScale = ContentScale.Fit,
                    onState = { state ->
                        loading = state is AsyncImagePainter.State.Loading
                        failed = state is AsyncImagePainter.State.Error
                        if (state is AsyncImagePainter.State.Success) {
                            val image = state.result.image
                            if (image.width > 0 && image.height > 0) ratio = image.width.toFloat() / image.height
                        }
                    },
                    modifier = Modifier
                        .padding(FRAME)
                        .fillMaxSize()
                        .clipToBounds()
                        .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
                        .transformable(transform)
                        .pointerInput(Unit) {
                            detectTapGestures(onDoubleTap = {
                                scale = if (scale > 1f) 1f else 2.5f
                                offset = Offset.Zero
                            })
                        },
                )

                if (loading) CircularProgressIndicator(color = Color.White)
                if (failed) Text("Αποτυχία φόρτωσης εικόνας", color = Color.White)
            }

            // Placed from the center of the screen, on the top-right corner of the frame.
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .offset(
                        x = frameSize.width / 2 + CLOSE_OUTSET,
                        y = -(frameSize.height / 2 + CLOSE_OUTSET),
                    )
                    .size(CLOSE_SIZE)
                    .background(Color(0xFF3A3A3A), CircleShape),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = "Κλείσιμο", tint = Color.White)
            }
        }
    }
}
