package dev.pexlechris.panigiria.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.pexlechris.panigiria.Graph
import dev.pexlechris.panigiria.queue.QueueItem
import dev.pexlechris.panigiria.queue.QueueKind
import dev.pexlechris.panigiria.queue.QueueState
import dev.pexlechris.panigiria.queue.Uploads
import dev.pexlechris.panigiria.ui.ScreenScaffold
import dev.pexlechris.panigiria.ui.SuccessGreen
import dev.pexlechris.panigiria.ui.fullGreek
import dev.pexlechris.panigiria.ui.shortDates
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val timeFormat = DateTimeFormatter.ofPattern("dd/MM HH:mm")

/**
 * Status of everything that was shared/saved (waiting, uploaded, failed or needs review), plus deletions.
 * Images stay on the device until the server confirms them, so a failure never loses data.
 */
@Composable
fun NotificationsScreen(onReview: (String) -> Unit, onOpenEvent: (String) -> Unit) {
    val items by Graph.queue.items.collectAsStateWithLifecycle()
    val sorted = remember(items) { items.sortedByDescending { it.createdAt } }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var toDelete by remember { mutableStateOf<QueueItem?>(null) }

    ScreenScaffold(
        title = "Ειδοποιήσεις",
        actions = {
            if (items.any { it.state == QueueState.DONE }) {
                IconButton(onClick = { scope.launch { Graph.queue.clearDone() } }) {
                    Icon(Icons.Outlined.DeleteSweep, contentDescription = "Καθαρισμός ολοκληρωμένων")
                }
            }
        },
    ) {
        if (sorted.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Δεν υπάρχουν ειδοποιήσεις.\nΌταν κοινοποιείς μια αφίσα, εδώ θα βλέπεις αν ανέβηκε.\nΕδώ φαίνονται και οι διαγραφές.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(sorted, key = { it.id }) { item ->
                    QueueCard(
                        item = item,
                        onClick = {
                            when (item.state) {
                                // A deleted event has nothing to open.
                                QueueState.DONE -> if (item.kind != QueueKind.DELETE) onOpenEvent(item.eventId) else Unit
                                QueueState.NEEDS_REVIEW, QueueState.FAILED -> onReview(item.id)
                                else -> Unit
                            }
                        },
                        onRetry = {
                            scope.launch {
                                Graph.queue.update(item.id) { it.copy(state = QueueState.PENDING, error = null, attempts = 0) }
                                Uploads.enqueue(context, item.id)
                            }
                        },
                        onReview = { onReview(item.id) },
                        onDelete = { toDelete = item },
                    )
                }
            }
        }
    }

    toDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Αφαίρεση;") },
            text = {
                Text(
                    if (item.kind == QueueKind.DELETE) "Η ειδοποίηση θα αφαιρεθεί (η εκδήλωση έχει ήδη διαγραφεί)."
                    else if (item.state == QueueState.DONE) "Η ειδοποίηση θα αφαιρεθεί (η εκδήλωση μένει στον server)."
                    else "Η εικόνα και τα στοιχεία δεν έχουν ανέβει και θα χαθούν οριστικά."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { Graph.queue.remove(item.id) }
                    toDelete = null
                }) { Text("Αφαίρεση") }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Άκυρο") } },
        )
    }
}

private data class StatusStyle(val label: String, val icon: ImageVector, val color: Color)

@Composable
private fun statusStyle(state: QueueState): StatusStyle = when (state) {
    QueueState.PENDING -> StatusStyle("Σε αναμονή για internet", Icons.Outlined.HourglassTop, MaterialTheme.colorScheme.onSurfaceVariant)
    QueueState.PROCESSING -> StatusStyle("Επεξεργασία & ανέβασμα…", Icons.Outlined.CloudUpload, MaterialTheme.colorScheme.secondary)
    QueueState.RETRYING -> StatusStyle("Θα ξαναδοκιμάσει αυτόματα", Icons.Outlined.HourglassTop, MaterialTheme.colorScheme.secondary)
    QueueState.NEEDS_REVIEW -> StatusStyle("Θέλει έλεγχο", Icons.Outlined.WarningAmber, MaterialTheme.colorScheme.secondary)
    QueueState.FAILED -> StatusStyle("Απέτυχε", Icons.Outlined.ErrorOutline, MaterialTheme.colorScheme.error)
    QueueState.DONE -> StatusStyle("Ανέβηκε", Icons.Outlined.CheckCircle, SuccessGreen)
}

@Composable
private fun QueueCard(
    item: QueueItem,
    onClick: () -> Unit,
    onRetry: () -> Unit,
    onReview: () -> Unit,
    onDelete: () -> Unit,
) {
    val isDeletion = item.kind == QueueKind.DELETE
    val style = if (isDeletion) {
        StatusStyle("Διαγράφηκε", Icons.Outlined.Delete, MaterialTheme.colorScheme.error)
    } else {
        statusStyle(item.state)
    }
    val thumb = Graph.queue.thumbFile(item.id)
    val title = item.fields?.title
        ?: if (item.kind == QueueKind.SHARE) "Κοινοποιημένη αφίσα" else "Εκδήλωση"
    val eventDate = item.fields?.date?.let { runCatching { LocalDate.parse(it).fullGreek() }.getOrNull() }
    val created = Instant.ofEpochMilli(item.createdAt).atZone(ZoneId.systemDefault()).format(timeFormat)

    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (thumb.exists()) {
                    AsyncImage(
                        model = Uri.fromFile(thumb),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        when {
                            isDeletion -> Icons.Outlined.Delete
                            item.hasImage -> Icons.Outlined.Image
                            else -> Icons.Outlined.EditNote
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                eventDate?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (item.more.isNotEmpty()) {
                    Text(
                        "και ${shortDates(item.more.map { it.fields.date })}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                    Icon(style.icon, contentDescription = null, tint = style.color, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        (if (item.isEdit) "Αλλαγή · " else "") + style.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = style.color,
                    )
                }
                item.error?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
                }
                Text(if (isDeletion) "Διαγραφή $created" else "Κοινοποιήθηκε $created", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (item.state == QueueState.FAILED || item.state == QueueState.RETRYING) {
                        TextButton(onClick = onRetry) { Text("Ξαναδοκίμασε") }
                    }
                    if (item.state == QueueState.FAILED || item.state == QueueState.NEEDS_REVIEW) {
                        TextButton(onClick = onReview) { Text("Συμπλήρωσε") }
                    }
                    if (!item.isActive) {
                        TextButton(onClick = onDelete) { Text("Αφαίρεση") }
                    }
                }
            }
        }
    }
}
