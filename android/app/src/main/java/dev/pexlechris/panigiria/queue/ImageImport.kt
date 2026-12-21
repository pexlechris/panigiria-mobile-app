package dev.pexlechris.panigiria.queue

import android.content.Context
import android.net.Uri
import dev.pexlechris.panigiria.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Shared entry point for "image -> new event": used by the share sheet and by the in-app image picker.
 * Copies each image into private storage, queues it for background processing (AI analysis + upload).
 */
object ImageImport {

    /** Returns how many images were queued successfully. */
    suspend fun queueImages(context: Context, uris: List<Uri>): Int {
        val appContext = context.applicationContext
        var queued = 0
        for (uri in uris) {
            val id = UUID.randomUUID().toString()
            val ok = runCatching {
                withContext(Dispatchers.IO) { ImageUtil.copyUri(appContext, uri, Graph.queue.srcFile(id)) }
                Graph.queue.add(
                    QueueItem(
                        id = id,
                        eventId = UUID.randomUUID().toString(),
                        kind = QueueKind.SHARE,
                        hasImage = true,
                    )
                )
                Uploads.enqueue(appContext, id)
            }.isSuccess
            if (ok) queued++
        }
        return queued
    }

    /** User-facing result message, same wording for every entry point. */
    fun resultMessage(queued: Int): String = when {
        queued == 0 -> "Αποτυχία αποθήκευσης εικόνας"
        !Graph.settings.current.isConfigured -> "Αποθηκεύτηκε — ρύθμισε τη σύνδεση στο Προφίλ για να ανέβει"
        queued == 1 -> "✓ Προστέθηκε στα Πανηγύρια"
        else -> "✓ Προστέθηκαν $queued εικόνες"
    }
}
