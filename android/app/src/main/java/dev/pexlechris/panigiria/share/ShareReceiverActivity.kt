package dev.pexlechris.panigiria.share

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import dev.pexlechris.panigiria.queue.ImageImport
import kotlinx.coroutines.launch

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
            val queued = ImageImport.queueImages(applicationContext, uris)
            Toast.makeText(applicationContext, ImageImport.resultMessage(queued), Toast.LENGTH_SHORT).show()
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
