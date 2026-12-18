package dev.pexlechris.panigiria.data

import dev.pexlechris.panigiria.Graph
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(
    val status: Int,
    val code: String,
    message: String,
    val retryable: Boolean,
) : Exception(message)

class Api(private val settings: Settings) {

    /** Shared client; adds the token only to requests that go to the configured server. */
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            val conn = settings.current
            val serverHost = conn.baseUrl.toHttpUrlOrNull()?.host
            val withToken = if (
                conn.token.isNotBlank() &&
                request.url.host == serverHost &&
                request.header(TOKEN_HEADER) == null
            ) {
                request.newBuilder().header(TOKEN_HEADER, conn.token).build()
            } else {
                request
            }
            chain.proceed(withToken)
        }
        .build()

    private fun url(action: String, vararg params: Pair<String, String>, conn: Connection = settings.current): HttpUrl {
        val builder = conn.apiUrl.toHttpUrlOrNull()?.newBuilder()
            ?: throw ApiException(0, "bad_url", "Μη έγκυρη διεύθυνση server — έλεγξε το Προφίλ", false)
        builder.addQueryParameter("action", action)
        params.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        return builder.build()
    }

    private suspend fun call(request: Request): JsonObject = withContext(Dispatchers.IO) {
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw ApiException(0, "network", "Δεν υπάρχει σύνδεση με τον server (${e.message ?: e.javaClass.simpleName})", true)
        }
        response.use { r ->
            val body = r.body?.string().orEmpty()
            val obj = runCatching { Graph.json.parseToJsonElement(body).jsonObject }.getOrNull()
            val ok = obj?.get("ok")?.jsonPrimitive?.booleanOrNull == true
            if (!r.isSuccessful || !ok) {
                val err = runCatching { obj?.get("error")?.jsonObject }.getOrNull()
                val code = err?.get("code")?.jsonPrimitive?.contentOrNull ?: "http_${r.code}"
                val message = err?.get("message")?.jsonPrimitive?.contentOrNull
                    ?: "Μη αναμενόμενη απάντηση server (HTTP ${r.code})"
                val retryable = r.code == 429 || (r.code >= 500 && r.code != 501) || r.code == 408
                throw ApiException(r.code, code, message, retryable)
            }
            obj!!
        }
    }

    /** Checks a connection before it is saved (uses the given token, not the stored one). */
    suspend fun ping(conn: Connection): PingResult {
        val request = Request.Builder()
            .url(url("ping", conn = conn))
            .header(TOKEN_HEADER, conn.token)
            .build()
        val o = call(request)
        return PingResult(
            role = o["role"]?.jsonPrimitive?.contentOrNull ?: "viewer",
            label = o["label"]?.jsonPrimitive?.contentOrNull ?: "",
            siteName = o["site_name"]?.jsonPrimitive?.contentOrNull ?: "",
            aiEnabled = o["ai"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }

    /** Years that have data on the server. */
    suspend fun years(): List<Int> {
        val o = call(Request.Builder().url(url("years")).build())
        return o["years"]?.jsonArray?.map { it.jsonPrimitive.int }.orEmpty()
    }

    suspend fun events(year: Int): List<Event> {
        val o = call(Request.Builder().url(url("events", "year" to year.toString())).build())
        val list = o["events"] ?: return emptyList()
        return Graph.json.decodeFromJsonElement(ListSerializer(Event.serializer()), list)
    }

    suspend fun analyze(webp: File): AnalyzeResult {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("image", "poster.webp", webp.asRequestBody(WEBP))
            .build()
        val o = call(Request.Builder().url(url("analyze")).post(body).build())
        return AnalyzeResult(
            fields = Graph.json.decodeFromJsonElement(EventFields.serializer(), o["fields"]!!),
            more = o["more"]?.let { Graph.json.decodeFromJsonElement(ListSerializer(EventFields.serializer()), it) }.orEmpty(),
        )
    }

    /**
     * [isPrivate]: whether only admins see the event; null leaves it as it is on the server.
     * [privateNotes]: null leaves them as they are on the server, "" clears them.
     * [removedExtras] and [extraPrivacy] change existing extra images; new ones go through [addExtra].
     * [imageFrom]: id of an event whose poster this one shares, so the same image is never uploaded again.
     */
    suspend fun save(
        eventId: String,
        fields: EventFields,
        image: File?,
        removeImage: Boolean,
        source: String,
        isPrivate: Boolean? = null,
        privateNotes: String? = null,
        removedExtras: List<String> = emptyList(),
        extraPrivacy: Map<String, Boolean> = emptyMap(),
        imageFrom: String? = null,
    ): Event {
        val payload = buildJsonObject {
            put("id", eventId)
            put("title", fields.title)
            put("date", fields.date)
            put("time", fields.time)
            put("location", fields.location)
            put("price", fields.price)
            put("artists", fields.artists)
            put("phone", fields.phone)
            put("notes", fields.notes)
            put("source", source)
            if (imageFrom != null) put("image_from", imageFrom)
            if (isPrivate != null) put("private", isPrivate)
            if (privateNotes != null) put("private_notes", privateNotes)
            if (removedExtras.isNotEmpty()) putJsonArray("extra_remove") { removedExtras.forEach { add(it) } }
            if (extraPrivacy.isNotEmpty()) {
                putJsonObject("extra_private") { extraPrivacy.forEach { (id, isPrivate) -> put(id, isPrivate) } }
            }
        }
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("event", payload.toString())
            .apply {
                if (removeImage) addFormDataPart("remove_image", "1")
                if (image != null) addFormDataPart("image", "poster.webp", image.asRequestBody(WEBP))
            }
            .build()
        val o = call(Request.Builder().url(url("save")).post(body).build())
        return Graph.json.decodeFromJsonElement(Event.serializer(), o["event"]!!)
    }

    /** Uploads one extra image; idempotent, so it is safe to retry with the same image id. */
    suspend fun addExtra(eventId: String, extra: ExtraImage, webp: File): Event {
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("id", eventId)
            .addFormDataPart("img", extra.id)
            .addFormDataPart("private", if (extra.isPrivate) "1" else "0")
            .addFormDataPart("image", "extra.webp", webp.asRequestBody(WEBP))
            .build()
        val o = call(Request.Builder().url(url("add_extra")).post(body).build())
        return Graph.json.decodeFromJsonElement(Event.serializer(), o["event"]!!)
    }

    suspend fun delete(eventId: String) {
        val body = FormBody.Builder().add("id", eventId).build()
        call(Request.Builder().url(url("delete")).post(body).build())
    }

    /** Poster URL; "v" changes when the event changes, so cached images are refreshed. */
    fun imageUrl(event: Event): String =
        url("image", "id" to event.id, "v" to (event.updatedAt ?: "")).toString()

    /** An extra image never changes under the same id, so it needs no version parameter. */
    fun extraImageUrl(eventId: String, imageId: String): String =
        url("extra_image", "id" to eventId, "img" to imageId).toString()

    companion object {
        const val TOKEN_HEADER = "X-Token"
        private val WEBP = "image/webp".toMediaType()
    }
}
