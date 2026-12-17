package dev.pexlechris.panigiria.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.pexlechris.panigiria.Graph
import dev.pexlechris.panigiria.data.AnalyzeResult
import dev.pexlechris.panigiria.data.ApiException
import dev.pexlechris.panigiria.data.Event
import dev.pexlechris.panigiria.data.EventFields
import dev.pexlechris.panigiria.data.EventOccurrence
import dev.pexlechris.panigiria.data.ExtraImage
import dev.pexlechris.panigiria.queue.ImageUtil
import dev.pexlechris.panigiria.queue.QueueItem
import dev.pexlechris.panigiria.queue.QueueKind
import dev.pexlechris.panigiria.queue.QueueState
import dev.pexlechris.panigiria.queue.Uploads
import dev.pexlechris.panigiria.ui.MessageCard
import dev.pexlechris.panigiria.ui.PrivacyLabel
import dev.pexlechris.panigiria.ui.ScreenScaffold
import dev.pexlechris.panigiria.ui.fullGreek
import dev.pexlechris.panigiria.ui.shortDates
import dev.pexlechris.panigiria.ui.toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

/** One extra image in the form. [path] is the local file of a new image, null when it is on the server. */
@Serializable
private data class ExtraDraft(val id: String, val isPrivate: Boolean, val path: String? = null)

private val extraDraftsSaver = Saver<List<ExtraDraft>, String>(
    save = { Graph.json.encodeToString(ListSerializer(ExtraDraft.serializer()), it) },
    restore = { Graph.json.decodeFromString(ListSerializer(ExtraDraft.serializer()), it) },
)

/**
 * The other dates of the poster, saved as separate events. [base] holds the main date's fields as they
 * were when [list] was made, to know which fields the user has edited since.
 */
@Serializable
private data class OtherDates(val base: EventFields, val list: List<EventOccurrence>)

private val otherDatesSaver = Saver<OtherDates, String>(
    save = { Graph.json.encodeToString(OtherDates.serializer(), it) },
    restore = { Graph.json.decodeFromString(OtherDates.serializer(), it) },
)

/** Images of the server copy (with the changes that wait in the queue) plus the ones not uploaded yet. */
private fun initialExtras(serverEvent: Event?, queueItem: QueueItem?): List<ExtraDraft> {
    val onServer = serverEvent?.extraImages.orEmpty()
        .filterNot { queueItem != null && it.id in queueItem.removedExtras }
        .map { ExtraDraft(it.id, queueItem?.extraPrivacy?.get(it.id) ?: it.isPrivate) }
    val waiting = queueItem?.newExtras.orEmpty()
        .filterNot { extra -> onServer.any { it.id == extra.id } }
        .map { extra ->
            val webp = Graph.queue.extraWebpFile(queueItem!!.id, extra.id)
            val file = if (webp.exists()) webp else Graph.queue.extraSrcFile(queueItem.id, extra.id)
            ExtraDraft(extra.id, extra.isPrivate, file.path)
        }
    return onServer + waiting
}

/**
 * Add / edit form. Three modes:
 *  - new event (no ids)
 *  - edit an existing event (eventId)
 *  - review a queued share whose AI result needs fixing (queueId)
 * Saving never talks to the server directly: it queues the change for the background worker.
 */
