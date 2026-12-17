package dev.pexlechris.panigiria.share

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import dev.pexlechris.panigiria.Graph
import dev.pexlechris.panigiria.queue.ImageUtil
import dev.pexlechris.panigiria.queue.QueueItem
import dev.pexlechris.panigiria.queue.QueueKind
import dev.pexlechris.panigiria.queue.Uploads
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Invisible activity behind "Share -> Πανηγύρια".
 * Copies the image into private storage, queues it for background processing and closes.
 */
class ShareReceiverActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val uris = extractUris(intent)
        if (uris.isEmpty()) {
            Toast.makeText(applicationContext, "Δεν βρέθηκε εικόνα", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        lifecycleScope.launch {
            var queued = 0
            for (uri in uris) {
                val id = UUID.randomUUID().toString()
                val ok = runCatching {
                    withContext(Dispatchers.IO) { ImageUtil.copyUri(applicationContext, uri, Graph.queue.srcFile(id)) }
                    Graph.queue.add(
                        QueueItem(
                            id = id,
                            eventId = UUID.randomUUID().toString(),
                            kind = QueueKind.SHARE,
                            hasImage = true,
                        )
                    )
                    Uploads.enqueue(applicationContext, id)
                }.isSuccess
                if (ok) queued++
            }

            val message = when {
                queued == 0 -> "Αποτυχία αποθήκευσης εικόνας"
                !Graph.settings.current.isConfigured -> "Αποθηκεύτηκε — ρύθμισε τη σύνδεση στο Προφίλ για να ανέβει"
                queued == 1 -> "✓ Προστέθηκε στα Πανηγύρια"
                else -> "✓ Προστέθηκαν $queued εικόνες"
            }
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    private fun extractUris(intent: Intent?): List<Uri> = when (intent?.action) {
        Intent.ACTION_SEND ->
            listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
    }
}
