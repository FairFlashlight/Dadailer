package com.dadailer.messenger.model

const val RING_TIMEOUT_MS = 60_000L
const val CONNECT_TIMEOUT_MS = 35_000L

data class CallRecord(
    val id: String, val chatId: String, val callerId: String, val calleeId: String,
    val video: Boolean, val status: String, val createdAt: Long,
    val offer: String = "", val answer: String = "", val acceptedAt: Long = 0,
    val connectedAt: Long = 0, val endedAt: Long = 0
) {
    val terminal get() = status in setOf("ended", "declined", "missed", "failed")
    fun peer(uid: String) = if (callerId == uid) calleeId else callerId
    fun expired(now: Long) = createdAt > 0 && now - createdAt >= RING_TIMEOUT_MS
    fun incoming(uid: String, now: Long) = calleeId == uid && status == "ringing" && createdAt > 0 && !expired(now)
    fun label(now: Long): String = when (status) {
        "ringing" -> if (expired(now)) "Пропущен" else "Вызов"
        "accepted" -> if (connectedAt > 0) "Принят" else "Соединение"
        "ended" -> if (connectedAt > 0) "Завершён" else "Отменён"
        "declined" -> "Отклонён"
        "missed" -> "Пропущен"
        "failed" -> "Не удалось соединиться"
        else -> "Неизвестно"
    }
    fun durationSeconds() = if (connectedAt > 0 && endedAt >= connectedAt) (endedAt - connectedAt) / 1000 else 0
}
