package com.dadailer.messenger.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.dadailer.messenger.data.MessengerRepository
import com.dadailer.messenger.model.*
import com.google.firebase.firestore.DocumentSnapshot
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun ChatInfoDialog(name: String, person: UserProfile?, chat: Chat, uid: String,
                            chats: List<Chat>, close: () -> Unit, openSection: (String) -> Unit,
                            openMembers: () -> Unit, blockLabel: String? = null, onBlock: () -> Unit = {}, openGroupSettings: () -> Unit = {}) {
    AlertDialog(onDismissRequest = close, title = { Text(if (chat.title.isNotBlank()) tr("О группе") else tr("Профиль")) },
        text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(name, 88, if (chat.isGroup) chat.groupAvatar else person?.avatar)
                Spacer(Modifier.height(8.dp)); Text(name, style = MaterialTheme.typography.titleLarge)
                person?.let { Text("@${it.username}"); if (it.bio.isNotBlank()) Text(it.bio, Modifier.padding(vertical = 8.dp)) }
                if (chat.isGroup && chat.groupBio.isNotBlank()) Text(chat.groupBio, Modifier.padding(vertical = 8.dp))
            }
            HorizontalDivider(Modifier.padding(vertical = 10.dp))
            listOf("Поиск", "Фотографии", "Голосовые", "Видео", "Файлы", "Ссылки").forEach { section ->
                TextButton(onClick = { openSection(section) }, modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth()) { Text(tr(section), Modifier.weight(1f)); Text("›") }
                }
            }
            if (chat.isGroup) {
                Text(tr("Ваша роль: {0}" , tr(chat.role(uid))))
                TextButton(onClick = openMembers) { Text(tr("Участники ({0})" , chat.participants.size)) }
                if (chat.isAdmin(uid)) TextButton(onClick = openGroupSettings) { Text(tr("Управление группой")) }
            }
            if (person != null) {
                val groups = commonGroups(chats, uid, person.uid)
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Text(tr("Общие группы ({0})" , groups.size), fontWeight = FontWeight.Bold)
                if (groups.isEmpty()) Text(tr("Нет общих групп"))
                groups.forEach { Text(it.title, Modifier.padding(vertical = 5.dp)) }
                if (blockLabel != null) TextButton(onClick = onBlock) { Text(blockLabel, color = MaterialTheme.colorScheme.error) }
            }
        } }, confirmButton = { TextButton(onClick = close) { Text(tr("Закрыть")) } })
}

private data class HistoryPage(val messages: List<Message>, val cursor: DocumentSnapshot?, val end: Boolean, val error: String?)

private suspend fun loadPage(repository: MessengerRepository, chatId: String, cursor: DocumentSnapshot?, clearedAt: Long): HistoryPage =
    suspendCancellableCoroutine { continuation ->
        repository.historyPage(chatId, cursor, clearedAt) { messages, next, end, error ->
            if (continuation.isActive) continuation.resume(HistoryPage(messages, next, end, error))
        }
    }

