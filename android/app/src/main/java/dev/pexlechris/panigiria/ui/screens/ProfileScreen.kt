package dev.pexlechris.panigiria.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.pexlechris.panigiria.BuildConfig
import dev.pexlechris.panigiria.Graph
import dev.pexlechris.panigiria.data.ApiException
import dev.pexlechris.panigiria.data.Connection
import dev.pexlechris.panigiria.queue.Uploads
import dev.pexlechris.panigiria.ui.MessageCard
import dev.pexlechris.panigiria.ui.ScreenScaffold
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen() {
    val conn by Graph.settings.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var url by remember(conn.baseUrl) { mutableStateOf(conn.baseUrl) }
    // Only a newly typed token. The saved one is never put in the field, so it cannot be revealed or copied.
    var token by remember { mutableStateOf("") }
    val hasSavedToken = conn.token.isNotBlank()
    var showToken by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    fun saveAndCheck() {
        val baseUrl = Connection.normalizeBaseUrl(url)
        val typedToken = token.trim()
        // The saved token is reused only for the same address, so it is never sent to another server.
        if (typedToken.isEmpty() && hasSavedToken && baseUrl.isNotEmpty() && baseUrl != conn.baseUrl) {
            result = "Άλλαξες τη διεύθυνση του server: γράψε και το token του" to true
            return
        }
        val candidate = Connection(baseUrl = baseUrl, token = typedToken.ifEmpty { conn.token })
        if (!candidate.isConfigured) {
            result = "Συμπλήρωσε διεύθυνση και token" to true
            return
        }
        checking = true
        result = null
        scope.launch {
            try {
                val ping = Graph.api.ping(candidate)
                val connectionChanged = candidate.baseUrl != conn.baseUrl || candidate.token != conn.token
                Graph.settings.save(candidate.copy(role = ping.role, label = ping.label, siteName = ping.siteName))
                token = ""
                showToken = false
                if (connectionChanged) Graph.events.reset()
                Graph.events.refresh()
                // Items that failed because the app was not configured can now go through.
                Graph.queue.items.value.filter { it.isActive }.forEach { Uploads.enqueue(context, it.id) }

                val roleText = if (ping.role == "admin") "πλήρη δικαιώματα" else "μόνο προβολή"
                val aiText = if (ping.aiEnabled) "AI ενεργό" else "AI ανενεργό στον server"
                result = "✓ Συνδέθηκε${ping.label.takeIf { it.isNotBlank() }?.let { " ως $it" } ?: ""} ($roleText, $aiText)" to false
            } catch (e: ApiException) {
                result = "Αποτυχία: ${e.message}" to true
            } finally {
                checking = false
            }
        }
    }

    ScreenScaffold(title = "Προφίλ") {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Σύνδεση με server", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Η διεύθυνση του φακέλου στον server και το token. Μπορείς να βάλεις και τα στοιχεία ενός φίλου για να βλέπεις τα δικά του πανηγύρια.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                label = { Text("Διεύθυνση server") },
                placeholder = { Text("https://www.example.com/panigiria-app/") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = { Text(if (hasSavedToken) "Νέο token" else "Token") },
                supportingText = if (hasSavedToken) {
                    { Text("Υπάρχει αποθηκευμένο token. Άφησέ το κενό για να το κρατήσεις.") }
                } else {
                    null
                },
                singleLine = true,
                visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    if (token.isNotEmpty()) {
                        IconButton(onClick = { showToken = !showToken }) {
                            Icon(
                                if (showToken) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                contentDescription = if (showToken) "Απόκρυψη" else "Εμφάνιση",
                            )
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(onClick = { saveAndCheck() }, enabled = !checking, modifier = Modifier.fillMaxWidth()) {
                if (checking) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text("Αποθήκευση & έλεγχος σύνδεσης")
            }
            result?.let { (text, isError) -> MessageCard(text, isError = isError) }

            if (conn.isConfigured && result == null) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                    Column(Modifier.padding(14.dp)) {
                        Text("Τρέχουσα σύνδεση", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(conn.baseUrl, style = MaterialTheme.typography.bodyMedium)
                        val who = listOfNotNull(
                            conn.label?.takeIf { it.isNotBlank() },
                            when (conn.role) { "admin" -> "πλήρη δικαιώματα"; "viewer" -> "μόνο προβολή"; else -> null },
                        ).joinToString(" · ")
                        if (who.isNotBlank()) Text(who, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))

            Text("Λειτουργία στο παρασκήνιο", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Σε Xiaomi / HyperOS το σύστημα μπορεί να σταματά τις εφαρμογές στο παρασκήνιο. " +
                    "Για να ανεβαίνουν οι αφίσες αξιόπιστα αφού κλείσεις την εφαρμογή:\n" +
                    "• Αυτόματη εκκίνηση: ενεργή\n" +
                    "• Εξοικονόμηση μπαταρίας: Χωρίς περιορισμούς",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = {
                context.startActivity(
                    Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }) { Text("Άνοιγμα ρυθμίσεων εφαρμογής") }

            Spacer(Modifier.height(16.dp))
            Text(
                "Έκδοση ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
