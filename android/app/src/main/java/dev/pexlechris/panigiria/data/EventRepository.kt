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
import java.time.ZoneId

data class EventsState(
    val events: List<Event> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null,
    val lastSync: Long? = null,
)

/**
 * Keeps the events of the timeline. The current and the next year are refreshed regularly; older years
 * are downloaded only when the past tab asks for them, and then served from the disk cache.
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

    /** Whether the older years were already checked since the app started (or the connection changed). */
    @Volatile
    private var pastChecked = false

    private fun recentYears(): List<Int> = LocalDate.now().year.let { listOf(it, it + 1) }

    /** Years before the current one that have data on the server. */
    private suspend fun pastYears(): List<Int> = LocalDate.now().year.let { thisYear -> api.years().filter { it < thisYear } }

    /** A cached past year is complete only if it was downloaded after that year ended. */
    private fun needsDownload(year: Int): Boolean {
        val yearEnd = LocalDate.of(year + 1, 1, 1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        // lastModified() is 0 when the file does not exist.
        return cacheFile(year).lastModified() < yearEnd
    }

    /** Keeps the cached file for offline use, but downloads that year again the next time it is checked. */
    private fun markStale(event: Event?) {
        val year = event?.localDate?.year ?: return
        cacheFile(year).setLastModified(0)
    }

    private fun cacheDir(): File = File(context.filesDir, "cache/${settings.current.cacheKey}")

    private fun cacheFile(year: Int): File = File(cacheDir(), "events-$year.json")

    private fun readCache(): List<Event> = cacheDir()
        .listFiles { file -> CACHE_FILE.matches(file.name) }
        .orEmpty()
        .flatMap { file ->
            runCatching {
                Graph.json.decodeFromString(ListSerializer(Event.serializer()), file.readText())
            }.getOrDefault(emptyList())
        }
        .sortedWith(eventOrder)

    private fun writeCache(year: Int, events: List<Event>) {
        val file = cacheFile(year)
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(Graph.json.encodeToString(ListSerializer(Event.serializer()), events))
        tmp.renameTo(file)
    }

    /** Call after the server/token changes. */
    fun reset() {
        pastChecked = false
        _state.value = EventsState(events = readCache())
    }

    /** Downloads the current and the next year; with [includePast] also every older year. */
    suspend fun refresh(includePast: Boolean = false) = download {
        val years = if (includePast) pastYears() + recentYears() else recentYears()
        if (includePast) pastChecked = true
        years
    }

    /** Called when the past tab opens: downloads only the older years that are not cached yet. */
    suspend fun loadPast() {
        if (pastChecked) return
        download {
            if (pastChecked) emptyList() else pastYears().filter(::needsDownload).also { pastChecked = true }
        }
    }

    /** Downloads the years chosen by [chooseYears]; the events of all other years stay as they are. */
    private suspend fun download(chooseYears: suspend () -> List<Int>) = mutex.withLock {
        if (!settings.current.isConfigured) {
            _state.value = EventsState()
            return@withLock
        }
        _state.update { it.copy(loading = true, error = null) }
        try {
            val years = withContext(Dispatchers.IO) { chooseYears() }
            val fresh = withContext(Dispatchers.IO) {
                years.flatMap { year -> api.events(year).also { writeCache(year, it) } }
            }
            _state.update { s ->
                val others = s.events.filter { it.localDate?.year !in years }
                EventsState(
                    // Fresh events go first, so they win if an event moved to another year.
                    events = (fresh + others).distinctBy { it.id }.sortedWith(eventOrder),
                    lastSync = System.currentTimeMillis(),
                )
            }
        } catch (e: ApiException) {
            pastChecked = false
            _state.update { it.copy(loading = false, error = e.message) }
        } catch (e: Exception) {
            pastChecked = false
            _state.update { it.copy(loading = false, error = e.message ?: e.javaClass.simpleName) }
        }
    }

    fun find(id: String): Event? = _state.value.events.firstOrNull { it.id == id }

    /** Optimistic local update (e.g. after an edit is queued or an upload finished). */
    fun upsertLocal(event: Event) {
        markStale(find(event.id))
        markStale(event)
        _state.update { s ->
            s.copy(events = (s.events.filterNot { it.id == event.id } + event).sortedWith(eventOrder))
        }
    }

    fun removeLocal(id: String) {
        markStale(find(id))
        _state.update { s -> s.copy(events = s.events.filterNot { it.id == id }) }
    }

    private companion object {
        val CACHE_FILE = Regex("events-\\d{4}\\.json")
    }
}
