package dev.pexlechris.panigiria.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.util.UUID

/** Extra image of an event, besides the poster. The server sends private ones only to admins. */
@Serializable
data class ExtraImage(
    val id: String,
    @SerialName("private") val isPrivate: Boolean = false,
)

@Serializable
data class Event(
    val id: String,
    val title: String = "",
    val date: String,
    val time: String? = null,
    val location: String? = null,
    val price: String? = null,
    val artists: String? = null,
    val phone: String? = null,
    val notes: String? = null,
    /** The whole event is visible only to admins; the server never sends such events to viewers. */
    @SerialName("private") val isPrivate: Boolean = false,
    /** Only admins receive it. */
    @SerialName("private_notes") val privateNotes: String? = null,
    val image: String? = null,
    @SerialName("extra_images") val extraImages: List<ExtraImage> = emptyList(),
    val source: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
) {
    val localDate: LocalDate? get() = runCatching { LocalDate.parse(date) }.getOrNull()

    fun toFields() = EventFields(title, date, time, location, price, artists, phone, notes)
}

/** The editable part of an event; also what the AI returns (any field may be null). */
@Serializable
data class EventFields(
    val title: String? = null,
    val date: String? = null,
    val time: String? = null,
    val location: String? = null,
    val price: String? = null,
    val artists: String? = null,
    val phone: String? = null,
    val notes: String? = null,
) {
    /**
     * Carries the edits of the main date ([before] -> [after]) over to this other date of the same poster.
     * The date itself, and whatever was already different on this date (e.g. its own artists), stay.
     */
    fun withEdits(before: EventFields, after: EventFields): EventFields {
        fun pick(own: String?, old: String?, new: String?) = if (own == old) new else own
        return copy(
            title = pick(title, before.title, after.title),
            time = pick(time, before.time, after.time),
            location = pick(location, before.location, after.location),
            price = pick(price, before.price, after.price),
            artists = pick(artists, before.artists, after.artists),
            phone = pick(phone, before.phone, after.phone),
            notes = pick(notes, before.notes, after.notes),
        )
    }
}

/** Another date of the same poster; saved as a separate event with its own id. */
@Serializable
data class EventOccurrence(
    val fields: EventFields,
    val eventId: String = UUID.randomUUID().toString(),
)

/** What the AI found: the first date, and one entry for every other date on the poster. */
data class AnalyzeResult(val fields: EventFields, val more: List<EventFields>)

data class PingResult(val role: String, val label: String, val siteName: String, val aiEnabled: Boolean)

val eventOrder: Comparator<Event> = compareBy({ it.date }, { it.time ?: "" })
