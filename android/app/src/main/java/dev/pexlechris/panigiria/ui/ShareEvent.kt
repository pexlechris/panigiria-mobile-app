package dev.pexlechris.panigiria.ui

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Size
import coil3.toBitmap
import dev.pexlechris.panigiria.Graph
import dev.pexlechris.panigiria.data.Event
import dev.pexlechris.panigiria.share.ShareReceiverActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Shares the poster image directly; events without a poster share their public link instead.
 * Private events have no working public link, so without a poster there is nothing to share.
 */
@Composable
fun ShareButton(event: Event, baseUrl: String, buttonSize: Dp = 48.dp, iconSize: Dp = 24.dp) {
    if (event.isPrivate && event.image == null) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(buttonSize)
            .clip(CircleShape)
            .clickable(enabled = !busy) {
                if (event.image == null) {
                    shareLink(context, event, baseUrl)
                } else {
                    busy = true
                    scope.launch {
                        try {
                            sharePoster(context, event)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            toast("Αποτυχία κοινοποίησης: ${e.message}")
                        } finally {
                            busy = false
                        }
                    }
                }
            },
    ) {
        if (busy) {
            CircularProgressIndicator(Modifier.size(iconSize), strokeWidth = 2.dp)
        } else {
            Icon(
                Icons.Outlined.Share,
                contentDescription = "Κοινοποίηση",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

/** Posters are stored as WebP, which some chat apps don't treat as a normal photo: share a JPEG. */
private suspend fun sharePoster(context: Context, event: Event) {
    val request = ImageRequest.Builder(context)
        .data(Graph.api.imageUrl(event))
        .size(Size.ORIGINAL)
        .allowHardware(false)
        .build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult
        ?: throw IOException("η αφίσα δεν φορτώθηκε")

    val file = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        File(dir, "afisa-${event.date}-${event.id.take(8)}.jpg").also { target ->
            target.outputStream().use { out ->
                if (!result.image.toBitmap().compress(Bitmap.CompressFormat.JPEG, 92, out)) {
                    throw IOException("μετατροπή σε JPEG")
                }
            }
        }
    }

    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType("image/jpeg")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    send.clipData = ClipData.newRawUri(null, uri)
    val chooser = Intent.createChooser(send, "Κοινοποίηση αφίσας")
        // Our own app also accepts images: hide it, so the poster is not imported again by mistake.
        .putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, ShareReceiverActivity::class.java)))
    context.startActivity(chooser)
}

/** Shares the public link of the event (server's index.php?e=ID, works without a token). */
fun shareLink(context: Context, event: Event, baseUrl: String) {
    val url = baseUrl + "?e=" + Uri.encode(event.id)
    val text = buildString {
        appendLine(event.title.ifBlank { "Εκδήλωση" })
        append(event.localDate?.fullGreek() ?: event.date)
        event.time?.let { append(", $it") }
        appendLine()
        event.location?.let { appendLine(it) }
        appendLine()
        append(url) // own last line, so chat apps don't glue it to the text
    }
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/plain")
        .putExtra(Intent.EXTRA_SUBJECT, event.title)
        .putExtra(Intent.EXTRA_TEXT, text)
    context.startActivity(Intent.createChooser(send, "Κοινοποίηση εκδήλωσης"))
}
