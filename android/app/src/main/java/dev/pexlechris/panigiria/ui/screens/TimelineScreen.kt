package dev.pexlechris.panigiria.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import dev.pexlechris.panigiria.Graph
import dev.pexlechris.panigiria.data.Event
import dev.pexlechris.panigiria.data.eventOrder
import dev.pexlechris.panigiria.queue.ImageImport
import dev.pexlechris.panigiria.ui.MessageCard
import dev.pexlechris.panigiria.ui.PrivateEventPill
import dev.pexlechris.panigiria.ui.ScreenScaffold
import dev.pexlechris.panigiria.ui.ShareButton
import dev.pexlechris.panigiria.ui.greekTitle
import dev.pexlechris.panigiria.ui.monthShort
import dev.pexlechris.panigiria.ui.upperNoAccents
import dev.pexlechris.panigiria.ui.weekdayShort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth

/** Same tabs and labels as the web viewer. */
private enum class TimelineTab(val label: String) {
    UPCOMING("Προσεχώς"),
    PAST("Περασμένα"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimelineScreen(
    onOpenEvent: (String) -> Unit,
    onAdd: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    val state by Graph.events.state.collectAsStateWithLifecycle()
    val conn by Graph.settings.state.collectAsStateWithLifecycle()
    val queue by Graph.queue.items.collectAsStateWithLifecycle()

    val today = LocalDate.now()
    var tab by rememberSaveable { mutableStateOf(TimelineTab.UPCOMING) }
    val groups = remember(state.events, today, tab) {
        val isPastTab = tab == TimelineTab.PAST
        state.events
            .filter { e -> e.localDate?.let { it.isBefore(today) == isPastTab } == true }
            // Past events: most recent first.
            .sortedWith(if (isPastTab) eventOrder.reversed() else eventOrder)
            .groupBy { YearMonth.from(it.localDate!!) }
    }
    // Older years are needed only here. App scope: leaving the tab must not cancel the download.
    LaunchedEffect(tab) {
        if (tab == TimelineTab.PAST) Graph.appScope.launch { Graph.events.loadPast() }
    }
    // Each tab keeps its own scroll position.
    val upcomingListState = rememberLazyListState()
    val pastListState = rememberLazyListState()
    val inProgress = queue.count { it.isActive }
    var posterUrl by rememberSaveable { mutableStateOf<String?>(null) }

    // Third way to add events: pick images in-app, then handled exactly like "Share -> Πανηγύρια".
    val context = LocalContext.current
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(20)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        val appContext = context.applicationContext
        // App scope: the copy must finish even if the screen goes away. Main thread, as in the share flow (Toast).
        Graph.appScope.launch(Dispatchers.Main) {
            val queued = ImageImport.queueImages(appContext, uris)
            Toast.makeText(appContext, ImageImport.resultMessage(queued), Toast.LENGTH_SHORT).show()
        }
    }

    ScreenScaffold(
        title = conn.siteName?.takeIf { it.isNotBlank() } ?: "Χρονολόγιο",
        actions = {
            if (conn.isConfigured && conn.canWrite) {
                FilledTonalIconButton(
                    onClick = { imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                ) { Icon(Icons.Outlined.AddPhotoAlternate, contentDescription = "Νέα εκδήλωση από εικόνα") }
                FilledTonalIconButton(onClick = onAdd) { Icon(Icons.Outlined.Add, contentDescription = "Νέα εκδήλωση") }
            }
        },
    ) {
        PullToRefreshBox(
            isRefreshing = state.loading,
            onRefresh = { Graph.appScope.launch { Graph.events.refresh(includePast = tab == TimelineTab.PAST) } },
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(Modifier.fillMaxSize()) {
                if (conn.isConfigured) TimelineTabs(selected = tab, onSelect = { tab = it })
                LazyColumn(
                    state = if (tab == TimelineTab.PAST) pastListState else upcomingListState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!conn.isConfigured) {
                        item {
                            MessageCard("Δεν έχει ρυθμιστεί σύνδεση. Πήγαινε στο Προφίλ και βάλε τη διεύθυνση του server και το token.")
                            TextButton(onClick = onOpenProfile) { Text("Άνοιγμα Προφίλ") }
                        }
                    }
                    state.error?.let { error ->
                        item { MessageCard("Δεν έγινε ανανέωση: $error\nΕμφανίζονται τα αποθηκευμένα δεδομένα.", isError = true) }
                    }
                    if (inProgress > 0) {
                        item { UploadBanner(inProgress, onOpenQueue) }
                    }
                    if (conn.isConfigured && groups.isEmpty() && !state.loading) {
                        item {
                            Text(
                                if (tab == TimelineTab.PAST) {
                                    "Δεν υπάρχουν περασμένες εκδηλώσεις."
                                } else {
                                    "Δεν υπάρχουν προσεχείς εκδηλώσεις.\nΚοινοποίησε μια αφίσα στην εφαρμογή, διάλεξε εικόνα ή πάτα +."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 32.dp),
                            )
                        }
                    }
                    groups.forEach { (month, events) ->
                        item(key = "month-$month") {
                            Text(
                                month.greekTitle(),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 12.dp, start = 4.dp),
                            )
                        }
                        items(events, key = { it.id }) { event ->
                            EventCard(
                                event = event,
                                today = today,
                                baseUrl = conn.baseUrl,
                                onClick = { onOpenEvent(event.id) },
                                onOpenPoster = { posterUrl = it },
                            )
                        }
                    }
                }
            }
        }
    }

