package com.dadailer.messenger.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.dadailer.messenger.calls.CallController
import com.dadailer.messenger.model.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun rememberCallController(uid: String, blocked: Set<String>, ready: Boolean): CallController {
    val context = LocalContext.current
    val controller = remember(uid, context) { CallController(context, uid) }
    DisposableEffect(controller) {
        val activity = findActivity(context)
        controller.updateForeground(activity?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true)
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> controller.updateForeground(true)
                Lifecycle.Event.ON_PAUSE -> controller.updateForeground(false)
                else -> Unit
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer); controller.close() }
    }
    LaunchedEffect(controller, blocked, ready) { controller.setBlocked(blocked, ready) }
    return controller
}

@Composable
internal fun rememberCallPermissions(controller: CallController): (Boolean, () -> Unit) -> Unit {
    val context = LocalContext.current
    var pending by remember(controller) { mutableStateOf<(() -> Unit)?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val action = pending; pending = null
        if (result.isNotEmpty() && result.values.all { it } && action != null) {
            // ActivityResult может прийти до ON_RESUME; дождёмся возврата на экран.
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ action() }, 300)
        } else controller.report(tr("Для звонка нужно разрешить микрофон и, для видео, камеру"))
    }
    return { video, action ->
        if (pending == null) {
            val permissions = if (video) listOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA) else listOf(Manifest.permission.RECORD_AUDIO)
            val missing = permissions.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
            if (missing.isEmpty()) action() else { pending = action; launcher.launch(missing.toTypedArray()) }
        }
    }
}

@Composable
internal fun CallHost(controller: CallController, uid: String, users: List<UserProfile>, request: (Boolean, () -> Unit) -> Unit) {
    fun name(id: String) = users.firstOrNull { it.uid == id }?.displayName ?: tr("Собеседник")
    val incoming = controller.incoming
    val active = controller.active
    val context = LocalContext.current
    DisposableEffect(incoming?.id, controller.foreground) {
        val ringtone = if (incoming != null && controller.foreground) runCatching {
            android.media.RingtoneManager.getRingtone(context, android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE))?.apply {
                if (Build.VERSION.SDK_INT >= 28) isLooping = true
                play()
            }
        }.getOrNull() else null
        onDispose { runCatching { ringtone?.stop() } }
    }
    if (controller.foreground && active == null && incoming != null) {
        AlertDialog(onDismissRequest = {}, title = { Text(if (incoming.video) tr("Видеозвонок") else tr("Аудиозвонок")) },
            text = { Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Avatar(name(incoming.callerId), 80, users.firstOrNull { it.uid == incoming.callerId }?.avatar)
                Spacer(Modifier.height(12.dp)); Text(name(incoming.callerId), fontWeight = FontWeight.Bold)
                if (incoming.offer.isBlank()) Text(tr("Подготовка соединения…"))
            } },
            confirmButton = { Button(enabled = incoming.offer.isNotBlank(), onClick = { request(incoming.video) { controller.accept(incoming) } }) { Text(tr("Принять")) } },
            dismissButton = { TextButton(onClick = { controller.decline(incoming) }) { Text(tr("Отклонить")) } })
    }
    if (active != null) key(active.id) {
        var muted by remember { mutableStateOf(false) }
        var speaker by remember { mutableStateOf(active.video) }
        var camera by remember { mutableStateOf(true) }
        val engine = controller.engine
        Dialog(onDismissRequest = { controller.finish() }, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
            Surface(Modifier.fillMaxSize(), color = Color(0xFF10131D), contentColor = Color.White) {
                Column(Modifier.fillMaxSize().systemBarsPadding().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(name(active.peer(uid)), fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text(tr(controller.connection), color = Color(0xFFBFC6D6))
                    if (active.connectedAt > 0) Text(durationLabel(((controller.now - active.connectedAt) / 1000).coerceAtLeast(0)))
                    Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        if (active.video && engine?.remoteRenderer != null) {
                            AndroidView(factory = { engine.remoteRenderer!! }, modifier = Modifier.fillMaxSize().background(Color.Black))
                            engine.localRenderer?.let { renderer -> AndroidView(factory = { renderer }, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(112.dp, 150.dp)) }
                        } else Avatar(name(active.peer(uid)), 110, users.firstOrNull { it.uid == active.peer(uid) }?.avatar)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = engine != null, onClick = { muted = !muted; engine?.mute(muted) }) { Text(if (muted) tr("Вкл. микр.") else tr("Выкл. микр."), color = Color.White) }
                        OutlinedButton(enabled = engine != null, onClick = { speaker = !speaker; engine?.speaker(speaker) }) { Text(if (speaker) tr("Динамик") else tr("Телефон"), color = Color.White) }
                    }
                    if (active.video) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = engine != null, onClick = { camera = !camera; engine?.camera(camera) }) { Text(if (camera) tr("Выкл. видео") else tr("Вкл. видео"), color = Color.White) }
                        OutlinedButton(enabled = engine != null && camera, onClick = { engine?.switchCamera() }) { Text(tr("Камера ↻"), color = Color.White) }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { controller.finish() }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC52F49)), modifier = Modifier.fillMaxWidth()) { Text(tr("Завершить звонок"), color = Color.White) }
                }
            }
        }
    }
    controller.error?.let { error ->
        AlertDialog(onDismissRequest = controller::dismissError, title = { Text(tr("Звонки")) }, text = { Text(tr(error)) },
            confirmButton = { TextButton(onClick = controller::dismissError) { Text(tr("Закрыть")) } })
    }
}

