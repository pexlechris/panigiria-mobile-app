package dev.pexlechris.panigiria.ui.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Euro
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.automirrored.outlined.Notes
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import dev.pexlechris.panigiria.Graph
import dev.pexlechris.panigiria.data.ApiException
import dev.pexlechris.panigiria.data.Event
import dev.pexlechris.panigiria.data.ExtraImage
import dev.pexlechris.panigiria.ui.PrivacyLabel
import dev.pexlechris.panigiria.ui.PrivateEventPill
import dev.pexlechris.panigiria.ui.ScreenScaffold
import dev.pexlechris.panigiria.ui.ShareButton
import dev.pexlechris.panigiria.ui.fullGreek
import dev.pexlechris.panigiria.ui.shareLink
import dev.pexlechris.panigiria.ui.toast
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun EventDetailScreen(eventId: String, onBack: () -> Unit, onEdit: (String) -> Unit) {
    val state by Graph.events.state.collectAsStateWithLifecycle()
    val conn by Graph.settings.state.collectAsStateWithLifecycle()
    val event = state.events.firstOrNull { it.id == eventId }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var showPoster by remember { mutableStateOf(false) }
    var openExtraId by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    ScreenScaffold(
        title = "Εκδήλωση",
        onBack = onBack,
        actions = {
            if (event != null) {
                ShareButton(event, conn.baseUrl)
            }
            if (event != null && conn.canWrite) {
                IconButton(onClick = { onEdit(event.id) }) { Icon(Icons.Outlined.Edit, contentDescription = "Επεξεργασία") }
                IconButton(onClick = { confirmDelete = true }, enabled = !deleting) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Διαγραφή")
                }
            }
        },
    ) {
        if (event == null) {
            Text("Η εκδήλωση δεν βρέθηκε.", modifier = Modifier.padding(16.dp))
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (event.isPrivate) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PrivateEventPill()
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Φαίνεται μόνο με admin token",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                SelectionContainer {
                    Text(event.title.ifBlank { "Εκδήλωση" }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }

                DetailRow(Icons.Outlined.CalendarMonth, "Ημερομηνία", event.localDate?.fullGreek() ?: event.date)
                event.time?.let { DetailRow(Icons.Outlined.Schedule, "Ώρα", it) }
                event.location?.let { location ->
                    DetailRow(Icons.Outlined.Place, "Τοποθεσία", location) {
                        TextButton(onClick = { openMaps(context, location) }) {
                            Icon(Icons.Outlined.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Χάρτης")
                        }
                    }
                }
                event.price?.let { DetailRow(Icons.Outlined.Euro, "Τιμή κράτησης", it) }
                event.artists?.let { DetailRow(Icons.Outlined.MusicNote, "Καλλιτέχνες", it) }
                event.phone?.let { phone ->
                    DetailRow(Icons.Outlined.Call, "Τηλέφωνο", phone) {
                        firstPhoneNumber(phone)?.let { number ->
                            TextButton(onClick = { dial(context, number) }) { Text("Κλήση") }
                        }
                    }
                }
                event.notes?.let { DetailRow(Icons.AutoMirrored.Outlined.Notes, "Σημειώσεις", it) }
                if (conn.canWrite) {
                    event.privateNotes?.let { DetailRow(Icons.Outlined.Lock, "Ιδιωτικές σημειώσεις", it) }
                }

                Spacer(Modifier.height(4.dp))
                if (event.image != null) {
                    HorizontalDivider()
                    InlinePoster(event, onClick = { showPoster = true })
                } else if (conn.canWrite) {
                    OutlinedButton(onClick = { onEdit(event.id) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Δεν υπάρχει αφίσα — πρόσθεσε μία")
                    }
                }
                // The server already hides private images from viewers; this also covers stale local data.
                val extras = event.extraImages.filter { conn.canWrite || !it.isPrivate }
                if (extras.isNotEmpty()) {
                    ExtraImagesGrid(event.id, extras, showPrivacy = conn.canWrite, onOpen = { openExtraId = it })
                }
                // The public link of a private event does not work, so it is not offered.
                if (!event.isPrivate) {
                    OutlinedButton(onClick = { shareLink(context, event, conn.baseUrl) }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Κοινοποίηση URL")
                    }
                }
            }
        }
    }

    if (showPoster && event?.image != null) {
        PosterDialog(model = Graph.api.imageUrl(event), onDismiss = { showPoster = false })
    }

    openExtraId?.let { imageId ->
        if (event != null) {
            PosterDialog(model = Graph.api.extraImageUrl(event.id, imageId), onDismiss = { openExtraId = null })
        }
    }

    if (confirmDelete && event != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Διαγραφή εκδήλωσης;") },
            text = { Text("Θα διαγραφούν οριστικά η εκδήλωση «${event.title}» και όλες οι εικόνες της από τον server.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    deleting = true
                    scope.launch {
                        try {
                            // Finish even if the user leaves the screen, so the deletion is always recorded.
                            withContext(NonCancellable) {
                                Graph.api.delete(event.id)
                                runCatching { Graph.queue.addDeleted(event) }
                                Graph.events.removeLocal(event.id)
                            }
                            toast("Διαγράφηκε")
                            onBack()
                        } catch (e: ApiException) {
                            toast("Αποτυχία διαγραφής: ${e.message}")
                        } finally {
                            deleting = false
                        }
                    }
                }) { Text("Διαγραφή") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Άκυρο") } },
        )
    }
}

