package com.dadailer.messenger.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dadailer.messenger.data.MessengerRepository
import com.dadailer.messenger.model.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LoadingScreen() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun RetryScreen(error: String, retry: () -> Unit, logout: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        ErrorText(error)
        Button(onClick = retry) { Text(tr("Повторить")) }
        TextButton(onClick = logout) { Text(tr("Выйти из аккаунта")) }
    }
}

@Composable
private fun ErrorText(error: String?) {
    if (!error.isNullOrBlank()) Text(tr(error), color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp))
}

@Composable
private fun Brand(subtitle: String) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(76.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text("D", color = MaterialTheme.colorScheme.onPrimary, fontSize = 42.sp, fontWeight = FontWeight.Bold)
        }
    }
    Spacer(Modifier.height(15.dp))
    Text("Dadailer", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
    Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(24.dp))
}

// Экран входа и регистрации. Сам пароль проверяется Firebase Authentication.
@Composable
fun AuthScreen(repository: MessengerRepository) {
    var register by remember { mutableStateOf(false) }
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(26.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Brand(tr("Твои люди. Твои сообщения."))
        Text(if (register) tr("Создание аккаунта") else tr("Вход в аккаунт"), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(email, { email = it }, label = { Text(tr("Электронная почта")) }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth(), enabled = !busy)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(password, { password = it }, label = { Text(tr("Пароль")) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(), enabled = !busy)
        ErrorText(error)
        if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(12.dp))
        Button(onClick = {
            error = null; notice = ""
            if (!email.trim().contains('@') || password.length < 6) error = tr("Введите почту и пароль (не менее 6 символов)")
            else {
                busy = true
                repository.authenticate(email.trim(), password, register) { failure -> busy = false; error = failure }
            }
        }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(if (busy) tr("Подключение…") else if (register) tr("Зарегистрироваться") else tr("Войти"))
        }
        TextButton(onClick = { register = !register; error = null; notice = "" }, enabled = !busy) {
            Text(if (register) tr("Уже есть аккаунт? Войти") else tr("Нет аккаунта? Зарегистрироваться"))
        }
        if (!register) TextButton(onClick = {
            if (!email.trim().contains('@')) error = tr("Сначала введите почту")
            else { busy = true; error = null; repository.resetPassword(email.trim()) {
                busy = false; error = it; if (it == null) notice = tr("Если аккаунт существует, письмо будет отправлено.")
            } }
        }, enabled = !busy) { Text(tr("Забыли пароль?")) }
    }
}

@Composable
fun ProfileSetupScreen(repository: MessengerRepository, uid: String, completed: () -> Unit) {
    var username by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(26.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Brand(tr("Настройте свой профиль"))
        OutlinedTextField(name, { name = it.take(60) }, label = { Text(tr("Ваше имя")) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !busy)
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(username, { username = it.lowercase(Locale.ROOT).take(24) }, label = { Text(tr("Имя пользователя (@username)")) },
            supportingText = { Text(tr("3–24 символа: a–z, 0–9 и _")) }, singleLine = true, modifier = Modifier.fillMaxWidth(), enabled = !busy)
        ErrorText(error)
        Button(onClick = {
            if (name.isBlank() || !username.matches(Regex("^[a-z0-9_]{3,24}$"))) error = tr("Проверьте имя и username")
            else { busy = true; error = null; repository.createProfile(uid, username, name.trim()) {
                busy = false; error = it; if (it == null) completed()
            } }
        }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text(if (busy) tr("Сохранение…") else tr("Создать профиль")) }
        TextButton(onClick = { repository.auth.signOut() }, enabled = !busy) { Text(tr("Выйти")) }
    }
}

private fun timeLabel(time: Long): String = if (time == 0L) "" else SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(time))

// Главный экран: поиск новых контактов открывается только по кнопке «Новый чат».
@Composable
fun HomeScreen(repository: MessengerRepository, me: UserProfile, dark: Boolean, toggleTheme: () -> Unit, profileChanged: (UserProfile) -> Unit) {
    var users by remember { mutableStateOf<List<UserProfile>>(emptyList()) }
    var chats by remember { mutableStateOf<List<Chat>>(emptyList()) }
    var ownProfile by remember(me.uid) { mutableStateOf(me) }
    var blocked by remember(me.uid) { mutableStateOf(setOf<String>()) }
    var blockedError by remember(me.uid) { mutableStateOf<String?>(null) }
    var blockedReady by remember(me.uid) { mutableStateOf(false) }
    val calls = rememberCallController(me.uid, blocked, blockedReady)
    val callPermission = rememberCallPermissions(calls)
    var removeCandidate by remember { mutableStateOf<Chat?>(null) }
    var preferences by remember(me.uid) { mutableStateOf<Map<String, ChatPreferences>>(emptyMap()) }
    var preferencesLoading by remember(me.uid) { mutableStateOf(true) }
    var preferencesError by remember(me.uid) { mutableStateOf<String?>(null) }
    var preferencesAttempt by remember(me.uid) { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var activeChat by remember { mutableStateOf<Chat?>(null) }
    var screen by rememberSaveable(me.uid) { mutableStateOf("chats") }
    var activeChatId by rememberSaveable(me.uid) { mutableStateOf<String?>(null) }
    fun openChat(chat: Chat) { activeChat = chat; activeChatId = chat.id }
    fun closeChat() { activeChat = null; activeChatId = null }
    var search by remember { mutableStateOf("") }
    var opening by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var groupName by remember { mutableStateOf("") }
    var members by remember { mutableStateOf(setOf<String>()) }
    val context = LocalContext.current
    val prefs = remember(me.uid) { context.getSharedPreferences("dadailer_pins_${me.uid}", Context.MODE_PRIVATE) }
    var pinned by remember(me.uid) { mutableStateOf(prefs.getStringSet("chats", emptySet())?.toSet().orEmpty()) }
    var chatMenu by remember { mutableStateOf<Chat?>(null) }
    var profileUid by remember { mutableStateOf<String?>(null) }
    fun navigate(next: String) { screen = next; search = ""; error = null }
    DisposableEffect(me.uid) {
        val u = repository.listenUsers { result, failure -> if (failure == null) users = result else error = failure }
        val c = repository.listenChats(me.uid) { result, failure -> if (failure == null) chats = result else error = failure; loading = false }
        val own = repository.listenOwnProfile(me.uid) { result, failure ->
            if (result != null) ownProfile = result
            if (failure != null) error = failure
        }
        val blocks = repository.listenBlocked(me.uid) { result, failure ->
            blockedError = failure; blockedReady = failure == null
            if (failure == null) blocked = result
        }
        onDispose { u.remove(); c.remove(); own.remove(); blocks.remove() }
    }
    DisposableEffect(me.uid, preferencesAttempt) {
        preferencesLoading = true; preferencesError = null
        val p = repository.listenPreferences(me.uid) { result, failure ->
            if (failure == null) { preferences = result; preferencesLoading = false }
            else { preferencesError = failure; preferencesLoading = true }
        }
        onDispose { p.remove() }
    }
    fun title(chat: Chat): String = if (chat.isSaved) tr("Избранное") else chat.title.ifBlank {
        users.firstOrNull { it.uid in chat.participants && it.uid != me.uid }?.displayName ?: tr("Собеседник")
    }
    fun openSaved() {
        if (opening || preferencesLoading) return
        opening = true; error = null
        repository.openSaved(me.uid) { id, failure ->
            opening = false; error = failure
            if (id != null) { navigate("chats"); openChat(Chat(id, listOf(me.uid), "", 0L)) }
        }
    }
    fun removed(chat: Chat) = preferences[chat.id].orDefault().isRemoved(chat)
    val removedChats = chats.filter { !it.isSaved && removed(it) }
    val archivedCount = chats.count { !it.isSaved && !removed(it) && preferences[it.id]?.archived == true }
    fun preview(chat: Chat): String = preferences[chat.id].orDefault().preview(chat)
    CallHost(calls, me.uid, users, callPermission)
    // После возврата из камеры Android может пересоздать Activity. Восстанавливаем чат по ID.
    val selected = activeChat ?: chats.firstOrNull { it.id == activeChatId }
    if (activeChatId != null && activeChat == null && (loading || preferencesLoading || !blockedReady)) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            if (preferencesError != null) {
                ErrorText(preferencesError)
                TextButton(onClick = { preferencesAttempt++ }) { Text(tr("Повторить")) }
            } else if (blockedError != null) ErrorText(blockedError)
            else CircularProgressIndicator()
            TextButton(onClick = { closeChat() }) { Text(tr("К списку чатов")) }
        }
        return
    }
    LaunchedEffect(activeChatId, selected, loading) {
        if (!loading && activeChatId != null && selected == null) closeChat()
    }
    if (selected != null) {
        val current = chats.firstOrNull { it.id == selected.id } ?: selected
        val other = users.firstOrNull { it.uid in current.participants && it.uid != me.uid }
        key(current.id) {
            ChatScreen(repository, current, me.uid, title(current), other?.username.orEmpty(), users,
                preferences[current.id].orDefault(), chats, blocked, blockedReady, calls.active != null,
                startCall = { video -> callPermission(video) { calls.start(current, video) } }) { closeChat() }
        }
        return
    }
    BackHandler(enabled = screen != "chats") { navigate("chats") }
    Column(Modifier.fillMaxSize()) {
        GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                if (screen != "chats") TextButton(onClick = { navigate("chats") }) { Text("‹", fontSize = 25.sp) }
                Text(when(screen) { "new" -> tr("Новый чат"); "group" -> tr("Новая группа"); "profile" -> tr("Профиль"); "settings" -> tr("Настройки"); "archive" -> tr("Архив"); "removed" -> tr("Удалённые чаты"); "stories" -> tr("Истории"); "calls" -> tr("Звонки"); else -> "Dadailer" },
                    fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (screen == "chats") {
                    HomeAction("call", tr("Звонки"), { navigate("calls") })
                    HomeAction("archive", if (archivedCount > 0) tr("Архив ({0})" , archivedCount) else tr("Архив"), { navigate("archive") })
                    HomeAction("saved", tr("Избранное"), { openSaved() }, enabled = !opening && !preferencesLoading)
                    HomeAction("profile", tr("Профиль"), { navigate("profile") })
                    HomeAction("settings", tr("Настройки"), { navigate("settings") })
                }
            }
        }
        if (preferencesError != null) {
            Column(Modifier.padding(horizontal = 16.dp)) {
                ErrorText(preferencesError)
                TextButton(onClick = { preferencesAttempt++ }) { Text(tr("Повторить загрузку настроек чатов")) }
            }
        }
        if (screen == "calls") {
            CallsHistoryScreen(calls, me.uid, users, chats, callPermission)
        } else if (screen == "stories") {
            StoriesScreen(repository, me.uid, users)
        } else if (screen == "profile") {
            ProfileScreen(repository, ownProfile) { ownProfile = it; profileChanged(it) }
        } else if (screen == "settings") {
            ErrorText(error)
            SettingsScreen(repository, ownProfile, dark, toggleTheme,
                archivedCount, { navigate("profile") }, { navigate("archive") }, { openSaved() },
                users, blocked, blockedReady, blockedError, removedChats.size, { navigate("removed") })
        } else if (screen == "removed") {
            Column(Modifier.padding(12.dp)) {
                Text(tr("Чаты удалены из вашего списка. Восстановление откроет пустую переписку; новое сообщение также вернёт чат в список."))
                ErrorText(error)
            }
            LazyColumn(Modifier.weight(1f)) {
                if (removedChats.isEmpty()) item { EmptyState(tr("Нет удалённых чатов"), tr("Здесь можно снова открыть удалённые чаты без старой истории.")) }
                items(removedChats, key = { it.id }) { chat ->
                    PersonRow(title(chat), tr("Открыть без старой истории"), "›") {
                        repository.restoreChat(me.uid, chat.id) { error = it; if (it == null) navigate("chats") }
                    }
                }
            }
        } else {
            if (screen == "chats") StoriesScreen(repository, me.uid, users.map { if (it.uid == me.uid) ownProfile else it }.let { list -> if (list.none { it.uid == me.uid }) list + ownProfile else list }, compact = true)
            OutlinedTextField(search, { search = it }, singleLine = true,
                label = { Text(if (screen == "chats" || screen == "archive") tr("Поиск чатов") else tr("Имя или @username")) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), shape = RoundedCornerShape(24.dp))
            Column(Modifier.padding(horizontal = 16.dp)) { ErrorText(error); if (opening || loading || preferencesLoading) LinearProgressIndicator(Modifier.fillMaxWidth()) }
            val term = search.trim().removePrefix("@")
            if (screen == "chats" || screen == "archive") {
                val inArchive = screen == "archive"
                val filtered = chats.filter { chat ->
                    !preferencesLoading && !chat.isSaved && !removed(chat) && (preferences[chat.id]?.archived == true) == inArchive &&
                        (term.isEmpty() || title(chat).contains(term, true) || preview(chat).contains(term, true) ||
                        users.any { it.uid != me.uid && it.uid in chat.participants && it.username.contains(term, true) })
                }.sortedWith(compareByDescending<Chat> { it.id in pinned }.thenByDescending { it.updatedAt })
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 80.dp)) {
                        if (filtered.isEmpty() && !loading && !preferencesLoading) item {
                            if (inArchive) EmptyState(tr("Архив пуст"), tr("Удерживайте чат, чтобы переместить его в архив."))
                            else EmptyState(tr("Здесь будут ваши переписки"), tr("Создайте личный или групповой чат."))
                        }
                        items(filtered, key = { it.id }) { chat ->
                            PersonRow(title(chat), preview(chat),
                                (if (chat.id in pinned) "📌 " else "") + timeLabel(chat.updatedAt),
                                longClick = { chatMenu = chat },
                                avatar = if (!chat.isGroup) users.firstOrNull { it.uid in chat.participants && it.uid != me.uid }?.avatar else chat.groupAvatar, compact = true) { openChat(chat) }
                        }
                    }
                    if (!inArchive) FloatingActionButton(onClick = { navigate("new") }, shape = RoundedCornerShape(22.dp), modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp).semantics { contentDescription = tr("Новый чат") }) {
                        Text("＋", fontSize = 28.sp)
                    }
                }
            } else {
                if (screen == "new") Button(onClick = { members = emptySet(); groupName = ""; navigate("group") }, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) { Text(tr("Создать группу")) }
                if (screen == "group") {
                    OutlinedTextField(groupName, { groupName = it.take(60) }, label = { Text(tr("Название группы")) }, singleLine = true, modifier = Modifier.fillMaxWidth().padding(12.dp))
                    Text(tr("Выберите 2–4 собеседников ({0}/4)" , members.size), modifier = Modifier.padding(horizontal = 12.dp))
                }
                val filtered = users.filter { it.uid != me.uid && (it.username.contains(term, true) || it.displayName.contains(term, true)) }.sortedBy { it.displayName.lowercase() }
                LazyColumn(Modifier.weight(1f)) {
                    if (filtered.isEmpty()) item { EmptyState(tr("Пользователи не найдены"), tr("Проверьте имя или username.")) }
                    items(filtered, key = { it.uid }) { person ->
                        if (screen == "group") {
                            Row(Modifier.fillMaxWidth().clickable {
                                if (!opening) members = if (person.uid in members) members - person.uid else if (members.size < 4) members + person.uid else members
                            }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(person.displayName, avatar = person.avatar)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) { Text(person.displayName); Text("@${person.username}", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                Checkbox(person.uid in members, onCheckedChange = null)
                            }
                        } else PersonRow(person.displayName, "@${person.username}", "›",
                            longClick = { profileUid = person.uid }, avatar = person.avatar) {
                            if (person.uid in blocked) error = tr("Сначала разблокируйте пользователя в настройках.")
                            else if (!opening && !preferencesLoading) {
                                opening = true; error = null
                                repository.openChat(me.uid, person.uid) { id, failure ->
                                    opening = false; error = failure
                                    if (id != null) {
                                        val existing = chats.firstOrNull { it.id == id }
                                        if (existing != null && removed(existing)) repository.restoreChat(me.uid, id) { failure ->
                                            error = failure
                                            if (failure == null) { navigate("chats"); openChat(existing) }
                                        } else { navigate("chats"); openChat(existing ?: Chat(id, listOf(me.uid, person.uid), "", 0L)) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (screen == "group") Button(onClick = {
                    opening = true; error = null
                    val title = groupName.trim(); val selectedMembers = members.toList()
                    repository.createGroup(me.uid, title, selectedMembers) { id, failure ->
                        opening = false; error = failure
                        if (id != null) { navigate("chats"); openChat(Chat(id, selectedMembers + me.uid, "", 0L, title, ownerId = me.uid)) }
                    }
                }, enabled = !opening && !preferencesLoading && groupName.isNotBlank() && members.size in 2..4, modifier = Modifier.fillMaxWidth().padding(12.dp)) { Text(tr("Создать группу")) }
            }
        }
    }
    profileUid?.let { id ->
        users.firstOrNull { it.uid == id }?.let { person ->
            PublicProfileDialog(person) { profileUid = null }
        }
    }
    removeCandidate?.let { chat ->
        AlertDialog(onDismissRequest = { removeCandidate = null }, title = { Text(tr("Удалить чат у себя?")) },
            text = { Text(tr("Чат и старая история исчезнут у вас на всех обновлённых устройствах. У собеседников история останется. Новое сообщение вернёт чат в список без старых сообщений.")) },
            confirmButton = { TextButton(onClick = {
                removeCandidate = null
                repository.removeChat(me.uid, chat.id) { failure ->
                    error = failure
                    if (failure == null) { pinned = pinned - chat.id; prefs.edit().putStringSet("chats", pinned).apply() }
                }
            }) { Text(tr("Удалить у себя"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { removeCandidate = null }) { Text(tr("Отмена")) } })
    }
    chatMenu?.let { chat ->
        AlertDialog(onDismissRequest = { chatMenu = null }, title = { Text(title(chat)) },
            text = { Column {
                TextButton(onClick = {
                    pinned = if (chat.id in pinned) pinned - chat.id else pinned + chat.id
                    prefs.edit().putStringSet("chats", pinned).apply(); chatMenu = null
                }) { Text(if (chat.id in pinned) tr("Открепить чат") else tr("Закрепить чат")) }
                TextButton(onClick = {
                    chatMenu = null
                    repository.archiveChat(me.uid, chat.id, preferences[chat.id]?.archived != true) { error = it }
                }) { Text(if (preferences[chat.id]?.archived == true) tr("Вернуть из архива") else tr("В архив")) }
                TextButton(onClick = { chatMenu = null; removeCandidate = chat }) { Text(tr("Удалить чат у себя"), color = MaterialTheme.colorScheme.error) }
                Text(tr("Архив синхронизируется с аккаунтом. Закрепление чатов пока действует на этом телефоне."),
                    style = MaterialTheme.typography.bodySmall)
            } }, confirmButton = { TextButton(onClick = { chatMenu = null }) { Text(tr("Закрыть")) } })
    }
}

// Компактные действия в шапке; рисуем простые значки без дополнительных библиотек.
@Composable
private fun HomeAction(kind: String, label: String, click: () -> Unit, enabled: Boolean = true) {
    val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .38f)
    IconButton(onClick = click, enabled = enabled, modifier = Modifier.semantics { contentDescription = label }) {
        if (kind == "settings") Text("⚙", fontSize = 24.sp, color = color)
        else if (kind == "call") Text("☎", fontSize = 24.sp, color = color)
        else Canvas(Modifier.size(24.dp)) {
            val w = size.width; val h = size.height; val stroke = 1.8.dp.toPx()
            when (kind) {
                "archive" -> {
                    drawRect(color, Offset(w*.13f,h*.12f), Size(w*.74f,h*.24f), style = Stroke(stroke))
                    drawRect(color, Offset(w*.2f,h*.36f), Size(w*.6f,h*.5f), style = Stroke(stroke))
                    drawLine(color, Offset(w*.4f,h*.53f), Offset(w*.6f,h*.53f), stroke, StrokeCap.Round)
                }
                "saved" -> {
                    val path = androidx.compose.ui.graphics.Path().apply { moveTo(w*.25f,h*.12f); lineTo(w*.75f,h*.12f); lineTo(w*.75f,h*.88f); lineTo(w*.5f,h*.67f); lineTo(w*.25f,h*.88f); close() }
                    drawPath(path, color, style = Stroke(stroke))
                }
                else -> {
                    drawCircle(color, w*.17f, Offset(w*.5f,h*.29f), style = Stroke(stroke))
                    drawArc(color, 180f, 180f, false, Offset(w*.15f,h*.52f), Size(w*.7f,h*.56f), style = Stroke(stroke, cap = StrokeCap.Round))
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PersonRow(name: String, subtitle: String, trailing: String, longClick: (() -> Unit)? = null,
                      avatar: ByteArray? = null, compact: Boolean = false, clicked: () -> Unit) {
    Row(Modifier.fillMaxWidth().combinedClickable(onClick = clicked, onLongClick = longClick).padding(horizontal = 12.dp, vertical = if (compact) 7.dp else 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(name, size = if (compact) 44 else 48, avatar = avatar)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(trailing, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }
    HorizontalDivider(Modifier.padding(start = 76.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
private fun EmptyState(title: String, detail: String) {
    Column(Modifier.fillMaxWidth().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp)); Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// Диалог: длительное нажатие открывает действия с сообщением.
@Composable
private fun ChatScreen(repository: MessengerRepository, chat: Chat, uid: String, name: String, username: String,
                       users: List<UserProfile>, chatPreferences: ChatPreferences, allChats: List<Chat>, blocked: Set<String>, blockedReady: Boolean, callInProgress: Boolean, startCall: (Boolean) -> Unit, back: () -> Unit) {
    val chatId = chat.id
    val group = chat.isGroup
    val groupAdmin = chat.isAdmin(uid)
    val pinAllowed = chat.canPin(uid)
    var groupSettings by rememberSaveable(chatId) { mutableStateOf(false) }
    var messages by remember(chatId) { mutableStateOf<List<Message>>(emptyList()) }
    var window by remember(chatId) { mutableIntStateOf(60) }
    var draft by rememberSaveable(chatId) { mutableStateOf("") }
    var emojiOpen by remember(chatId) { mutableStateOf(false) }
    var blockConfirm by remember(chatId) { mutableStateOf(false) }
    var blockBusy by remember(chatId) { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var menu by remember { mutableStateOf<Message?>(null) }
    var deleting by remember { mutableStateOf<Message?>(null) }
    var editing by remember { mutableStateOf<Message?>(null) }
    var reply by remember { mutableStateOf<Message?>(null) }
    var photos by remember { mutableStateOf<List<ByteArray>>(emptyList()) }
    var processingPhotos by remember { mutableStateOf(false) }
    var attachmentDraft by remember { mutableStateOf<AttachmentDraft?>(null) }
    var attachmentOpen by remember { mutableStateOf<Message?>(null) }
    var inlineCircleId by remember(chatId) { mutableStateOf<String?>(null) }
    var forwardDraft by remember { mutableStateOf<AttachmentDraft?>(null) }
    var forwardBusy by remember { mutableStateOf(false) }
    var forwardError by remember { mutableStateOf<String?>(null) }
    var pinIds by remember(chatId) { mutableStateOf(listOf(chat.pinnedMessageId).filter { it.isNotBlank() }) }
    var pinError by remember(chatId) { mutableStateOf<String?>(null) }
    val pinnedMessages = remember(chatId) { mutableStateMapOf<String, Message>() }
    var pinsVisible by remember(chatId) { mutableStateOf(false) }
    var mediaSection by remember(chatId) { mutableStateOf<String?>(null) }
    var chatInfo by remember(chatId) { mutableStateOf(false) }
    var hiding by remember { mutableStateOf<Message?>(null) }
    var fullPhoto by remember { mutableStateOf<PhotoSelection?>(null) }
    var recording by remember { mutableStateOf(false) }
    var seconds by remember { mutableIntStateOf(0) }
    var recordingStarted by remember { mutableLongStateOf(0L) }
    var activeVoice by remember(chatId) { mutableStateOf<String?>(null) }
    var isPlaying by remember(chatId) { mutableStateOf(false) }
    var playbackPosition by remember(chatId) { mutableIntStateOf(0) }
    var playbackDuration by remember(chatId) { mutableIntStateOf(0) }
    var membersVisible by remember { mutableStateOf(false) }
    var profileUid by remember { mutableStateOf<String?>(null) }
    val other = if (group) null else users.firstOrNull { it.uid in chat.participants && it.uid != uid }
    val peerId = chat.participants.firstOrNull { it != uid }
    val peerBlocked = !group && !chat.isSaved && peerId != null && peerId in blocked
    val sendAllowed = if (group) chat.canSend(uid) else chat.isSaved || (blockedReady && !peerBlocked)
    val photosAllowed = sendAllowed && chat.canSend(uid, "photo")
    val voiceAllowed = sendAllowed && chat.canSend(uid, "voice")
    if (group) DisposableEffect(chatId) {
        val listener = repository.listenGroupAccess(chatId, back)
        onDispose { listener.remove() }
    }
    val hiddenIds = chatPreferences.hiddenIds
    val clearedAt = chatPreferences.clearedAt
    val visibleMessages = messages.filter { chatPreferences.shows(it) }
    val rows = remember(messages, chatPreferences) { messageRows(visibleMessages, hiddenIds) }
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val audio = remember(chatId) { ChatAudio(context.applicationContext) }
    fun stopPlayback() {
        audio.stopPlaying(); activeVoice = null; isPlaying = false
        playbackPosition = 0; playbackDuration = 0
    }
    fun togglePlayback(message: Message) {
        if (recording) return
        inlineCircleId = null
        try {
            if (activeVoice == message.id) {
                if (isPlaying) { audio.pause(); isPlaying = false }
                else { audio.resume(); isPlaying = true }
                playbackPosition = audio.positionMs()
            } else {
                val bytes = message.media ?: return
                stopPlayback()
                activeVoice = message.id; isPlaying = true
                audio.play(bytes, finished = { stopPlayback() }, failed = {
                    stopPlayback(); error = tr("Не удалось воспроизвести запись")
                })
                playbackDuration = audio.durationMs()
            }
        } catch (e: Exception) { stopPlayback(); error = tr("Не удалось воспроизвести запись") }
    }
    fun seekVoice(position: Int) {
        try { audio.seek(position); playbackPosition = position }
        catch (e: Exception) { stopPlayback(); error = tr("Не удалось перемотать запись") }
    }
    fun updatePin(messageId: String, pinned: Boolean) {
        pinError = null
        repository.setPinned(chatId, messageId, pinned) { failure -> pinError = failure }
    }
    fun author(id: String) = if (id == uid) "Вы" else users.firstOrNull { it.uid == id }?.displayName ?: "Участник"
    fun send(text: String, kind: String = "text", media: ByteArray? = null) {
        if (sending || loading || !sendAllowed || !chat.canSend(uid, kind)) return
        val quote = reply?.let { "${author(it.senderId)}: ${it.preview()}".take(180) }.orEmpty()
        sending = true; error = null
        if (kind == "text") draft = ""
        repository.send(chatId, uid, text, kind, media, quote) { failure ->
            sending = false; error = failure
            if (failure == null) { reply = null }
            else if (kind == "text" && draft.isBlank()) draft = text
        }
    }
    fun stopVoice(sendIt: Boolean) {
        if (!recording) return
        recording = false
        try {
            val bytes = audio.stopRecording(sendIt)
            if (sendIt && bytes != null) send("", "voice", bytes)
        } catch (e: Exception) { error = e.localizedMessage ?: tr("Не удалось записать голосовое сообщение") }
    }
    fun startVoice() {
        if (sending || loading || recording || editing != null || !voiceAllowed) return
        try { inlineCircleId = null; stopPlayback(); audio.startRecording(); recordingStarted = SystemClock.elapsedRealtime(); seconds = 0; recording = true; error = null }
        catch (e: Exception) { error = e.localizedMessage ?: tr("Не удалось открыть микрофон") }
    }
    LaunchedEffect(voiceAllowed) { if (!voiceAllowed && recording) stopVoice(false) }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) startVoice() else error = tr("Для голосовых сообщений разрешите доступ к микрофону")
    }
    val canAddPhotos by rememberUpdatedState(photosAllowed)
    val camera = rememberCameraCapture(
        onProcessing = { processingPhotos = it; if (it) error = null },
        onPhoto = { bytes -> if (photosAllowed && photos.size < 10) photos = photos + listOf(bytes)
            else error = tr("Сейчас нельзя добавить фотографию") },
        onError = { error = it })
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.size + photos.size > 10) error = tr("Выберите не более 10 фотографий за раз")
        else if (uris.isNotEmpty()) scope.launch {
            processingPhotos = true; error = null
            try {
                val selectedPhotos = withContext(Dispatchers.IO) { uris.map { compressPhoto(context, it) } }
                if (canAddPhotos) photos = (photos + selectedPhotos).take(10)
                else error = tr("Сейчас нельзя добавить фотографию")
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.localizedMessage ?: tr("Не удалось открыть фотографии") }
            finally { processingPhotos = false }
        }
    }
    val attachmentPicker = rememberAttachmentPicker(onBusy = { processingPhotos = it; if (it) error = null },
        onDraft = { value -> if (photosAllowed) attachmentDraft = value else error = tr("Отправка вложений ограничена") }, onError = { error = it })
    fun sendAttachment() {
        val value = attachmentDraft ?: return
        if (sending || loading || !photosAllowed || !chat.canSend(uid, value.kind)) return
        val quote = reply?.let { "${author(it.senderId)}: ${it.preview()}".take(180) }.orEmpty()
        sending = true; error = null
        repository.sendAttachment(chatId, uid, value, quote) { failure ->
            sending = false; error = failure
            if (failure == null) { attachmentDraft = null; reply = null }
        }
    }
    fun sendSelectedPhotos() {
        if (sending || loading || processingPhotos || photos.isEmpty() || !photosAllowed) return
        sending = true; error = null
        val quote = reply?.let { "${author(it.senderId)}: ${it.preview()}".take(180) }.orEmpty()
        repository.sendPhotos(chatId, uid, photos, quote) { failure ->
            sending = false; error = failure
            if (failure == null) { photos = emptyList(); reply = null }
        }
    }
    DisposableEffect(chatId) {
        val listener = repository.listenPinIds(chatId) { ids, failure ->
            if (failure == null) { pinIds = ids; pinError = null } else pinError = failure
        }
        onDispose { listener.remove() }
    }
    // Отдельные подписки нужны и для старых сообщений за пределами окна чата.
    pinIds.forEach { id -> key(id) {
        DisposableEffect(chatId, id) {
            val listener = repository.listenPinned(chatId, id) { result, failure ->
                if (result == null) pinnedMessages.remove(id) else pinnedMessages[id] = result
                if (failure != null) pinError = failure
            }
            onDispose { listener.remove(); pinnedMessages.remove(id) }
        }
    } }
    val visiblePins = pinIds.mapNotNull { pinnedMessages[it] }.filter { chatPreferences.shows(it) }
    LaunchedEffect(activeVoice, isPlaying) {
        while (activeVoice != null && isPlaying) {
            playbackPosition = audio.positionMs()
            delay(150)
        }
    }
    LaunchedEffect(activeVoice, visibleMessages) {
        if (activeVoice != null && visibleMessages.none { it.id == activeVoice }) stopPlayback()
    }
    BackHandler { if (recording) stopVoice(false) else back() }
    DisposableEffect(chatId, window, clearedAt) {
        val listener = repository.listenMessages(chatId, window.toLong(), clearedAt) { result, failure ->
            messages = result; error = failure; loading = false
            if (failure == null && !group && !chat.isSaved) repository.markRead(chatId, result, uid)
        }
        onDispose { listener.remove() }
    }
    DisposableEffect(chatId) {
        // При сворачивании приложения запись отменяется, микрофон освобождается.
        val activity = findActivity(context)
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
                if (recording) stopVoice(false)
                inlineCircleId = null
                stopPlayback()
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer); audio.close() }
    }
    LaunchedEffect(visibleMessages, inlineCircleId) {
        if (inlineCircleId != null && visibleMessages.none { it.id == inlineCircleId }) inlineCircleId = null
    }
    LaunchedEffect(fullPhoto, attachmentOpen, mediaSection, groupSettings, chatInfo) {
        if (fullPhoto != null || attachmentOpen != null || mediaSection != null || groupSettings || chatInfo) inlineCircleId = null
    }
    LaunchedEffect(sendAllowed) {
        if (!sendAllowed) { if (recording) stopVoice(false); emojiOpen = false; photos = emptyList() }
    }
    LaunchedEffect(photosAllowed) { if (!photosAllowed) { photos = emptyList(); attachmentDraft = null } }
    LaunchedEffect(callInProgress) {
        if (callInProgress) { if (recording) stopVoice(false); inlineCircleId = null; stopPlayback() }
    }
    LaunchedEffect(recording) {
        if (recording) {
            while (recording) {
                seconds = ((SystemClock.elapsedRealtime() - recordingStarted) / 1000).toInt().coerceIn(0, MAX_VOICE_SECONDS)
                if (seconds >= MAX_VOICE_SECONDS) { stopVoice(true); break }
                delay(100)
            }
        }
    }
    LaunchedEffect(rows.lastOrNull()?.key) {
        if (rows.isNotEmpty()) listState.scrollToItem(rows.lastIndex + if (messages.size >= window && window < 200) 1 else 0)
    }
    Column(Modifier.fillMaxSize()) {
        GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { if (recording) stopVoice(false); back() }) { Text("‹", fontSize = 28.sp) }
                Row(Modifier.weight(1f).clickable {
                    chatInfo = true
                }, verticalAlignment = Alignment.CenterVertically) {
                    Avatar(name, 42, if (group) chat.groupAvatar else other?.avatar)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (chat.isSaved) tr("Личные заметки") else if (group) tr("{0} участников" , chat.participants.size) else "@$username", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                    }
                }
                if (!group && !chat.isSaved && chat.participants.size == 2) {
                    var callMenu by remember { mutableStateOf(false) }
                    Box {
                        HomeAction("call", tr("Позвонить"), { callMenu = true }, enabled = sendAllowed && !callInProgress)
                        DropdownMenu(expanded = callMenu, onDismissRequest = { callMenu = false }) {
                            DropdownMenuItem(text = { Text(tr("Аудиозвонок")) }, onClick = { callMenu = false; if (recording) stopVoice(false); inlineCircleId = null; stopPlayback(); startCall(false) })
                            DropdownMenuItem(text = { Text(tr("Видеозвонок")) }, onClick = { callMenu = false; if (recording) stopVoice(false); inlineCircleId = null; stopPlayback(); startCall(true) })
                        }
                    }
                }
                TextButton(onClick = { inlineCircleId = null; stopPlayback(); mediaSection = "Поиск" }) { Text(tr("Поиск")) }
            }
        }
        if (visiblePins.isNotEmpty()) {
            Surface(color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { pinsVisible = true }) {
                        Text(tr("Закреплённые сообщения: {0}" , visiblePins.size), fontWeight = FontWeight.Bold)
                        Text(visiblePins.first().displayPreview(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { pinsVisible = true }) { Text(tr("Список")) }
                }
            }
        }
        if (loading || processingPhotos) LinearProgressIndicator(Modifier.fillMaxWidth())
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (!loading && visibleMessages.isEmpty() && (messages.size < window || window >= 200)) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(if (messages.isNotEmpty()) tr("Нет видимых сообщений") else if (chat.isSaved) tr("Сохраните свою первую заметку") else tr("Начните разговор"), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (messages.size >= window && window < 200) item(key = "older") {
                    TextButton(onClick = { window = (window + 60).coerceAtMost(200) }, modifier = Modifier.fillMaxWidth()) { Text(tr("Показать более ранние сообщения")) }
                }
                items(rows, key = { it.key }) { row ->
                    val message = row.first
                    if (row.isAlbum) {
                        PhotoAlbum(row.messages, message.senderId == uid, group || chat.isSaved, author(message.senderId),
                            viewPhoto = { fullPhoto = PhotoSelection(row.messages.filter { p -> p.media != null }, it.id) }, longClick = { menu = it })
                    } else {
                        val active = activeVoice == message.id
                        MessageBubble(message, message.senderId == uid, group || chat.isSaved, author(message.senderId),
                            active, active && isPlaying, if (active) playbackPosition else 0,
                            if (active) playbackDuration else 0,
                            longClick = { menu = message }, viewPhoto = { if (message.media != null) fullPhoto = PhotoSelection(listOf(message), message.id) },
                            play = { togglePlayback(message) }, seek = { if (activeVoice == message.id) seekVoice(it) },
                            openAttachment = { stopPlayback(); inlineCircleId = null; attachmentOpen = message },
                            circleContent = if (message.kind == "circle" && message.attachment != null && !message.pending) {
                                { InlineCircle(message.attachment, inlineCircleId == message.id,
                                    load = { done -> repository.loadAttachment(chatId, message, done) },
                                    start = { if (!recording) { stopPlayback(); inlineCircleId = message.id } },
                                    stop = { if (inlineCircleId == message.id) inlineCircleId = null },
                                    full = { inlineCircleId = null; attachmentOpen = message }) }
                            } else null)
                    }
                }
            }
        }
        Column(Modifier.padding(horizontal = 12.dp)) { ErrorText(error); ErrorText(pinError) }
        GlassPanel(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
            Column {
                val edit = editing
                val quoted = reply
                if (edit != null || quoted != null) Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(if (edit != null) tr("Редактирование") else tr("Ответ: {0}" , if (quoted!!.senderId == uid) tr("Вы") else author(quoted!!.senderId)), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        Text((edit ?: quoted)?.displayPreview().orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { if (editing != null) draft = ""; editing = null; reply = null }) { Text("×", fontSize = 24.sp) }
                }
                if (!sendAllowed) Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (group) tr("Администратор ограничил отправку сообщений") else if (peerBlocked) tr("Пользователь заблокирован") else tr("Загрузка настроек блокировки…"), Modifier.weight(1f))
                    if (peerBlocked) TextButton(onClick = { blockConfirm = true }, enabled = !blockBusy) { Text(tr("Разблокировать")) }
                } else if (recording) Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("●  ${durationLabel(seconds.toLong())} / ${durationLabel(MAX_VOICE_SECONDS.toLong())}", color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    TextButton(onClick = { stopVoice(false) }) { Text(tr("Отмена")) }
                    Button(onClick = { stopVoice(true) }, enabled = seconds > 0) { Text(tr("Отправить")) }
                } else Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (edit == null && photosAllowed) PhotoSourceButton(enabled = !sending && !loading && !processingPhotos,
                        gallery = { gallery.launch("image/*") }, camera = camera,
                        extra = listOf(tr("Документ / файл") to attachmentPicker.file, tr("Видео из галереи") to attachmentPicker.video,
                            tr("Записать видео") to { attachmentPicker.record("video") }, tr("Видеокружок") to { attachmentPicker.record("circle") }))
                    OutlinedTextField(draft, { draft = it.take(4000) }, placeholder = { Text(tr("Сообщение")) },
                        modifier = Modifier.weight(1f), maxLines = 4, shape = RoundedCornerShape(24.dp), enabled = !sending,
                        trailingIcon = { IconButton(onClick = { emojiOpen = !emojiOpen }, enabled = !sending,
                            modifier = Modifier.semantics { contentDescription = tr("☺ Эмодзи") }) {
                            Text("☺", fontSize = 22.sp, color = MaterialTheme.colorScheme.primary)
                        } })
                    Spacer(Modifier.width(4.dp))
                    if (draft.isBlank() && edit == null && voiceAllowed) IconButton(onClick = {
                        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startVoice()
                        else microphone.launch(Manifest.permission.RECORD_AUDIO)
                    }, enabled = !sending && !loading && !processingPhotos) { Text("🎙", fontSize = 24.sp) }
                    else Button(onClick = {
                        val text = draft.trim()
                        if (edit != null) {
                            sending = true; error = null
                            repository.changeMessage(chatId, edit, text) { failure ->
                                sending = false; error = failure
                                if (failure == null) { editing = null; draft = "" }
                            }
                        } else send(text)
                    }, enabled = draft.isNotBlank() && !sending && !loading && !processingPhotos, contentPadding = PaddingValues(horizontal = 13.dp, vertical = 10.dp)) {
                        Text(if (edit != null) "✓" else "➤", fontSize = 20.sp)
                    }
                }
                if (sendAllowed && !recording) {
                    if (emojiOpen) EmojiPanel { emoji -> if (draft.length + emoji.length <= 4000) draft += emoji }
                }
            }
        }
    }
    menu?.let { message ->
        AlertDialog(onDismissRequest = { menu = null }, title = { Text(tr("Сообщение")) }, text = {
            Column {
                TextButton(onClick = { reply = message; editing = null; menu = null }) { Text(tr("Ответить")) }
                if (message.kind == "photo" && message.media != null) TextButton(onClick = { menu = null; fullPhoto = PhotoSelection(listOf(message), message.id) }) { Text(tr("Открыть / сохранить фото")) }
                if (message.attachment != null && !message.pending) TextButton(onClick = { menu = null; inlineCircleId = null; stopPlayback(); attachmentOpen = message }) { Text(tr("Открыть / скачать / переслать")) }
                if (message.kind == "text") TextButton(onClick = { clipboard.setText(AnnotatedString(message.text)); menu = null }) { Text(tr("Копировать")) }
                if (!message.pending) {
                    if (pinAllowed) TextButton(onClick = {
                        menu = null
                        updatePin(message.id, message.id !in pinIds)
                    }) { Text(if (message.id in pinIds) tr("Открепить сообщение") else if (chat.isSaved) tr("Закрепить сообщение") else tr("Закрепить для всех")) }
                    TextButton(onClick = { hiding = message; menu = null }) { Text(tr("Удалить у себя"), color = MaterialTheme.colorScheme.error) }
                }
                if ((message.senderId == uid || groupAdmin) && !message.pending) {
                    if (message.senderId == uid && message.kind == "text" && sendAllowed) TextButton(onClick = { editing = message; reply = null; draft = message.text; menu = null }) { Text(tr("Редактировать")) }
                    TextButton(onClick = { deleting = message; menu = null }) { Text(tr("Удалить у всех"), color = MaterialTheme.colorScheme.error) }
                }
            }
        }, confirmButton = { TextButton(onClick = { menu = null }) { Text(tr("Закрыть")) } })
    }
    deleting?.let { message ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(tr("Удалить сообщение?")) },
            text = { Text(tr("Оно исчезнет из переписки у всех участников.")) }, confirmButton = { TextButton(onClick = {
                deleting = null; repository.changeMessage(chatId, message, null) { error = it }
            }) { Text(tr("Удалить"), color = MaterialTheme.colorScheme.error) } }, dismissButton = { TextButton(onClick = { deleting = null }) { Text(tr("Отмена")) } })
    }
    hiding?.let { message ->
        AlertDialog(onDismissRequest = { hiding = null }, title = { Text(tr("Удалить у себя?")) },
            text = { Text(tr("Сообщение будет скрыто на всех ваших устройствах. У собеседников оно останется.")) },
            confirmButton = { TextButton(onClick = {
                hiding = null
                if (reply?.id == message.id) reply = null
                if (editing?.id == message.id) { editing = null; draft = "" }
                if (activeVoice == message.id) stopPlayback()
                repository.hideMessage(uid, chatId, message.id) { error = it }
            }) { Text(tr("Удалить у себя"), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { hiding = null }) { Text(tr("Отмена")) } })
    }
    if (photos.isNotEmpty()) {
        AlertDialog(onDismissRequest = { if (!sending && !processingPhotos) photos = emptyList() }, title = { Text(tr("Фотографии: {0}" , photos.size)) },
            text = { Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                photos.forEachIndexed { index, bytes ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PhotoView(bytes, Modifier.weight(1f).height(110.dp))
                        TextButton(onClick = { photos = photos.filterIndexed { i, _ -> i != index } }, enabled = !sending && !processingPhotos) { Text(tr("Убрать")) }
                    }
                }
                if (photos.size < 10) PhotoSourceButton(tr("Добавить ещё"), enabled = !sending && !processingPhotos && photosAllowed,
                    gallery = { gallery.launch("image/*") }, camera = camera)
                if (processingPhotos) LinearProgressIndicator(Modifier.fillMaxWidth())
                ErrorText(error)
                Text(if (photos.size > 1) tr("Будут отправлены одним альбомом.") else tr("Будет отправлена одна фотография."))
            } },
            confirmButton = { TextButton(onClick = { sendSelectedPhotos() }, enabled = !sending && !loading && !processingPhotos && photosAllowed) { Text(if (sending) tr("Отправка…") else tr("Отправить")) } },
            dismissButton = { TextButton(onClick = { photos = emptyList() }, enabled = !sending && !processingPhotos) { Text(tr("Отмена")) } })
    }
    attachmentDraft?.let { value -> AttachmentDraftDialog(value, sending, error, tr("Отправить"), send = { sendAttachment() }, close = { attachmentDraft = null }) }
    attachmentOpen?.let { message ->
        val info = message.attachment
        if (info != null) key(message.id) {
            AttachmentViewer(message.kind, info, load = { done -> repository.loadAttachment(chatId, message, done) },
                close = { attachmentOpen = null }, forward = { value -> attachmentOpen = null; forwardError = null; forwardDraft = value },
                onThumbnail = if (message.senderId == uid && info.thumbnail == null) {
                    { bytes: ByteArray -> repository.saveVideoThumbnail(chatId, message, bytes) }
                } else null)
        }
    }
    forwardDraft?.let { value ->
        val destinations = allChats.filter { target -> target.canSend(uid, value.kind) &&
            (target.isGroup || target.isSaved || (blockedReady && target.participants.none { it in blocked })) }
        AlertDialog(onDismissRequest = { if (!forwardBusy) forwardDraft = null }, title = { Text(tr("Переслать вложение")) },
            text = { Column(Modifier.heightIn(max = 350.dp).verticalScroll(rememberScrollState())) {
                ErrorText(forwardError)
                if (forwardBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (destinations.none { it.isSaved }) TextButton(onClick = {
                    forwardBusy = true; forwardError = null
                    repository.openSaved(uid) { id, failure ->
                        if (id == null) { forwardBusy = false; forwardError = failure }
                        else repository.sendAttachment(id, uid, value, "") { e -> forwardBusy = false; forwardError = e; if (e == null) forwardDraft = null }
                    }
                }, enabled = !forwardBusy) { Text(tr("Избранное")) }
                destinations.forEach { target -> TextButton(onClick = {
                    forwardBusy = true; forwardError = null
                    repository.sendAttachment(target.id, uid, value, "") { e -> forwardBusy = false; forwardError = e; if (e == null) forwardDraft = null }
                }, enabled = !forwardBusy) { Text(if (target.isSaved) tr("Избранное") else target.title.ifBlank { users.firstOrNull { it.uid in target.participants && it.uid != uid }?.displayName ?: tr("Собеседник") }) } }
            } }, confirmButton = { TextButton(onClick = { forwardDraft = null }, enabled = !forwardBusy) { Text(tr("Закрыть")) } })
    }
    if (pinsVisible) AlertDialog(onDismissRequest = { pinsVisible = false }, title = { Text(tr("Закреплённые сообщения")) },
        text = { LazyColumn(Modifier.heightIn(max = 420.dp)) {
            if (visiblePins.isEmpty()) item { Text(tr("Нет закреплённых сообщений")) }
            items(visiblePins, key = { it.id }) { pinned ->
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable {
                        pinsVisible = false
                        val index = rows.indexOfFirst { row -> row.messages.any { it.id == pinned.id } }
                        if (index >= 0) scope.launch { listState.animateScrollToItem(index + if (messages.size >= window && window < 200) 1 else 0) }
                        else if (pinned.kind == "photo" && pinned.media != null) fullPhoto = PhotoSelection(listOf(pinned), pinned.id)
                        else menu = pinned
                    }) {
                        Text(author(pinned.senderId), style = MaterialTheme.typography.labelMedium)
                        Text(pinned.displayPreview(), maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { updatePin(pinned.id, false) }, enabled = pinAllowed) { Text(tr("Открепить")) }
                }
                HorizontalDivider()
            }
        } }, confirmButton = { TextButton(onClick = { pinsVisible = false }) { Text(tr("Закрыть")) } })
    if (chatInfo) ChatInfoDialog(name, other, chat, uid, allChats, close = { chatInfo = false },
        openSection = { inlineCircleId = null; stopPlayback(); chatInfo = false; mediaSection = it }, openMembers = { chatInfo = false; membersVisible = true },
        blockLabel = if (!group && !chat.isSaved && peerId != null && blockedReady) (if (peerBlocked) tr("Разблокировать") else tr("Заблокировать")) else null,
        onBlock = { chatInfo = false; blockConfirm = true },
        openGroupSettings = { chatInfo = false; groupSettings = true })
    if (groupSettings) GroupSettingsDialog(repository, chat, uid) { groupSettings = false }
    if (blockConfirm && peerId != null) AlertDialog(onDismissRequest = { if (!blockBusy) blockConfirm = false },
        title = { Text(if (peerBlocked) tr("Разблокировать пользователя?") else tr("Заблокировать пользователя?")) },
        text = { Text(if (peerBlocked) tr("Вы снова сможете обмениваться личными сообщениями, если собеседник не заблокировал вас.") else tr("Новые личные сообщения между вами будут запрещены. Старая история и общие группы останутся доступны.")) },
        confirmButton = { TextButton(onClick = {
            blockBusy = true
            repository.setBlocked(uid, peerId, !peerBlocked) { failure ->
                blockBusy = false; error = failure; blockConfirm = false
            }
        }, enabled = !blockBusy) { Text(if (peerBlocked) tr("Разблокировать") else tr("Заблокировать")) } },
        dismissButton = { TextButton(onClick = { blockConfirm = false }, enabled = !blockBusy) { Text(tr("Отмена")) } })
    mediaSection?.let { section ->
        ChatHistoryDialog(repository, chatId, section, hiddenIds, users, uid, clearedAt,
            close = { mediaSection = null }, openPhoto = { selection -> fullPhoto = selection },
            openMessage = { message -> mediaSection = null; menu = message },
            openAttachment = { message -> mediaSection = null; attachmentOpen = message },
            canJump = { message -> rows.any { row -> row.messages.any { it.id == message.id } } },
            jump = { message ->
                val index = rows.indexOfFirst { row -> row.messages.any { it.id == message.id } }
                if (index >= 0) { mediaSection = null; scope.launch { listState.animateScrollToItem(index + if (messages.size >= window && window < 200) 1 else 0) } }
            })
    }
    if (membersVisible) GroupMembersDialog(repository, chat, uid, users,
        openProfile = { id -> membersVisible = false; profileUid = id }, close = { membersVisible = false })
    profileUid?.let { id ->
        users.firstOrNull { it.uid == id }?.let { person ->
            PublicProfileDialog(person) { profileUid = null }
        }
    }
    fullPhoto?.let { selection -> PhotoViewer(selection, repository, uid) { fullPhoto = null } }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubble(message: Message, own: Boolean, group: Boolean, author: String,
                          active: Boolean, playing: Boolean, position: Int, playbackDuration: Int,
                          longClick: () -> Unit, viewPhoto: () -> Unit, play: () -> Unit, seek: (Int) -> Unit, openAttachment: () -> Unit, circleContent: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (own) Arrangement.End else Arrangement.Start) {
        Surface(shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = if (own) 20.dp else 6.dp, bottomEnd = if (own) 6.dp else 20.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f)),
            color = if (own) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface.copy(alpha = .94f),
            modifier = Modifier.widthIn(max = 300.dp).combinedClickable(onClick = { if (message.kind == "photo") viewPhoto() else if (message.kind == "voice") play() else if (circleContent != null) Unit else if (message.attachment != null && !message.pending) openAttachment() else longClick() }, onLongClick = longClick)) {
            Column(Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                if (group && !own) Text(author, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                if (message.reply.isNotBlank()) {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(6.dp)) {
                        Text(message.reply, Modifier.padding(7.dp), maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(5.dp))
                }
                when (message.kind) {
                    "photo" -> { val bytes = message.media; if (bytes != null) PhotoView(bytes, Modifier.width(230.dp).heightIn(max = 220.dp)) else Text(tr("Фото недоступно")) }
                    "voice" -> {
                        val context = LocalContext.current
                        val bytes = message.media
                        val duration by produceState<Long?>(null, message.id, bytes != null) {
                            value = if (bytes == null) null else withContext(Dispatchers.IO) {
                                runCatching { voiceDuration(context.applicationContext, bytes) }.getOrNull()
                            }
                        }
                        val total = if (playbackDuration > 0) playbackDuration else duration?.toInt() ?: 0
                        VoiceControls(message.id, active, playing, position, total, bytes != null, play, seek, longClick)
                    }
                    "file", "video", "circle" -> {
                        val info = message.attachment
                        if (circleContent != null) circleContent()
                        else if (info != null) {
                            AttachmentSummary(message.kind, info)
                            if (message.pending || message.kind == "file")
                                Text(if (message.pending) tr("Отправляется…") else tr("Нажмите для загрузки"), style = MaterialTheme.typography.labelSmall)
                        } else Text(tr("Вложение недоступно"))
                    }
                    else -> Text(message.text, color = if (own) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                }
                val status = if (!own) "" else if (message.pending) "  …" else if (!group && message.read) "  ✓✓" else "  ✓"
                Text((if (message.edited) tr("изм.  ") else "") + timeLabel(message.createdAt) + status, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp, modifier = Modifier.align(Alignment.End))
            }
        }
    }
}