    posterUrl?.let { url -> PosterDialog(model = url, onDismiss = { posterUrl = null }) }
}

@Composable
private fun TimelineTabs(selected: TimelineTab, onSelect: (TimelineTab) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TimelineTab.entries.forEach { tab ->
            val isSelected = tab == selected
            FilterChip(
                selected = isSelected,
                onClick = { onSelect(tab) },
                label = { Text(tab.label, fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal) },
                shape = RoundedCornerShape(50),
                colors = FilterChipDefaults.filterChipColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    labelColor = MaterialTheme.colorScheme.onSurface,
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.primary,
                ),
                border = BorderStroke(
                    1.dp,
                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
            )
        }
    }
}

@Composable
private fun UploadBanner(count: Int, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.CloudUpload, contentDescription = null)
            Spacer(Modifier.width(12.dp))
            Text(
                if (count == 1) "1 εκδήλωση ανεβαίνει στο παρασκήνιο" else "$count εκδηλώσεις ανεβαίνουν στο παρασκήνιο",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
fun EventCard(
    event: Event,
    today: LocalDate,
    baseUrl: String,
    onClick: () -> Unit,
    onOpenPoster: (String) -> Unit,
) {
    val date = event.localDate
    val isToday = date == today
    val isTomorrow = date == today.plusDays(1)

    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(
            if (isToday) 2.dp else 1.dp,
            if (isToday) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(56.dp)) {
                if (date != null) DateBadge(date)
                Spacer(Modifier.height(4.dp))
                ShareButton(event, baseUrl, buttonSize = 36.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                if (isToday || isTomorrow || event.isPrivate) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (isToday || isTomorrow) {
                            Text(
                                if (isToday) "ΣΗΜΕΡΑ" else "ΑΥΡΙΟ",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondary,
                                modifier = Modifier
                                    .background(MaterialTheme.colorScheme.secondary, RoundedCornerShape(50))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                        if (event.isPrivate) PrivateEventPill()
                    }
                    Spacer(Modifier.height(4.dp))
                }
                Text(
                    event.title.ifBlank { "Εκδήλωση" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                event.time?.let { MetaLine(Icons.Outlined.Schedule, it) }
                event.location?.let { MetaLine(Icons.Outlined.Place, it) }
                event.price?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.padding(top = 4.dp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (event.image != null) PosterThumb(event, onOpenPoster, Modifier.align(Alignment.CenterVertically))
        }
    }
}

private val THUMB_MAX_WIDTH = 50.dp
private val THUMB_MAX_HEIGHT = 150.dp

/** Poster thumbnail: as large as fits in the box, keeping its proportions (no stretching or cropping). */
@Composable
private fun PosterThumb(event: Event, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val url = remember(event) { runCatching { Graph.api.imageUrl(event) }.getOrNull() } ?: return
    // Width / height. Starts as a typical portrait poster, so the card barely moves once the image loads.
    var ratio by rememberSaveable(url) { mutableFloatStateOf(0.707f) }
    var failed by remember(url) { mutableStateOf(false) }
    if (failed) return

    val height = min(THUMB_MAX_WIDTH / ratio, THUMB_MAX_HEIGHT)
    Spacer(Modifier.width(12.dp))
    AsyncImage(
        model = url,
        contentDescription = "Προβολή αφίσας",
        contentScale = ContentScale.Fit,
        onSuccess = { state ->
            val image = state.result.image
            if (image.width > 0 && image.height > 0) ratio = image.width.toFloat() / image.height
        },
        onError = { failed = true },
        modifier = modifier
            .size(width = height * ratio, height = height)
            .clip(RoundedCornerShape(6.dp))
            .clickable { onOpen(url) },
    )
}

@Composable
private fun MetaLine(icon: ImageVector, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 2.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(5.dp))
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DateBadge(date: LocalDate) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(56.dp)
            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp))
            .padding(vertical = 6.dp),
    ) {
        Text(date.weekdayShort().upperNoAccents(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
        Text(date.dayOfMonth.toString(), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Text(date.monthShort().upperNoAccents(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
    }
}
