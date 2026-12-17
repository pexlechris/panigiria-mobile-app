package dev.pexlechris.panigiria.queue

import android.content.Context
import dev.pexlechris.panigiria.Graph
import dev.pexlechris.panigiria.data.Event
import dev.pexlechris.panigiria.data.EventFields
import dev.pexlechris.panigiria.data.EventOccurrence
import dev.pexlechris.panigiria.data.ExtraImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.util.UUID

@Serializable
enum class QueueKind {
    SHARE,
    MANUAL,

    /** Record of a finished deletion: only shown in the notifications, never uploaded. */
    DELETE,
}

@Serializable
enum class QueueState { PENDING, PROCESSING, RETRYING, NEEDS_REVIEW, FAILED, DONE }

/**
 * One pending change for the server. Shared images are kept in the app's private
 * files dir (not the cache dir) until the server confirms the upload, so they cannot be lost.
 */
@Serializable
data class QueueItem(
    val id: String,
    val eventId: String,
    val kind: QueueKind,
    val state: QueueState = QueueState.PENDING,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** null for shares until the AI has filled them in. */
    val fields: EventFields? = null,
    /** The other dates of the same poster; each one becomes a separate event that shares the poster. */
    val more: List<EventOccurrence> = emptyList(),
    val hasImage: Boolean = false,
    /** The server already has the poster, so a retry does not send it again. */
    val imageUploaded: Boolean = false,
    val removeImage: Boolean = false,
    val isEdit: Boolean = false,
    /** Whether the whole event is private; null = unchanged. */
    val isPrivate: Boolean? = null,
    /** null = unchanged, "" = cleared. */
    val privateNotes: String? = null,
    /** Extra images still to be uploaded; each one is taken off the list once the server has it. */
    val newExtras: List<ExtraImage> = emptyList(),
    /** Ids of extra images to delete from the server. */
    val removedExtras: List<String> = emptyList(),
    /** Extra images already on the server whose public/private setting changed (id -> private). */
    val extraPrivacy: Map<String, Boolean> = emptyMap(),
    val error: String? = null,
    val attempts: Int = 0,
) {
    val isActive: Boolean
        get() = state == QueueState.PENDING || state == QueueState.PROCESSING || state == QueueState.RETRYING

    val needsAttention: Boolean
        get() = state == QueueState.FAILED || state == QueueState.NEEDS_REVIEW
}

class QueueStore(context: Context) {
    private val dir = File(context.filesDir, "queue").apply { mkdirs() }
    private val indexFile = File(dir, "queue.json")
    private val mutex = Mutex()
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<QueueItem>> = _items.asStateFlow()

    /** Original shared/picked image (before compression). */
    fun srcFile(id: String) = File(dir, "$id.src")

    /** Compressed WebP that is uploaded. */
    fun webpFile(id: String) = File(dir, "$id.webp")

    /** Small preview for the notifications list (kept until the item is cleared). */
    fun thumbFile(id: String) = File(dir, "$id.thumb.webp")

    /** Extra image as picked, and compressed for upload. */
    fun extraSrcFile(id: String, imageId: String) = File(dir, "$id.extra-$imageId.src")
    fun extraWebpFile(id: String, imageId: String) = File(dir, "$id.extra-$imageId.webp")

    fun get(id: String): QueueItem? = _items.value.firstOrNull { it.id == id }

    private fun load(): List<QueueItem> = runCatching {
        Graph.json.decodeFromString(ListSerializer(QueueItem.serializer()), indexFile.readText())
    }.getOrDefault(emptyList())

    private suspend fun persist(list: List<QueueItem>) = withContext(Dispatchers.IO) {
        val tmp = File(dir, "queue.json.tmp")
        tmp.writeText(Graph.json.encodeToString(ListSerializer(QueueItem.serializer()), list))
        tmp.renameTo(indexFile)
        _items.value = list
    }

    suspend fun add(item: QueueItem) = mutex.withLock {
        persist(_items.value.filterNot { it.id == item.id } + item)
    }

    /** Adds a "deleted" entry to the notifications, after the server has confirmed the deletion. */
    suspend fun addDeleted(event: Event) {
        val id = UUID.randomUUID().toString()
        // Reuse the preview of an earlier upload of this event, if there is one on the device.
        withContext(Dispatchers.IO) {
            _items.value.filter { item -> item.eventId == event.id || item.more.any { it.eventId == event.id } }
                .map { thumbFile(it.id) }
                .lastOrNull { it.exists() }
                ?.let { thumb -> runCatching { thumb.copyTo(thumbFile(id), overwrite = true) } }
        }
        add(
            QueueItem(
                id = id,
                eventId = event.id,
                kind = QueueKind.DELETE,
                state = QueueState.DONE,
                fields = event.toFields(),
            )
        )
    }

    suspend fun update(id: String, transform: (QueueItem) -> QueueItem): QueueItem? = mutex.withLock {
        var updated: QueueItem? = null
        val list = _items.value.map {
            if (it.id == id) transform(it).copy(updatedAt = System.currentTimeMillis()).also { u -> updated = u } else it
        }
        if (updated != null) persist(list)
        updated
    }

    suspend fun remove(id: String) = mutex.withLock {
        withContext(Dispatchers.IO) {
            // Every file of an item is named "<id>.<something>".
            dir.listFiles { file -> file.name.startsWith("$id.") }?.forEach { it.delete() }
        }
        persist(_items.value.filterNot { it.id == id })
    }

    suspend fun clearDone() {
        _items.value.filter { it.state == QueueState.DONE }.forEach { remove(it.id) }
    }
}