@Composable
fun EditEventScreen(eventId: String?, queueId: String?, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val existing: Event? = remember(eventId) { eventId?.let { Graph.events.find(it) } }
    val queueItem: QueueItem? = remember(queueId) { queueId?.let { Graph.queue.get(it) } }
    // The server copy also when reviewing a queued change of an existing event.
    val serverEvent: Event? = remember(eventId, queueId) { existing ?: queueItem?.let { Graph.events.find(it.eventId) } }
    val initial = existing?.toFields() ?: queueItem?.fields ?: EventFields()

    var title by rememberSaveable { mutableStateOf(initial.title.orEmpty()) }
    var date by rememberSaveable { mutableStateOf(initial.date.orEmpty()) }
    var time by rememberSaveable { mutableStateOf(initial.time.orEmpty()) }
    var location by rememberSaveable { mutableStateOf(initial.location.orEmpty()) }
    var price by rememberSaveable { mutableStateOf(initial.price.orEmpty()) }
    var artists by rememberSaveable { mutableStateOf(initial.artists.orEmpty()) }
    var phone by rememberSaveable { mutableStateOf(initial.phone.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(initial.notes.orEmpty()) }

    var isPrivate by rememberSaveable { mutableStateOf(queueItem?.isPrivate ?: serverEvent?.isPrivate ?: false) }
    var privateNotes by rememberSaveable { mutableStateOf(queueItem?.privateNotes ?: serverEvent?.privateNotes.orEmpty()) }
    var extras by rememberSaveable(stateSaver = extraDraftsSaver) { mutableStateOf(initialExtras(serverEvent, queueItem)) }
    var otherDates by rememberSaveable(stateSaver = otherDatesSaver) {
        mutableStateOf(OtherDates(initial, queueItem?.more.orEmpty()))
    }
    var addAsPrivate by rememberSaveable { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var openExtra by remember { mutableStateOf<Any?>(null) }

    var pickedFile by remember { mutableStateOf<File?>(null) }
    var removeImage by remember { mutableStateOf(false) }
    var analyzing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var showServerPoster by remember { mutableStateOf(false) }

    val queueImage: File? = remember(queueItem) {
        queueItem?.let { q -> listOf(Graph.queue.webpFile(q.id), Graph.queue.srcFile(q.id)).firstOrNull { it.exists() } }
    }
    val localImage: File? = pickedFile ?: queueImage.takeIf { !removeImage }
    val hasServerImage = existing?.image != null && !removeImage && pickedFile == null

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val file = File(context.cacheDir, "edit/${UUID.randomUUID()}.src")
                val ok = runCatching { withContext(Dispatchers.IO) { ImageUtil.copyUri(context, uri, file) } }.isSuccess
                if (ok) {
                    pickedFile = file
                    removeImage = false
                } else {
                    toast("Δεν ήταν δυνατή η ανάγνωση της εικόνας")
                }
            }
        }
    }

    val extrasPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        val asPrivate = addAsPrivate
        if (uris.isNotEmpty()) {
            importing = true
            scope.launch {
                try {
                    for (uri in uris) {
                        val id = UUID.randomUUID().toString()
                        val file = File(context.cacheDir, "edit/$id.src")
                        val ok = runCatching { withContext(Dispatchers.IO) { ImageUtil.copyUri(context, uri, file) } }.isSuccess
                        if (ok) extras = extras + ExtraDraft(id, asPrivate, file.path) else toast("Δεν ήταν δυνατή η ανάγνωση μιας εικόνας")
                    }
                } finally {
                    importing = false
                }
            }
        }
    }

    fun pickExtras(asPrivate: Boolean) {
        addAsPrivate = asPrivate
        extrasPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    fun applyAi(result: AnalyzeResult) {
        val f = result.fields
        // Editing one existing event never creates others.
        if (existing == null) {
            val known = otherDates.list
            otherDates = OtherDates(
                base = f,
                // Same id for a date that was already known: it may have been saved by an earlier attempt.
                list = result.more.map { more ->
                    known.firstOrNull { it.fields.date == more.date }?.copy(fields = more) ?: EventOccurrence(more)
                },
            )
        }
        f.title?.let { title = it }
        f.date?.let { date = it }
        f.time?.let { time = it }
        f.location?.let { location = it }
        f.price?.let { price = it }
        f.artists?.let { artists = it }
        f.phone?.let { phone = it }
        f.notes?.let { notes = it }
    }

    fun runAi(source: File) {
        analyzing = true
        scope.launch {
            try {
                val webp = if (source.name.endsWith(".webp")) {
                    source
                } else {
                    File(context.cacheDir, "edit/analyze.webp").also { out ->
                        withContext(Dispatchers.IO) { ImageUtil.compress(source, out, null) }
                    }
                }
                val result = Graph.api.analyze(webp)
                applyAi(result)
                toast(
                    if (existing != null && result.more.isNotEmpty()) {
                        "Έλεγξε τα στοιχεία. Η αφίσα έχει κι άλλες ημερομηνίες: ${shortDates(result.more.map { it.date })}"
                    } else {
                        "Τα στοιχεία συμπληρώθηκαν — έλεγξέ τα"
                    }
                )
            } catch (e: ApiException) {
                toast("AI: ${e.message}")
            } catch (e: Exception) {
                toast("Σφάλμα: ${e.message}")
            } finally {
                analyzing = false
            }
        }
    }

    fun save() {
        val parsedDate = runCatching { LocalDate.parse(date) }.getOrNull()
        if (parsedDate == null) {
            toast("Διάλεξε ημερομηνία")
            return
        }
        val fields = EventFields(
            title = title.trim().ifBlank { null },
            date = parsedDate.toString(),
            time = time.trim().ifBlank { null },
            location = location.trim().ifBlank { null },
            price = price.trim().ifBlank { null },
            artists = artists.trim().ifBlank { null },
            phone = phone.trim().ifBlank { null },
            notes = notes.trim().ifBlank { null },
        )
        val more = otherDates.list
            .filter { it.fields.date != fields.date }
            .map { it.copy(fields = it.fields.withEdits(otherDates.base, fields)) }
        // Only the differences are sent, so a change never undoes something it does not know about.
        val notesText = privateNotes.trim()
        val knownNotes = serverEvent?.privateNotes.orEmpty()
        val notesChange = notesText.takeIf { it != knownNotes || (serverEvent == null && queueItem?.privateNotes != null) }
        // "Private" is always sent, even if unchanged: an earlier queued change that set it may still
        // be waiting or have failed, and the event must not become public because of that.
        val privateChange = isPrivate.takeIf { it || serverEvent?.isPrivate == true || queueItem?.isPrivate != null }
        val drafts = extras
        val serverExtras = serverEvent?.extraImages.orEmpty()
        val newExtras = drafts.filter { it.path != null }.map { ExtraImage(it.id, it.isPrivate) }
        val removedExtras = (queueItem?.removedExtras.orEmpty() +
            serverExtras.map { it.id }.filter { id -> drafts.none { it.id == id } }).distinct()
        val changedPrivacy = drafts
            .filter { d -> d.path == null && serverExtras.any { it.id == d.id && it.isPrivate != d.isPrivate } }
            .associate { it.id to it.isPrivate }
        val extraPrivacy = queueItem?.extraPrivacy.orEmpty().filterKeys { id -> drafts.none { it.id == id } } + changedPrivacy

        saving = true
        scope.launch {
            try {
                val picked = pickedFile
                if (queueItem != null) {
                    val qid = queueItem.id
                    val hasImage = withContext(Dispatchers.IO) {
                        when {
                            picked != null -> {
                                Graph.queue.webpFile(qid).delete()
                                Graph.queue.thumbFile(qid).delete()
                                moveFile(picked, Graph.queue.srcFile(qid))
                                true
                            }
                            removeImage -> {
                                Graph.queue.webpFile(qid).delete()
                                Graph.queue.srcFile(qid).delete()
                                false
                            }
                            else -> queueItem.hasImage
                        }
                    }
                    withContext(Dispatchers.IO) {
                        queueItem.newExtras.filter { old -> newExtras.none { it.id == old.id } }.forEach {
                            Graph.queue.extraSrcFile(qid, it.id).delete()
                            Graph.queue.extraWebpFile(qid, it.id).delete()
                        }
                        moveExtras(drafts, qid)
                    }
                    Graph.queue.update(qid) {
                        it.copy(
                            fields = fields,
                            more = more,
                            imageUploaded = it.imageUploaded && picked == null,
                            kind = QueueKind.MANUAL,
                            state = QueueState.PENDING,
                            error = null,
                            attempts = 0,
                            hasImage = hasImage,
                            isPrivate = privateChange,
                            privateNotes = notesChange,
                            newExtras = newExtras,
                            removedExtras = removedExtras,
                            extraPrivacy = extraPrivacy,
                        )
                    }
                    Uploads.enqueue(context, qid)
                } else {
                    val qid = UUID.randomUUID().toString()
                    val newEventId = existing?.id ?: UUID.randomUUID().toString()
                    if (picked != null) withContext(Dispatchers.IO) { moveFile(picked, Graph.queue.srcFile(qid)) }
                    withContext(Dispatchers.IO) { moveExtras(drafts, qid) }
                    Graph.queue.add(
                        QueueItem(
                            id = qid,
                            eventId = newEventId,
                            kind = QueueKind.MANUAL,
                            fields = fields,
                            more = more,
                            hasImage = picked != null,
                            removeImage = removeImage && picked == null,
                            isEdit = existing != null,
                            isPrivate = privateChange,
                            privateNotes = notesChange,
                            newExtras = newExtras,
                            removedExtras = removedExtras,
                            extraPrivacy = extraPrivacy,
                        )
                    )
                    Uploads.enqueue(context, qid)

                    // Show the change immediately; the worker replaces it with the server's copy.
                    val base = existing ?: Event(id = newEventId, date = fields.date!!)
                    Graph.events.upsertLocal(
                        base.copy(
                            title = fields.title ?: base.title,
                            date = fields.date!!,
                            time = fields.time,
                            location = fields.location,
                            price = fields.price,
                            artists = fields.artists,
                            phone = fields.phone,
                            notes = fields.notes,
                            isPrivate = isPrivate,
                            privateNotes = notesText.ifBlank { null },
                            // New extra images appear once they are uploaded.
                            extraImages = drafts.filter { it.path == null }.map { ExtraImage(it.id, it.isPrivate) },
                            image = if (removeImage && picked == null) null else base.image,
                        )
                    )
                }
                toast("Αποθηκεύτηκε — ανεβαίνει στο παρασκήνιο")
                onDone()
            } catch (e: Exception) {
                toast("Αποτυχία: ${e.message}")
            } finally {
                saving = false
            }
        }
    }

    val screenTitle = when {
        queueItem != null -> "Έλεγχος στοιχείων"
        existing != null -> "Επεξεργασία"
        else -> "Νέα εκδήλωση"
    }

    ScreenScaffold(
        title = screenTitle,
        onBack = onDone,
        actions = {
            TextButton(onClick = { save() }, enabled = !saving && !analyzing && !importing) { Text("Αποθήκευση") }
        },
    ) {
        if (eventId != null && existing == null) {
            Text("Η εκδήλωση δεν βρέθηκε.", modifier = Modifier.padding(16.dp))
            return@ScreenScaffold
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            queueItem?.error?.let { MessageCard(it, isError = true) }

            // ----- Privacy of the whole event -----
            PrivateEventSwitch(isPrivate, onChange = { isPrivate = it })

            // ----- Poster -----
            Text("Αφίσα", style = MaterialTheme.typography.titleSmall)
            if (localImage != null) {
                AsyncImage(
                    model = Uri.fromFile(localImage),
                    contentDescription = "Αφίσα",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
            } else if (hasServerImage) {
                OutlinedButton(onClick = { showServerPoster = true }) {
                    Icon(Icons.Outlined.Image, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Υπάρχει αφίσα — προβολή")
                }
            } else {
                Text("Χωρίς αφίσα", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }) { Text(if (localImage != null || hasServerImage) "Αλλαγή" else "Επιλογή εικόνας") }
                if (localImage != null || hasServerImage) {
                    TextButton(onClick = {
                        pickedFile = null
                        removeImage = true
                    }) { Text("Αφαίρεση") }
                }
            }
            if (localImage != null) {
                Button(onClick = { runAi(localImage) }, enabled = !analyzing, modifier = Modifier.fillMaxWidth()) {
                    if (analyzing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (analyzing) "Ανάλυση…" else "Συμπλήρωση με AI από την εικόνα")
                }
            }

            // ----- Fields -----
            Field("Τίτλος", title, { title = it })

            Text("Ημερομηνία & ώρα", style = MaterialTheme.typography.titleSmall)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(
                    onClick = {
                        val d = runCatching { LocalDate.parse(date) }.getOrNull() ?: LocalDate.now()
                        DatePickerDialog(context, { _, y, m, day ->
                            date = LocalDate.of(y, m + 1, day).toString()
                        }, d.year, d.monthValue - 1, d.dayOfMonth).show()
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Outlined.CalendarMonth, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(runCatching { LocalDate.parse(date).fullGreek() }.getOrDefault("Επιλογή ημερομηνίας"))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    val t = runCatching { LocalTime.parse(time) }.getOrNull() ?: LocalTime.of(21, 0)
                    TimePickerDialog(context, { _, h, min ->
                        time = "%02d:%02d".format(h, min)
                    }, t.hour, t.minute, true).show()
                }) {
                    Icon(Icons.Outlined.Schedule, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(time.ifBlank { "Ώρα (προαιρετικά)" })
                }
                if (time.isNotBlank()) {
                    IconButton(onClick = { time = "" }) { Icon(Icons.Outlined.Close, contentDescription = "Καθαρισμός ώρας") }
                }
            }

            if (otherDates.list.isNotEmpty()) {
                Text("Άλλες ημερομηνίες της αφίσας", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Θα αποθηκευτούν ως ξεχωριστές εκδηλώσεις, με την ίδια αφίσα και τα ίδια στοιχεία.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                otherDates.list.forEach { other ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        Text(
                            runCatching { LocalDate.parse(other.fields.date.orEmpty()).fullGreek() }.getOrDefault(""),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = {
                            otherDates = otherDates.copy(list = otherDates.list.filterNot { it.eventId == other.eventId })
                        }) { Icon(Icons.Outlined.Close, contentDescription = "Αφαίρεση ημερομηνίας") }
                    }
                }
            }

            Field("Τοποθεσία", location, { location = it })
            Field("Τιμή κράτησης", price, { price = it })
            Field("Καλλιτέχνες", artists, { artists = it })
            Field("Τηλέφωνο κρατήσεων", phone, { phone = it }, keyboardType = KeyboardType.Phone)
            Field("Σημειώσεις", notes, { notes = it }, singleLine = false)

            // ----- Private notes -----
            Field("Ιδιωτικές σημειώσεις", privateNotes, { privateNotes = it }, singleLine = false, isPrivate = true)

            // ----- Extra images -----
            Text("Επιπλέον εικόνες", style = MaterialTheme.typography.titleSmall)
            Text(
                "Οι δημόσιες φαίνονται σε όλους. Οι ιδιωτικές (π.χ. ένα QR code) φαίνονται μόνο με admin token.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            extras.forEach { draft ->
                val model: Any = draft.path?.let { Uri.fromFile(File(it)) }
                    ?: Graph.api.extraImageUrl(serverEvent?.id.orEmpty(), draft.id)
                ExtraImageRow(
                    model = model,
                    isPrivate = draft.isPrivate,
                    onOpen = { openExtra = model },
                    onPrivateChange = { value -> extras = extras.map { if (it.id == draft.id) it.copy(isPrivate = value) else it } },
                    onRemove = { extras = extras.filterNot { it.id == draft.id } },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(onClick = { pickExtras(false) }, enabled = !importing) {
                    Icon(Icons.Outlined.Public, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("+ Δημόσια")
                }
                FilledTonalButton(onClick = { pickExtras(true) }, enabled = !importing) {
                    Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("+ Ιδιωτική")
                }
            }

            Button(onClick = { save() }, enabled = !saving && !analyzing && !importing, modifier = Modifier.fillMaxWidth()) {
                Text("Αποθήκευση")
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    openExtra?.let { model -> PosterDialog(model = model, onDismiss = { openExtra = null }) }

    if (showServerPoster && existing?.image != null) {
        PosterDialog(model = Graph.api.imageUrl(existing), onDismiss = { showServerPoster = false })
    }
}

@Composable
private fun PrivateEventSwitch(isPrivate: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (isPrivate) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer)
            .toggleable(value = isPrivate, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Icon(if (isPrivate) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, contentDescription = null)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Ιδιωτική εκδήλωση", style = MaterialTheme.typography.titleSmall)
            Text(
                if (isPrivate) "Όλη η εκδήλωση φαίνεται μόνο με admin token" else "Τη βλέπουν όλοι όσοι έχουν πρόσβαση",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Spacer(Modifier.width(12.dp))
        // The whole row is the touch target.
        Switch(checked = isPrivate, onCheckedChange = null)
    }
}

@Composable
private fun ExtraImageRow(
    model: Any,
    isPrivate: Boolean,
    onOpen: () -> Unit,
    onPrivateChange: (Boolean) -> Unit,
    onRemove: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        AsyncImage(
            model = model,
            contentDescription = "Προβολή εικόνας",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(onClick = onOpen),
        )
        Spacer(Modifier.width(12.dp))
        PrivacyLabel(isPrivate, Modifier.weight(1f))
        Switch(checked = isPrivate, onCheckedChange = onPrivateChange)
        IconButton(onClick = onRemove) { Icon(Icons.Outlined.Delete, contentDescription = "Αφαίρεση εικόνας") }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    isPrivate: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        leadingIcon = if (isPrivate) ({ Icon(Icons.Outlined.Lock, contentDescription = null) }) else null,
        supportingText = if (isPrivate) ({ Text("Φαίνονται μόνο με admin token") }) else null,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            capitalization = if (keyboardType == KeyboardType.Text) KeyboardCapitalization.Sentences else KeyboardCapitalization.None,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Moves newly picked extra images next to the queue item; the ones already there stay as they are. */
private fun moveExtras(drafts: List<ExtraDraft>, queueId: String) {
    drafts.forEach { draft ->
        val from = File(draft.path ?: return@forEach)
        val target = Graph.queue.extraSrcFile(queueId, draft.id)
        if (from != target && from != Graph.queue.extraWebpFile(queueId, draft.id)) moveFile(from, target)
    }
}

private fun moveFile(from: File, to: File) {
    to.parentFile?.mkdirs()
    if (!from.renameTo(to)) {
        from.copyTo(to, overwrite = true)
        from.delete()
    }
}