/** Full-width poster with automatic height; tapping it opens the poster viewer. */
@Composable
private fun InlinePoster(event: Event, onClick: () -> Unit) {
    val url = remember(event) { runCatching { Graph.api.imageUrl(event) }.getOrNull() } ?: return
    var loading by remember(url) { mutableStateOf(true) }
    var failed by remember(url) { mutableStateOf(false) }

    Box(
        // Reserve some space only while there is no image to define the height.
        modifier = Modifier.fillMaxWidth().heightIn(min = if (loading || failed) 160.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) {
        AsyncImage(
            model = url,
            contentDescription = "Προβολή αφίσας",
            contentScale = ContentScale.FillWidth,
            onState = { state ->
                loading = state is AsyncImagePainter.State.Loading
                failed = state is AsyncImagePainter.State.Error
            },
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onClick),
        )
        if (loading) CircularProgressIndicator()
        if (failed) Text("Αποτυχία φόρτωσης εικόνας", color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Two images per row, never cropped (a QR code must stay whole); tapping one opens the viewer. */
@Composable
private fun ExtraImagesGrid(eventId: String, images: List<ExtraImage>, showPrivacy: Boolean, onOpen: (String) -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        images.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { image ->
                    val marked = showPrivacy && image.isPrivate
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        AsyncImage(
                            model = Graph.api.extraImageUrl(eventId, image.id),
                            contentDescription = "Προβολή εικόνας",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(shape)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .border(
                                    BorderStroke(
                                        if (marked) 2.dp else 1.dp,
                                        if (marked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
                                    ),
                                    shape,
                                )
                                .clickable { onOpen(image.id) },
                        )
                        if (showPrivacy) PrivacyLabel(image.isPrivate, Modifier.padding(top = 6.dp))
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DetailRow(
    icon: ImageVector,
    label: String,
    value: String,
    trailing: @Composable () -> Unit = {},
) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            SelectionContainer { Text(value, style = MaterialTheme.typography.bodyLarge) }
        }
        trailing()
    }
}

private fun firstPhoneNumber(text: String): String? =
    Regex("[+\\d][\\d \\-]{6,}").find(text)?.value?.filter { it.isDigit() || it == '+' }

private fun openMaps(context: Context, location: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(location)))
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/search/?api=1&query=" + Uri.encode(location)))
        )
    }
}

private fun dial(context: Context, number: String) {
    context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number")))
}
