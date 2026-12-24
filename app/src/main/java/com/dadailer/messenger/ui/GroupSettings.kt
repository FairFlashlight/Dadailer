package com.dadailer.messenger.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dadailer.messenger.data.MessengerRepository
import com.dadailer.messenger.model.Chat
import com.dadailer.messenger.model.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun GroupSettingsDialog(repository: MessengerRepository, chat: Chat, uid: String, close: () -> Unit) {
    var title by rememberSaveable(chat.id) { mutableStateOf(chat.title) }
    var bio by rememberSaveable(chat.id) { mutableStateOf(chat.groupBio) }
    var avatar by remember(chat.id) { mutableStateOf(chat.groupAvatar) }
    var text by rememberSaveable(chat.id) { mutableStateOf(chat.allowText) }
    var photos by rememberSaveable(chat.id) { mutableStateOf(chat.allowPhotos) }
    var voice by rememberSaveable(chat.id) { mutableStateOf(chat.allowVoice) }
    var pins by rememberSaveable(chat.id) { mutableStateOf(chat.allowPins) }
    var invites by rememberSaveable(chat.id) { mutableStateOf(chat.allowInvites) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val camera = rememberCameraCapture(256, 40_000,
        onProcessing = { busy = it; if (it) error = null },
        onPhoto = { if (chat.isAdmin(uid)) avatar = it else error = tr("Нет прав на изменение группы") },
        onError = { error = it })
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            busy = true; error = null
            try { avatar = withContext(Dispatchers.IO) { compressPhoto(context, uri, 256, 40_000) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.localizedMessage ?: tr("Не удалось открыть фото") }
            finally { busy = false }
        }
    }
    val editable = chat.isAdmin(uid) && !busy
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text(tr("Управление группой")) }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(title, 88, avatar)
                Row {
                    PhotoSourceButton(tr("Сменить фото"), enabled = editable, gallery = { gallery.launch("image/*") }, camera = camera)
                    if (avatar != null) TextButton(onClick = { avatar = null }, enabled = editable) { Text(tr("Удалить")) }
                }
            }
            OutlinedTextField(title, { title = it.take(60) }, label = { Text(tr("Название")) },
                modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = editable)
            OutlinedTextField(bio, { bio = it.take(250) }, label = { Text(tr("Описание")) },
                modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 4, enabled = editable)
            HorizontalDivider(Modifier.padding(vertical = 12.dp))
            Text(tr("Разрешения обычных участников"), style = MaterialTheme.typography.titleMedium)
            GroupPermission(tr("Отправка сообщений"), text, editable) { text = it }
            GroupPermission(tr("Отправка фото, видео и файлов"), photos, editable && text) { photos = it }
            GroupPermission(tr("Отправка голосовых"), voice, editable && text) { voice = it }
            GroupPermission(tr("Закрепление сообщений"), pins, editable) { pins = it }
            GroupPermission(tr("Приглашение участников"), invites, editable) { invites = it }
            Text(tr("Если отправка сообщений запрещена, нельзя отправлять и вложения. Ограничения не действуют на администраторов."), style = MaterialTheme.typography.bodySmall)
            if (!chat.isAdmin(uid)) Text(tr("У вас больше нет прав на изменение группы."), color = MaterialTheme.colorScheme.error)
            error?.let { Text(tr(it), color = MaterialTheme.colorScheme.error) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(enabled = editable && title.isNotBlank(), onClick = {
        busy = true; error = null
        repository.updateGroup(chat.id, title, bio, avatar, text, photos, voice, pins, invites) { failure ->
            busy = false; error = failure; if (failure == null) close()
        }
    }) { Text(tr("Сохранить")) } }, dismissButton = { TextButton(onClick = close, enabled = !busy) { Text(tr("Отмена")) } })
}

@Composable
private fun GroupPermission(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f)); Switch(checked = checked, onCheckedChange = change, enabled = enabled)
    }
}

@Composable
internal fun GroupMembersDialog(repository: MessengerRepository, chat: Chat, uid: String,
                                users: List<UserProfile>, openProfile: (String) -> Unit, close: () -> Unit) {
    var adding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var candidate by remember { mutableStateOf<Pair<String, String>?>(null) }
    fun name(id: String) = users.firstOrNull { it.uid == id }?.displayName ?: id
    fun run(action: ((String?) -> Unit) -> Unit) {
        busy = true; error = null
        action { failure -> busy = false; error = failure; if (failure == null) adding = false }
    }
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text(tr("Участники ({0}/5)" , chat.participants.size)) }, text = {
        Column(Modifier.fillMaxWidth().heightIn(max = 500.dp).verticalScroll(rememberScrollState())) {
            if (chat.ownerId.isBlank()) Text(tr("В этой старой группе ещё не назначен владелец. Назначьте его в Firebase."))
            chat.participants.forEach { id ->
                val person = users.firstOrNull { it.uid == id }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(name(id), 40, person?.avatar)
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(name(id)); Text(tr(chat.role(id)), style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { openProfile(id) }, enabled = person != null && !busy) { Text(tr("Профиль")) }
                }
                if (id != uid && !chat.isOwner(id)) {
                    if (chat.isOwner(uid)) TextButton(enabled = !busy, onClick = {
                        candidate = id to if (chat.isAdmin(id)) "demote" else "promote"
                    }) { Text(if (chat.isAdmin(id)) tr("Снять права администратора") else tr("Назначить администратором")) }
                    if (chat.isAdmin(uid) && !chat.isAdmin(id)) TextButton(enabled = !busy, onClick = {
                        candidate = id to "remove"
                    }) { Text(tr("Исключить"), color = MaterialTheme.colorScheme.error) }
                }
                HorizontalDivider()
            }
            if (chat.canInvite(uid) && chat.participants.size < 5) {
                TextButton(onClick = { adding = !adding }, enabled = !busy) { Text(if (adding) tr("Скрыть поиск") else tr("Добавить участника")) }
                if (adding) {
                    OutlinedTextField(query, { query = it }, label = { Text(tr("Имя или username")) }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    val available = users.filter { it.uid !in chat.participants && (it.displayName.contains(query, true) || it.username.contains(query.trimStart('@'), true)) }
                    if (available.isEmpty()) Text(tr("Нет подходящих пользователей"))
                    available.forEach { person ->
                        TextButton(enabled = !busy, onClick = { candidate = person.uid to "add" }) { Text("+ ${person.displayName} (@${person.username})") }
                    }
                }
            }
            error?.let { Text(tr(it), color = MaterialTheme.colorScheme.error) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(onClick = close, enabled = !busy) { Text(tr("Закрыть")) } })
    candidate?.let { (id, action) ->
        val label = when (action) { "add" -> tr("Добавить"); "remove" -> tr("Исключить"); "promote" -> tr("Назначить администратором"); else -> tr("Снять права администратора") }
        AlertDialog(onDismissRequest = { candidate = null }, title = { Text("$label?") },
            text = { Text(name(id) + if (action == "add") tr(" получит доступ к истории группы.") else "") },
            confirmButton = { TextButton(onClick = {
                candidate = null
                run { done -> when (action) {
                    "add", "remove" -> repository.changeGroupMember(chat.id, id, action == "add", done)
                    else -> repository.changeGroupAdmin(chat.id, id, action == "promote", done)
                } }
            }) { Text(label) } }, dismissButton = { TextButton(onClick = { candidate = null }) { Text(tr("Отмена")) } })
    }
}