// Воспроизведение и перемотка. Пока ползунок удерживается, таймер не перезаписывает его.
@Composable
internal fun VoiceControls(messageId: String, active: Boolean, playing: Boolean, position: Int,
                          duration: Int, available: Boolean, play: () -> Unit, seek: (Int) -> Unit,
                          menu: () -> Unit) {
    var dragging by remember(messageId, active) { mutableStateOf(false) }
    var dragPosition by remember(messageId, active) { mutableFloatStateOf(0f) }
    val shown = if (dragging) dragPosition.toInt() else position
    Column(Modifier.width(224.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = play, enabled = available, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(if (playing) "Ⅱ" else "▶", fontSize = 20.sp)
            }
            Text(if (playing) tr("Воспроизведение") else if (active) tr("Пауза") else tr("Голосовое"), Modifier.weight(1f), fontSize = 13.sp)
            TextButton(onClick = menu, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(40.dp)) { Text("⋮", fontSize = 20.sp) }
        }
        Slider(value = shown.toFloat().coerceIn(0f, duration.coerceAtLeast(1).toFloat()),
            onValueChange = { dragging = true; dragPosition = it },
            onValueChangeFinished = { if (dragging) { seek(dragPosition.toInt()); dragging = false } },
            valueRange = 0f..duration.coerceAtLeast(1).toFloat(), enabled = active && duration > 0)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(durationLabel((shown / 1000).toLong()), fontSize = 12.sp)
            Text(if (duration > 0) durationLabel((duration.toLong() + 999) / 1000) else "—:—", fontSize = 12.sp)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoAlbum(messages: List<Message>, own: Boolean, group: Boolean, author: String,
                       viewPhoto: (Message) -> Unit, longClick: (Message) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (own) Arrangement.End else Arrangement.Start) {
        Surface(shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = if (own) 20.dp else 6.dp, bottomEnd = if (own) 6.dp else 20.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .55f)),
            color = if (own) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface.copy(alpha = .94f),
            modifier = Modifier.widthIn(max = 300.dp)) {
            Column(Modifier.padding(8.dp).width(244.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (group && !own) Text(author, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                messages.firstOrNull { it.reply.isNotBlank() }?.let {
                    Text(it.reply, maxLines = 3, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                }
                Text(tr("Фотоальбом · {0}" , messages.size), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                messages.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        pair.forEach { photo ->
                            Surface(shape = RoundedCornerShape(8.dp), modifier = Modifier.weight(1f).height(112.dp)
                                .combinedClickable(onClick = { viewPhoto(photo) }, onLongClick = { longClick(photo) })) {
                                val bytes = photo.media
                                if (bytes != null) PhotoView(bytes, Modifier.fillMaxSize(), 512, ContentScale.Crop)
                                else Box(contentAlignment = Alignment.Center) { Text(tr("Нет фото"), fontSize = 12.sp) }
                            }
                        }
                    }
                }
                val status = if (!own) "" else if (messages.any { it.pending }) "  …" else if (!group && messages.all { it.read }) "  ✓✓" else "  ✓"
                Text(timeLabel(messages.last().createdAt) + status, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp, modifier = Modifier.align(Alignment.End))
            }
        }
    }
}

@Composable
internal fun PhotoView(bytes: ByteArray, modifier: Modifier, maxDimension: Int = 1600,
                      contentScale: ContentScale = ContentScale.Fit) {
    val image = remember(bytes, maxDimension) { runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth in 1..16000 && bounds.outHeight in 1..16000)
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDimension) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }.getOrNull() }
    if (image != null) Image(image, contentDescription = tr("Фотография"), modifier = modifier, contentScale = contentScale)
    else Text(tr("Не удалось показать фото"))
}
