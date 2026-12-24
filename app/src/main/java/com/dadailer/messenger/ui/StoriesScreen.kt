package com.dadailer.messenger.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dadailer.messenger.data.MessengerRepository
import com.dadailer.messenger.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun StoriesScreen(repository: MessengerRepository, uid: String, users: List<UserProfile>, compact: Boolean = false) {
    var stories by remember { mutableStateOf<List<Story>>(emptyList()) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var draft by remember { mutableStateOf<AttachmentDraft?>(null) }
    var processing by remember { mutableStateOf(false) }
    var publishing by remember { mutableStateOf(false) }
    var viewing by remember { mutableStateOf<Story?>(null) }
    var queue by remember { mutableStateOf<List<Story>>(emptyList()) }
    var deleting by remember { mutableStateOf<Story?>(null) }
    var deleteBusy by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val preferences = remember(uid) { context.getSharedPreferences("dadailer_stories_$uid", 0) }
    var seen by remember(uid) { mutableStateOf(preferences.getStringSet("seen", emptySet())?.toSet().orEmpty()) }
    val groups = storyGroups(stories, now, uid)
    fun openStory(story: Story) {
        viewing = story
        seen = seen + story.id
        preferences.edit().putStringSet("seen", seen).apply()
    }
    fun openGroup(group: List<Story>, initial: Story? = null) {
        queue = group
        val first = initial ?: group.firstOrNull { it.id !in seen } ?: group.firstOrNull()
        if (first != null) openStory(first)
    }
    fun moveStory(delta: Int) {
        val current = viewing ?: return
        val index = queue.indexOfFirst { it.id == current.id }
        if (index < 0) { viewing = null; return }
        val candidates = if (delta > 0) queue.drop(index + 1) else queue.take(index).asReversed()
        val next = candidates.firstOrNull { candidate -> candidate.active(System.currentTimeMillis()) && stories.any { it.id == candidate.id } }
        if (next != null) openStory(next)
        else if (delta > 0) viewing = null
    }
    DisposableEffect(uid) {
        val listener = repository.listenStories { result, failure -> stories = result; error = failure; loading = false }
        val lastClean = preferences.getLong("lastCleanup", 0L)
        if (System.currentTimeMillis() - lastClean >= 3_600_000L) {
            repository.cleanExpiredStories(uid)
            preferences.edit().putLong("lastCleanup", System.currentTimeMillis()).apply()
        }
        onDispose { listener.remove() }
    }
    LaunchedEffect(stories, loading) {
        if (!loading && error == null) {
            val ids = stories.map { it.id }.toSet()
            val retained = seen.intersect(ids)
            if (retained != seen) { seen = retained; preferences.edit().putStringSet("seen", retained).apply() }
            if (viewing != null && viewing?.id !in ids) viewing = null
        }
    }
    LaunchedEffect(uid) {
        while (true) {
            now = System.currentTimeMillis()
            if (viewing?.active(now) == false) viewing = null
            delay(1000)
        }
    }
    fun photoDraft(bytes: ByteArray) {
        draft = AttachmentDraft("photo", Attachment("story.jpg", "image/jpeg", bytes.size, chunkCount(bytes.size)), bytes)
    }
    val camera = rememberCameraCapture(onProcessing = { processing = it }, onPhoto = { photoDraft(it) }, onError = { error = it })
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            processing = true; error = null
            try { photoDraft(withContext(Dispatchers.IO) { compressPhoto(context, uri) }) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.localizedMessage ?: tr("Не удалось открыть фото") }
            finally { processing = false }
        }
    }
    val picker = rememberAttachmentPicker(story = true, onBusy = { processing = it }, onDraft = { draft = it }, onError = { error = it })
    var add by remember { mutableStateOf(false) }
    val addMenu: @Composable () -> Unit = {
        DropdownMenu(expanded = add, onDismissRequest = { add = false }) {
            DropdownMenuItem(text = { Text(tr("Фото из галереи")) }, onClick = { add = false; gallery.launch("image/*") })
            DropdownMenuItem(text = { Text(tr("Снять фото")) }, onClick = { add = false; camera() })
            DropdownMenuItem(text = { Text(tr("Видео из галереи")) }, onClick = { add = false; picker.video() })
            DropdownMenuItem(text = { Text(tr("Записать видео")) }, onClick = { add = false; picker.record("storyVideo") })
        }
    }
    if (compact) {
        Column(Modifier.fillMaxWidth()) {
            LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                item(key = "add_story") {
                    Box {
                        Column(Modifier.width(58.dp).clickable(enabled = !processing && !publishing) { error = null; add = true }, horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(46.dp).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape), contentAlignment = Alignment.Center) { Text("＋", fontSize = 25.sp, color = MaterialTheme.colorScheme.primary) }
                            Text(tr("Добавить"), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                        }
                        addMenu()
                    }
                }
                items(groups, key = { it.first().ownerId }) { group ->
                    val owner = group.first().ownerId
                    val person = users.firstOrNull { it.uid == owner }
                    val label = if (owner == uid) tr("Моя") else person?.displayName ?: tr("История")
                    val unseen = group.any { it.id !in seen }
                    Column(Modifier.width(60.dp).clickable { openGroup(group) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(46.dp).border(2.dp, if (unseen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape).padding(4.dp), contentAlignment = Alignment.Center) {
                            Avatar(label, 38, person?.avatar)
                        }
                        Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (groups.isEmpty() && !loading) item { Text(tr("Нет активных сторис"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            if (loading || processing || publishing) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(it, Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        }
    } else Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text(tr("Истории видны всем зарегистрированным пользователям в течение 24 часов."), style = MaterialTheme.typography.bodyMedium)
        Box {
            Button(onClick = { error = null; add = true }, enabled = !processing && !publishing) { Text(tr("＋ Добавить историю")) }
            addMenu()
        }
        if (loading || processing || publishing) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(tr(it), color = MaterialTheme.colorScheme.error) }
        val active = groups.flatten()
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (active.isEmpty() && !loading) item { Text(tr("Пока нет историй"), Modifier.padding(vertical = 20.dp)) }
            items(active, key = { it.id }) { story ->
                val person = users.firstOrNull { it.uid == story.ownerId }
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(person?.displayName ?: tr("Пользователь"), 44, person?.avatar)
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Text(if (story.ownerId == uid) tr("Моя история") else person?.displayName ?: tr("Пользователь"))
                            Text(if (story.kind == "photo") tr("Фото") else tr("Видео"), style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { openGroup(groups.first { it.first().ownerId == story.ownerId }, story) }) { Text(tr("Смотреть")) }
                        if (story.ownerId == uid) TextButton(onClick = { deleting = story }) { Text("×") }
                    }
                }
            }
        }
    }
    draft?.let { value -> AttachmentDraftDialog(value, publishing, error, tr("Опубликовать"), send = {
        publishing = true; error = null
        repository.publishStory(uid, value) { failure -> publishing = false; error = failure; if (failure == null) draft = null }
    }, close = { draft = null }) }
    viewing?.let { story -> key(story.id) {
        val person = users.firstOrNull { it.uid == story.ownerId }
        val minutes = ((now - story.createdAt) / 60_000).coerceAtLeast(0)
        val age = if (minutes < 1) tr("Только что") else if (minutes < 60) tr("{0} мин. назад" , minutes) else tr("{0} ч. назад" , minutes / 60)
        AttachmentViewer(story.kind, story.attachment, load = { done -> repository.loadStory(story, done) }, close = { viewing = null },
            story = StoryPlayback(if (story.ownerId == uid) tr("Моя история") else person?.displayName ?: tr("Пользователь"), person?.avatar, age,
                queue.indexOfFirst { it.id == story.id }.coerceAtLeast(0), queue.size.coerceAtLeast(1),
                previous = { moveStory(-1) }, next = { moveStory(1) }, delete = if (story.ownerId == uid) ({ viewing = null; deleting = story }) else null))
    } }
    deleting?.let { story -> AlertDialog(onDismissRequest = { if (!deleteBusy) deleting = null }, title = { Text(tr("Удалить историю?")) },
        text = { Text(tr("Она станет недоступна другим пользователям.")) }, confirmButton = { TextButton(onClick = {
            deleteBusy = true; repository.deleteStory(story) { failure -> deleteBusy = false; error = failure; deleting = null }
        }, enabled = !deleteBusy) { Text(tr("Удалить")) } }, dismissButton = { TextButton(onClick = { deleting = null }, enabled = !deleteBusy) { Text(tr("Отмена")) } }) }
}
