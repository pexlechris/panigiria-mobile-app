package dev.pexlechris.panigiria.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest

data class Connection(
    val baseUrl: String = "",
    val token: String = "",
    val role: String? = null,
    val label: String? = null,
    val siteName: String? = null,
) {
    val isConfigured: Boolean get() = baseUrl.isNotBlank() && token.isNotBlank()

    /** Unknown role (not yet checked) is allowed; the server enforces permissions anyway. */
    val canWrite: Boolean get() = role == null || role == "admin"

    val apiUrl: String get() = baseUrl + "api.php"

    /**
     * Stable key per server and token, used to keep separate offline caches: what an admin
     * token has downloaded (private notes) must not show up after switching to a viewer token.
     */
    val cacheKey: String
        get() = MessageDigest.getInstance("SHA-1")
            .digest("$baseUrl\n$token".toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(12)

    companion object {
        /** "pexlechris.dev/panigiria" -> "https://pexlechris.dev/panigiria/" */
        fun normalizeBaseUrl(input: String): String {
            var s = input.trim()
            if (s.isEmpty()) return ""
            if (!s.startsWith("http://") && !s.startsWith("https://")) s = "https://$s"
            s = s.substringBefore('?').removeSuffix("api.php").removeSuffix("index.php")
            if (!s.endsWith("/")) s += "/"
            return s
        }
    }
}

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Connection> = _state.asStateFlow()
    val current: Connection get() = _state.value

    private fun read() = Connection(
        baseUrl = prefs.getString("base_url", "") ?: "",
        token = prefs.getString("token", "") ?: "",
        role = prefs.getString("role", null),
        label = prefs.getString("label", null),
        siteName = prefs.getString("site_name", null),
    )

    fun save(connection: Connection) {
        prefs.edit()
            .putString("base_url", connection.baseUrl)
            .putString("token", connection.token)
            .putString("role", connection.role)
            .putString("label", connection.label)
            .putString("site_name", connection.siteName)
            .apply()
        _state.value = connection
    }
}
