package dev.pexlechris.panigiria.data

import android.content.Context
import dev.pexlechris.panigiria.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.time.LocalDate

data class EventsState(
    val events: List<Event> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val lastSync: Long? = null,
)

/**
 * Keeps the events of the current and the next year (enough for the timeline).
 * The last server response is cached on disk, so the app works offline.
 */
class EventRepository(
    private val context: Context,
    private val api: Api,
    private val settings: Settings,
) {
    private val _state = MutableStateFlow(EventsState(events = readCache()))
    val state: StateFlow<EventsState> = _state.asStateFlow()
    private val mutex = Mutex()

    private fun years(): List<Int> = LocalDate.now().year.let { listOf(it, it + 1) }

    private fun cacheFile(year: Int): File =
        File(context.filesDir, "cache/${settings.current.cacheKey}/events-$year.json")

    private fun readCache(): List<Event> = years().flatMap { year ->
        val file = cacheFile(year)
        if (!file.exists()) {
            emptyList()
        } else {
            runCatching {
                Graph.json.decodeFromString(ListSerializer(Event.serializer()), file.readText())
            }.getOrDefault(emptyList())
        }
    }.sortedWith(eventOrder)

    private fun writeCache(year: Int, events: List<Event>) {
        val file = cacheFile(year)
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(Graph.json.encodeToString(ListSerializer(Event.serializer()), events))
        tmp.renameTo(file)
    }

    /** Call after the server/token changes. */
    fun reset() {
        _state.value = EventsState(events = readCache())
    }

    suspend fun refresh() = mutex.withLock {
        if (!settings.current.isConfigured) {
            _state.value = EventsState()
            return@withLock
        }
        _state.update { it.copy(loading = true, error = null) }
        try {
            val all = withContext(Dispatchers.IO) {
                years().flatMap { year -> api.events(year).also { writeCache(year, it) } }
            }
            _state.value = EventsState(events = all.sortedWith(eventOrder), lastSync = System.currentTimeMillis())
        } catch (e: ApiException) {
            _state.update { it.copy(loading = false, error = e.message) }
        } catch (e: Exception) {
            _state.update { it.copy(loading = false, error = e.message ?: e.javaClass.simpleName) }
        }
    }

    fun find(id: String): Event? = _state.value.events.firstOrNull { it.id == id }

    /** Optimistic local update (e.g. after an edit is queued or an upload finished). */
    fun upsertLocal(event: Event) {
        _state.update { s ->
            s.copy(events = (s.events.filterNot { it.id == event.id } + event).sortedWith(eventOrder))
        }
    }

    fun removeLocal(id: String) {
        _state.update { s -> s.copy(events = s.events.filterNot { it.id == id }) }
    }
}
