package dev.pexlechris.panigiria.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.pexlechris.panigiria.Graph
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

val GREEK: Locale = Locale.forLanguageTag("el-GR")

private val monthYear = DateTimeFormatter.ofPattern("LLLL yyyy", GREEK)
private val weekdayShort = DateTimeFormatter.ofPattern("EEE", GREEK)
private val monthShort = DateTimeFormatter.ofPattern("LLL", GREEK)
private val fullDate = DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", GREEK)

fun YearMonth.greekTitle(): String = format(monthYear).replaceFirstChar { it.titlecase(GREEK) }
fun LocalDate.weekdayShort(): String = format(weekdayShort).trimEnd('.')
fun LocalDate.monthShort(): String = format(monthShort).trimEnd('.')
fun LocalDate.fullGreek(): String = format(fullDate).replaceFirstChar { it.titlecase(GREEK) }

/** ["2027-01-30", "2027-01-31"] -> "30/1, 31/1" */
fun shortDates(dates: List<String?>): String = dates
    .mapNotNull { date -> runCatching { LocalDate.parse(date.orEmpty()) }.getOrNull() }
    .joinToString(", ") { "${it.dayOfMonth}/${it.monthValue}" }

/** Greek capitals are written without accents: "Σάβ" -> "ΣΑΒ". */
fun String.upperNoAccents(): String =
    java.text.Normalizer.normalize(this, java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{Mn}+"), "")
        .uppercase(GREEK)

fun toast(message: String) = Toast.makeText(Graph.app, message, Toast.LENGTH_LONG).show()

/**
 * Screen with its own top bar. Insets are handled by the root Scaffold, so they are zeroed here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Πίσω")
                        }
                    }
                },
                actions = actions,
                windowInsets = WindowInsets(0, 0, 0, 0),
            )
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) { content() }
    }
}

@Composable
fun MessageCard(text: String, isError: Boolean = false, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (isError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer,
            contentColor = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp)) { Text(text, style = MaterialTheme.typography.bodyMedium) }
    }
}

/** Tells admins whether something is visible to everyone or only to them. */
@Composable
fun PrivacyLabel(isPrivate: Boolean, modifier: Modifier = Modifier) {
    val color = if (isPrivate) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (isPrivate) Icons.Outlined.Lock else Icons.Outlined.Public,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            if (isPrivate) "Ιδιωτική" else "Δημόσια",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (isPrivate) FontWeight.Bold else FontWeight.Normal,
            color = color,
        )
    }
}

/** Crossed-out eye: marks an event that only admins can see. */
@Composable
fun PrivateEventPill(modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.onPrimaryContainer
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(50))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Icon(Icons.Outlined.VisibilityOff, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text("ΙΔΙΩΤΙΚΗ", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = color)
    }
}

val SuccessGreen = Color(0xFF2E7D32)