@Composable
internal fun CallsHistoryScreen(controller: CallController, uid: String, users: List<UserProfile>, chats: List<Chat>, request: (Boolean, () -> Unit) -> Unit) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) controller.report(tr("Уведомления отключены. Разрешить их можно в настройках Android."))
    }
    Column(Modifier.fillMaxSize()) {
        Text(tr("Прямые звонки без платного TURN. В некоторых сетях соединение невозможно."), Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("STUN Google"); Text(tr("Помогает соединяться через разные сети"), style = MaterialTheme.typography.bodySmall) }
            Switch(checked = controller.useStun, onCheckedChange = controller::setStun)
        }
        TextButton(onClick = {
            if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            else controller.report(tr("Уведомления разрешены, если они не отключены в настройках Android. Работают только пока приложение запущено."))
        }) { Text(tr("Разрешить уведомления")) }
        controller.historyError?.let { Text(tr(it), color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(12.dp)) }
        LazyColumn(Modifier.weight(1f)) {
            if (controller.history.isEmpty()) item { Text(tr("История звонков пока пуста"), Modifier.padding(16.dp)) }
            items(controller.history, key = { it.id }) { call ->
                val peer = call.peer(uid)
                val person = users.firstOrNull { it.uid == peer }
                val chat = chats.firstOrNull { it.id == call.chatId }
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(person?.displayName ?: tr("Собеседник"), 44, person?.avatar)
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(person?.displayName ?: tr("Собеседник"), fontWeight = FontWeight.SemiBold)
                        Text("${if (call.callerId == uid) tr("Исходящий") else tr("Входящий")} · ${if (call.video) tr("Видео") else tr("Аудио")} · ${tr(call.label(controller.now))}", style = MaterialTheme.typography.bodySmall)
                        Text(SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(call.createdAt)) + if (call.durationSeconds() > 0) " · ${durationLabel(call.durationSeconds())}" else "", style = MaterialTheme.typography.bodySmall)
                    }
                    if (chat != null) TextButton(onClick = { request(call.video) { controller.start(chat, call.video) } }, enabled = controller.active == null && controller.incoming == null) { Text(tr("Позвонить")) }
                }
                HorizontalDivider()
            }
        }
    }
}
