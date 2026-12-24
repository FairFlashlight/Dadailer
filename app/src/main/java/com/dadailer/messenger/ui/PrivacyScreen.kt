package com.dadailer.messenger.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.dadailer.messenger.data.MessengerRepository
import com.dadailer.messenger.model.UserProfile

@Composable
internal fun PrivacyDialog(repository: MessengerRepository, me: UserProfile, close: () -> Unit) {
    var hideAvatar by remember { mutableStateOf(me.hideAvatar) }
    var hideBio by remember { mutableStateOf(me.hideBio) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text(tr("Видимость профиля")) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr("Скрытые данные доступны только вам. Имя и username остаются видимыми."))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(tr("Аватарка")); Text(if (hideAvatar) tr("Только я") else tr("Все пользователи"), style = MaterialTheme.typography.bodySmall) }
                Switch(checked = hideAvatar, onCheckedChange = { hideAvatar = it }, enabled = !busy)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(tr("О себе")); Text(if (hideBio) tr("Только я") else tr("Все пользователи"), style = MaterialTheme.typography.bodySmall) }
                Switch(checked = hideBio, onCheckedChange = { hideBio = it }, enabled = !busy)
            }
            Text(tr("Включите переключатель, чтобы скрыть поле. Ранее сохранённые другими людьми копии не удаляются."), style = MaterialTheme.typography.bodySmall)
            error?.let { Text(tr(it), color = MaterialTheme.colorScheme.error) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(onClick = {
        busy = true; error = null
        repository.changePrivacy(me.uid, hideBio, hideAvatar) { failure ->
            busy = false; error = failure; if (failure == null) close()
        }
    }, enabled = !busy) { Text(tr("Сохранить")) } }, dismissButton = { TextButton(onClick = close, enabled = !busy) { Text(tr("Отмена")) } })
}

@Composable
internal fun BlockedUsersDialog(repository: MessengerRepository, uid: String, users: List<UserProfile>,
                                blocked: Set<String>, ready: Boolean, loadError: String?, close: () -> Unit) {
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var search by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<UserProfile?>(null) }
    AlertDialog(onDismissRequest = close, title = { Text(tr("Заблокированные пользователи")) }, text = {
        Column {
            Text(tr("Блокировка запрещает новые личные сообщения в обе стороны. Общие группы не затрагиваются."), style = MaterialTheme.typography.bodySmall)
            loadError?.let { Text(tr(it), color = MaterialTheme.colorScheme.error) }
            error?.let { Text(tr(it), color = MaterialTheme.colorScheme.error) }
            if (!ready) Text(tr("Загрузка…")) else {
                OutlinedTextField(search, { search = it }, label = { Text(tr("Найти пользователя")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    if (blocked.isEmpty()) item { Text(tr("Список пуст"), Modifier.padding(vertical = 8.dp)) }
                    items(blocked.sorted(), key = { "blocked_$it" }) { id ->
                        val person = users.firstOrNull { it.uid == id }
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) { Text(person?.displayName ?: tr("Пользователь")); person?.let { Text("@${it.username}", style = MaterialTheme.typography.bodySmall) } }
                            TextButton(onClick = { busy = id; error = null; repository.setBlocked(uid, id, false) { busy = null; error = it } }, enabled = busy == null) { Text(tr("Разблокировать")) }
                        }
                    }
                    if (search.isNotBlank()) {
                        val found = users.filter { it.uid != uid && it.uid !in blocked && (it.displayName.contains(search.trim(), true) || it.username.contains(search.trim().removePrefix("@"), true)) }
                        if (found.isEmpty()) item { Text(tr("Ничего не найдено")) }
                        items(found, key = { "user_${it.uid}" }) { person ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) { Text(person.displayName); Text("@${person.username}", style = MaterialTheme.typography.bodySmall) }
                                TextButton(onClick = { confirm = person }, enabled = busy == null) { Text(tr("Блокировать")) }
                            }
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text(tr("Закрыть")) } })
    confirm?.let { person ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text(tr("Заблокировать {0}?" , person.displayName)) },
            text = { Text(tr("Новые личные сообщения будут запрещены.")) },
            confirmButton = { TextButton(onClick = {
                confirm = null; busy = person.uid; error = null
                repository.setBlocked(uid, person.uid, true) { busy = null; error = it }
            }) { Text(tr("Заблокировать")) } }, dismissButton = { TextButton(onClick = { confirm = null }) { Text(tr("Отмена")) } })
    }
}
