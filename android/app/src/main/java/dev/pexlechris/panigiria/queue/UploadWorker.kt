package dev.pexlechris.panigiria.queue

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.pexlechris.panigiria.Graph
import dev.pexlechris.panigiria.data.ApiException
import dev.pexlechris.panigiria.data.EventFields
import dev.pexlechris.panigiria.data.EventOccurrence
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

object Uploads {
    const val KEY_ID = "queue_id"

    /** Schedules (or restarts) the background upload of one queue item. Runs only with internet. */
    fun enqueue(context: Context, queueId: String) {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setInputData(workDataOf(KEY_ID to queueId))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .addTag("upload")
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork("upload-$queueId", ExistingWorkPolicy.REPLACE, request)
    }
}

private class NeedsReviewException(message: String) : Exception(message)

/**
 * Background pipeline for one queue item:
 * compress to WebP -> (shares only) AI analysis -> save on server -> the poster's other dates
 * -> extra images one by one -> clean up.
 * Every step's result is stored in the queue, so a retry continues where it stopped.
 */
class UploadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(Uploads.KEY_ID) ?: return Result.failure()
        val queue = Graph.queue
        val item = queue.get(id) ?: return Result.success()
        if (item.state == QueueState.DONE || item.state == QueueState.NEEDS_REVIEW) return Result.success()

        queue.update(id) { it.copy(state = QueueState.PROCESSING, attempts = it.attempts + 1, error = null) }

        return try {
            process(id)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: NeedsReviewException) {
            queue.update(id) { it.copy(state = QueueState.NEEDS_REVIEW, error = e.message) }
            Result.success()
        } catch (e: ApiException) {
            fail(id, e.message ?: "Σφάλμα server", e.retryable)
        } catch (e: InvalidImageException) {
            fail(id, e.message ?: "Μη έγκυρη εικόνα", retryable = false)
        } catch (e: IOException) {
            fail(id, e.message ?: "Σφάλμα δικτύου", retryable = true)
        } catch (e: Exception) {
            fail(id, e.message ?: e.javaClass.simpleName, retryable = false)
        }
    }

    private suspend fun fail(id: String, message: String, retryable: Boolean): Result {
        return if (retryable && runAttemptCount < MAX_ATTEMPTS) {
            Graph.queue.update(id) { it.copy(state = QueueState.RETRYING, error = message) }
            Result.retry()
        } else {
            Graph.queue.update(id) { it.copy(state = QueueState.FAILED, error = message) }
            Result.failure()
        }
    }

    private suspend fun process(id: String) {
        val queue = Graph.queue
        var item = queue.get(id) ?: return

        if (!Graph.settings.current.isConfigured) {
            throw ApiException(0, "not_configured", "Δεν έχει ρυθμιστεί σύνδεση — πήγαινε στο Προφίλ", false)
        }

        // 1. Compress (only once; the compressed file survives retries).
        val webp = queue.webpFile(id)
        if (item.hasImage && !webp.exists()) {
            val src = queue.srcFile(id)
            if (!src.exists()) throw InvalidImageException("Η εικόνα δεν βρέθηκε στη συσκευή")
            withContext(Dispatchers.IO) { ImageUtil.compress(src, webp, queue.thumbFile(id)) }
            src.delete()
        }
        for (extra in item.newExtras) {
            val out = queue.extraWebpFile(id, extra.id)
            if (out.exists()) continue
            val src = queue.extraSrcFile(id, extra.id)
            if (!src.exists()) throw InvalidImageException("Μια επιπλέον εικόνα δεν βρέθηκε στη συσκευή")
            withContext(Dispatchers.IO) { ImageUtil.compress(src, out, null) }
            src.delete()
        }

        // 2. AI analysis for shared images (only once).
        val fields: EventFields = item.fields ?: run {
            if (!item.hasImage) throw IllegalStateException("Δεν υπάρχουν στοιχεία για αποστολή")
            val extracted = try {
                Graph.api.analyze(webp)
            } catch (e: ApiException) {
                if (e.code == "ai_not_configured" || e.code == "ai_no_result") throw NeedsReviewException(e.message ?: "")
                throw e
            }
            // The ids of the other dates are stored with them, so a retry never creates duplicates.
            item = queue.update(id) {
                it.copy(fields = extracted.fields, more = extracted.more.map { other -> EventOccurrence(other) })
            } ?: return
            extracted.fields
        }
        if (fields.date.isNullOrBlank()) {
            throw NeedsReviewException("Το AI δεν βρήκε ημερομηνία — άνοιξέ το και συμπλήρωσέ τη")
        }

        // 3. Save on the server (idempotent: same eventId on every retry).
        val source = if (item.kind == QueueKind.SHARE) "ai" else "manual"
        val sendImage = item.hasImage && !item.imageUploaded
        var event = Graph.api.save(
            eventId = item.eventId,
            fields = fields,
            image = if (sendImage) webp else null,
            removeImage = item.removeImage,
            source = source,
            isPrivate = item.isPrivate,
            privateNotes = item.privateNotes,
            removedExtras = item.removedExtras,
            extraPrivacy = item.extraPrivacy,
        )

        if (sendImage) queue.update(id) { it.copy(imageUploaded = true) }
        Graph.events.upsertLocal(event)

        // 4. The other dates of the poster: separate events that share the poster already on the server.
        for (other in item.more) {
            val saved = Graph.api.save(
                eventId = other.eventId,
                fields = other.fields,
                image = null,
                removeImage = false,
                source = source,
                isPrivate = item.isPrivate,
                privateNotes = item.privateNotes,
                imageFrom = if (item.hasImage) item.eventId else null,
            )
            Graph.events.upsertLocal(saved)
        }

        // 5. Extra images, one request each, so a retry only sends the ones that are still missing.
        for (extra in item.newExtras) {
            val file = queue.extraWebpFile(id, extra.id)
            event = Graph.api.addExtra(item.eventId, extra, file)
            queue.update(id) { q -> q.copy(newExtras = q.newExtras.filterNot { it.id == extra.id }) }
            withContext(Dispatchers.IO) { file.delete() }
            Graph.events.upsertLocal(event)
        }

        queue.update(id) { it.copy(state = QueueState.DONE, fields = event.toFields(), error = null) }
        withContext(Dispatchers.IO) { webp.delete() }
        Graph.events.upsertLocal(event)
    }

    companion object {
        private const val MAX_ATTEMPTS = 12
    }
}