@Composable
internal fun ChatHistoryDialog(repository: MessengerRepository, chatId: String, initialSection: String,
                               hiddenIds: Set<String>, users: List<UserProfile>, uid: String, clearedAt: Long,
                               close: () -> Unit, openPhoto: (PhotoSelection) -> Unit,
                               openMessage: (Message) -> Unit, openAttachment: (Message) -> Unit, canJump: (Message) -> Boolean, jump: (Message) -> Unit) {
    var section by remember { mutableStateOf(initialSection) }
    var input by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var request by remember { mutableIntStateOf(0) }
    var results by remember(section, query, hiddenIds, clearedAt) { mutableStateOf<List<Message>>(emptyList()) }
    var cursor by remember(section, query, hiddenIds, clearedAt) { mutableStateOf<DocumentSnapshot?>(null) }
    var end by remember(section, query, hiddenIds, clearedAt) { mutableStateOf(false) }
    var scanned by remember(section, query, hiddenIds, clearedAt) { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val audio = remember { ChatAudio(context.applicationContext) }
    var active by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableIntStateOf(0) }
    var duration by remember { mutableIntStateOf(0) }
    fun author(id: String) = if (id == uid) tr("Вы") else users.firstOrNull { it.uid == id }?.displayName ?: tr("Участник")
    fun stopAudio() { audio.stopPlaying(); active = null; playing = false; position = 0; duration = 0 }
    fun play(message: Message) {
        try {
            if (active == message.id) {
                if (playing) audio.pause() else audio.resume()
                playing = !playing
            } else {
                val bytes = message.media ?: return
                stopAudio(); active = message.id; playing = true
                audio.play(bytes, { stopAudio() }, { stopAudio(); error = tr("Не удалось воспроизвести запись") })
                duration = audio.durationMs()
            }
        } catch (_: Exception) { stopAudio(); error = tr("Не удалось воспроизвести запись") }
    }
    DisposableEffect(Unit) {
        val activity = findActivity(context)
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) stopAudio()
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer); audio.close() }
    }
    LaunchedEffect(active, playing) { while (active != null && playing) { position = audio.positionMs(); delay(150) } }
    LaunchedEffect(section, query, request, hiddenIds, clearedAt) {
        stopAudio(); loading = true; error = null
        // Ищем до 20 совпадений или до конца истории. В памяти только найденные сообщения.
        var found = 0
        try {
            while (!end && found < 20) {
                val page = loadPage(repository, chatId, cursor, clearedAt)
                if (page.error != null) { error = page.error; break }
                scanned += page.messages.size
                val matching = page.messages.filter { it.id !in hiddenIds && (clearedAt == 0L || it.createdAt > clearedAt) && historyMatches(it, section, query, author(it.senderId)) }
                results = (results + matching).distinctBy { it.id }
                found += matching.size
                cursor = page.cursor ?: cursor
                end = page.end || page.cursor == null
            }
        } finally { loading = false }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = close) { Text(tr("Назад")) }
                    Text(tr("История чата"), style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("Поиск", "Фотографии", "Голосовые", "Видео", "Файлы", "Ссылки").forEach { tab ->
                        FilterChip(selected = section == tab, onClick = { section = tab; input = ""; query = "" }, label = { Text(tr(tab)) })
                    }
                }
                if (section == "Поиск" || section == "Ссылки") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(input, { input = it }, label = { Text(tr("Текст или имя")) }, singleLine = true, modifier = Modifier.weight(1f))
                        TextButton(onClick = { query = input.trim() }) { Text(tr("Найти")) }
                    }
                }
                Text(tr("Найдено: {0} · просмотрено: {1}" , results.size, scanned) + if (end) tr(" · вся история") else "", style = MaterialTheme.typography.bodySmall)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(tr(it), color = MaterialTheme.colorScheme.error) }
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (results.isEmpty() && !loading) item { Text(if (end) tr("Ничего не найдено") else tr("Нет результатов в загруженной части")) }
                    if (section == "Фотографии") {
                        items(results.chunked(3), key = { it.first().id }) { group ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                group.forEach { photo ->
                                    val bytes = photo.media
                                    if (bytes != null) PhotoView(bytes, Modifier.weight(1f).aspectRatio(1f).clickable {
                                        stopAudio(); openPhoto(PhotoSelection(results, photo.id))
                                    }, 512, ContentScale.Crop)
                                }
                                repeat(3 - group.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    } else items(results, key = { it.id }) { message ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(10.dp)) {
                                Text("${author(message.senderId)} · ${SimpleDateFormat("dd.MM.yy HH:mm", Locale.getDefault()).format(Date(message.createdAt))}", style = MaterialTheme.typography.labelMedium)
                                when (message.kind) {
                                    "photo" -> message.media?.let { bytes ->
                                        PhotoView(bytes, Modifier.fillMaxWidth().height(170.dp).clickable {
                                            stopAudio(); openPhoto(PhotoSelection(results.filter { it.kind == "photo" && it.media != null }, message.id))
                                        }, 512, ContentScale.Fit)
                                    }
                                    "voice" -> {
                                        val bytes = message.media
                                        val total by produceState<Long?>(null, message.id) {
                                            value = if (bytes == null) null else withContext(Dispatchers.IO) { runCatching { voiceDuration(context.applicationContext, bytes) }.getOrNull() }
                                        }
                                        val selected = active == message.id
                                        VoiceControls(message.id, selected, selected && playing, if (selected) position else 0,
                                            if (selected) duration else total?.toInt() ?: 0, bytes != null, { play(message) },
                                            { if (selected) runCatching { audio.seek(it); position = it } }, { stopAudio(); openMessage(message) })
                                    }
                                    "file", "video", "circle" -> message.attachment?.let { info ->
                                        AttachmentSummary(message.kind, info)
                                        TextButton(onClick = { stopAudio(); openAttachment(message) }, enabled = !message.pending) { Text(tr("Открыть")) }
                                    }
                                    else -> {
                                        Text(message.text)
                                        messageLinks(message.text).forEach { link ->
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(link, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                                                TextButton(onClick = {
                                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }
                                                        .onFailure { error = tr("Не удалось открыть ссылку") }
                                                }) { Text(tr("Открыть")) }
                                                TextButton(onClick = { clipboard.setText(AnnotatedString(link)) }) { Text(tr("Копировать")) }
                                            }
                                        }
                                    }
                                }
                                Row {
                                    TextButton(onClick = { stopAudio(); openMessage(message) }) { Text(tr("Действия")) }
                                    if (canJump(message)) TextButton(onClick = { stopAudio(); jump(message) }) { Text(tr("В чате")) }
                                }
                            }
                        }
                    }
                    if (!end && !loading) item { Button(onClick = { request++ }, modifier = Modifier.fillMaxWidth()) { Text(if (error != null) tr("Повторить") else tr("Искать дальше")) } }
                }
            }
        }
    }
}
