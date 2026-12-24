package com.dadailer.messenger.calls

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import androidx.core.app.NotificationCompat
import com.dadailer.messenger.MainActivity
import com.dadailer.messenger.model.*
import com.google.firebase.firestore.*

internal class CallController(private val context: Context, private val uid: String) {
    private val db = FirebaseFirestore.getInstance()
    private val calls = db.collection("calls")
    private val handler = Handler(Looper.getMainLooper())
    private val notifications = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val prefs = context.getSharedPreferences("dadailer_calls_$uid", Context.MODE_PRIVATE)
    var useStun by mutableStateOf(prefs.getBoolean("stun", true)); private set
    var history by mutableStateOf<List<CallRecord>>(emptyList()); private set
    var historyError by mutableStateOf<String?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var active by mutableStateOf<CallRecord?>(null); private set
    var engine by mutableStateOf<RtcSession?>(null); private set
    var connection by mutableStateOf("Подготовка…"); private set
    var now by mutableLongStateOf(System.currentTimeMillis()); private set
    var foreground by mutableStateOf(false); private set
    private var blocked by mutableStateOf(emptySet<String>())
    private var blockedReady by mutableStateOf(false)
    private var disposed = false
    private var connected = false
    private var markedConnected = false
    private var connectDeadline = 0L
    private var lastIncoming: String? = null
    private var baseline = false
    private val lastMessages = mutableMapOf<String, String>()
    private val incomingNotified = mutableSetOf<String>()
    private var callsListener: ListenerRegistration? = null
    private var messagesListener: ListenerRegistration? = null
    val incoming: CallRecord? get() = if (active == null && blockedReady) history.firstOrNull { it.incoming(uid, now) && it.callerId !in blocked } else null
    private val timer = object : Runnable {
        override fun run() {
            if (disposed) return
            now = System.currentTimeMillis()
            val call = active
            if (call != null) {
                if (call.status == "ringing" && call.expired(now)) finish("missed", "Собеседник не ответил")
                else if (call.status == "accepted" && !connected && connectDeadline > 0 && now >= connectDeadline)
                    finish("failed", "Не удалось соединиться. Попробуйте одну сеть Wi-Fi.")
            }
            notifyIncoming()
            handler.postDelayed(this, 1000)
        }
    }
    init {
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(NotificationChannel("messages", "Сообщения", NotificationManager.IMPORTANCE_DEFAULT))
            notifications.createNotificationChannel(NotificationChannel("calls", "Входящие звонки", NotificationManager.IMPORTANCE_HIGH))
        }
        callsListener = calls.whereArrayContains("participants", uid).addSnapshotListener { snapshot, failure ->
            if (disposed) return@addSnapshotListener
            if (failure != null) { historyError = failure.localizedMessage ?: "Не удалось загрузить вызовы"; return@addSnapshotListener }
            historyError = null
            history = snapshot?.documents?.mapNotNull { it.toCall() }?.sortedByDescending { it.createdAt }.orEmpty()
            val current = active
            if (current != null) {
                val updated = history.firstOrNull { it.id == current.id }
                if (updated != null) {
                    if (updated.terminal) {
                        if (updated.status != "ended") error = updated.label(now)
                        clearActive()
                    } else {
                        active = updated
                        if (updated.status == "accepted") {
                            if (connectDeadline == 0L) connectDeadline = System.currentTimeMillis() + CONNECT_TIMEOUT_MS
                            if (!connected) connection = "Соединение…"
                            if (updated.callerId == uid && updated.answer.isNotBlank()) engine?.receiveAnswer(updated.answer)
                        }
                    }
                }
            }
            notifyIncoming()
        }
        // Только локальные уведомления: подписка работает, пока процесс Android жив.
        messagesListener = db.collection("chats").whereArrayContains("participants", uid)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, failure ->
                if (disposed || failure != null || snapshot == null || snapshot.metadata.isFromCache) return@addSnapshotListener
                val next = snapshot.documents.associate { it.id to it.getString("lastMessageId").orEmpty() }
                if (baseline && !foreground) {
                    snapshot.documents.forEach { doc ->
                        val id = next[doc.id].orEmpty()
                        if (id.isNotBlank() && id != lastMessages[doc.id] && !doc.metadata.hasPendingWrites()) {
                            doc.reference.collection("messages").document(id).get(Source.SERVER).addOnSuccessListener { message ->
                                if (!disposed && !foreground && message.exists() && message.getString("senderId") != uid)
                                    notify("messages", doc.id.hashCode(), "Dadailer", "Новое сообщение")
                            }
                        }
                    }
                }
                lastMessages.clear(); lastMessages.putAll(next); baseline = true
            }
        handler.post(timer)
    }
    fun setBlocked(ids: Set<String>, ready: Boolean) { blocked = ids; blockedReady = ready; notifyIncoming() }
    fun setStun(value: Boolean) { useStun = value; prefs.edit().putBoolean("stun", value).apply() }
    fun updateForeground(value: Boolean) {
        foreground = value
        if (!value && active != null) finish("ended") // микрофон и камера не работают в фоне
        notifyIncoming()
    }
    fun dismissError() { error = null }
    fun report(message: String) { error = message }
    fun start(chat: Chat, video: Boolean) {
        if (disposed || active != null || incoming != null || !foreground) return
        val peer = chat.participants.firstOrNull { it != uid } ?: return
        if (chat.isGroup || chat.participants.size != 2 || !blockedReady || peer in blocked) {
            error = "Звонок недоступен для этой переписки"; return
        }
        val ref = calls.document()
        val record = CallRecord(ref.id, chat.id, uid, peer, video, "ringing", System.currentTimeMillis())
        active = record; connection = "Подготовка вызова…"
        ref.set(mapOf("chatId" to chat.id, "callerId" to uid, "calleeId" to peer,
            "participants" to listOf(uid, peer), "video" to video, "status" to "ringing",
            "createdAt" to FieldValue.serverTimestamp(), "offer" to "", "answer" to ""))
            .addOnSuccessListener {
                if (!disposed && active?.id == ref.id) { startEngine(record); engine?.offer() }
            }.addOnFailureListener { if (active?.id == ref.id) { clearActive(); error = "Не удалось начать вызов: ${it.localizedMessage.orEmpty()}" } }
    }
    fun accept(record: CallRecord) {
        if (disposed || !foreground || active != null || incoming?.id != record.id || record.offer.isBlank()) return
        active = record.copy(status = "accepted", acceptedAt = System.currentTimeMillis())
        connection = "Соединение…"; connectDeadline = System.currentTimeMillis() + CONNECT_TIMEOUT_MS
        calls.document(record.id).update(mapOf("status" to "accepted", "acceptedAt" to FieldValue.serverTimestamp()))
            .addOnSuccessListener { if (active?.id == record.id && !disposed) { startEngine(record); engine?.answer(record.offer) } }
            .addOnFailureListener { if (active?.id == record.id) { clearActive(); error = "Не удалось принять вызов: ${it.localizedMessage.orEmpty()}" } }
    }
    fun decline(record: CallRecord) {
        calls.document(record.id).update(mapOf("status" to "declined", "endedAt" to FieldValue.serverTimestamp(), "offer" to "", "answer" to ""))
            .addOnFailureListener { if (!disposed) error = "Не удалось отклонить вызов" }
    }
    private fun startEngine(record: CallRecord) {
        try {
            engine = RtcSession(context, record.video, useStun, localSdp = { sdp ->
                if (active?.id == record.id) {
                    val field = if (record.callerId == uid) "offer" else "answer"
                    calls.document(record.id).update(field, sdp).addOnFailureListener {
                        if (active?.id == record.id) finish("failed", "Не удалось передать параметры звонка")
                    }
                    if (field == "offer") connection = "Ожидание ответа…"
                }
            }, connection = { state ->
                if (active?.id == record.id) when (state) {
                    "CONNECTED", "COMPLETED" -> {
                        connected = true; connection = "На связи"
                        if (!markedConnected && record.callerId == uid) {
                            markedConnected = true
                            calls.document(record.id).update("connectedAt", FieldValue.serverTimestamp())
                        }
                    }
                    "DISCONNECTED" -> { connected = false; connection = "Восстановление связи…"; connectDeadline = System.currentTimeMillis() + CONNECT_TIMEOUT_MS }
                    "FAILED" -> finish("failed", "Не удалось установить прямое соединение")
                    "CHECKING" -> if (!connected) connection = "Соединение…"
                }
            }, failure = { if (active?.id == record.id) finish("failed", it) })
        } catch (e: Throwable) { finish("failed", e.message ?: "WebRTC недоступен") }
    }
    fun finish(status: String = "ended", message: String? = null) {
        val record = active ?: return
        clearActive()
        calls.document(record.id).update(mapOf("status" to status, "endedAt" to FieldValue.serverTimestamp(), "offer" to "", "answer" to ""))
            .addOnFailureListener { if (!disposed && message == null) error = "Не удалось сохранить завершение вызова" }
        if (message != null) error = message
    }
    private fun clearActive() {
        active = null; engine?.close(); engine = null; connected = false; markedConnected = false; connectDeadline = 0
        connection = "Подготовка…"
    }
    private fun notifyIncoming() {
        val current = incoming
        val old = lastIncoming
        if (old != null && old != current?.id) notifications.cancel(old.hashCode())
        lastIncoming = current?.id
        if (current != null) {
            if (foreground) notifications.cancel(current.id.hashCode())
            else if (incomingNotified.add(current.id)) notify("calls", current.id.hashCode(), "Dadailer", if (current.video) "Входящий видеозвонок" else "Входящий аудиозвонок")
        }
    }
    private fun notify(channel: String, id: Int, title: String, body: String) {
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, channel).setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title).setContentText(body).setContentIntent(pending).setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPriority(if (channel == "calls") NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT).build()
        runCatching { notifications.notify(id, notification) }
    }
    fun close() {
        if (disposed) return
        if (active != null) finish()
        disposed = true; handler.removeCallbacksAndMessages(null); callsListener?.remove(); messagesListener?.remove()
        lastIncoming?.let { notifications.cancel(it.hashCode()) }
    }
}

private fun DocumentSnapshot.toCall(): CallRecord? {
    val caller = getString("callerId") ?: return null
    val callee = getString("calleeId") ?: return null
    fun time(field: String) = getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L
    return CallRecord(id, getString("chatId").orEmpty(), caller, callee, getBoolean("video") == true,
        getString("status").orEmpty(), time("createdAt"), getString("offer").orEmpty(), getString("answer").orEmpty(),
        time("acceptedAt"), time("connectedAt"), time("endedAt"))
}
