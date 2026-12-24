package com.dadailer.messenger.model

// Профиль пользователя. Пароль и почта здесь не хранятся.
data class UserProfile(val uid: String, val username: String, val displayName: String,
    val bio: String = "", val avatar: ByteArray? = null,
    val hideBio: Boolean = false, val hideAvatar: Boolean = false)

// Один участник — Избранное; пустое название — личный диалог; иначе группа.
data class Chat(val id: String, val participants: List<String>, val lastMessage: String,
    val updatedAt: Long, val title: String = "", val lastMessageId: String = "",
    val pinnedMessageId: String = "", val ownerId: String = "", val adminIds: List<String> = emptyList(),
    val groupBio: String = "", val groupAvatar: ByteArray? = null,
    val allowText: Boolean = true, val allowPhotos: Boolean = true, val allowVoice: Boolean = true,
    val allowPins: Boolean = true, val allowInvites: Boolean = false) {
    val isGroup: Boolean get() = title.isNotEmpty()
    val isSaved: Boolean get() = !isGroup && participants.size == 1
    fun isOwner(uid: String) = isGroup && uid.isNotBlank() && uid == ownerId && uid in participants
    fun isAdmin(uid: String) = isGroup && uid in participants && (isOwner(uid) || uid in adminIds)
    fun canSend(uid: String, kind: String = "text") = uid in participants && (!isGroup || isAdmin(uid) ||
        (allowText && when (kind) { "photo", "video", "circle", "file" -> allowPhotos; "voice" -> allowVoice; else -> true }))
    fun canPin(uid: String) = uid in participants && (!isGroup || isAdmin(uid) || allowPins)
    fun canInvite(uid: String) = isGroup && uid in participants && (isAdmin(uid) || allowInvites)
    fun role(uid: String) = when { isOwner(uid) -> "Владелец"; isAdmin(uid) -> "Администратор"; else -> "Участник" }
    companion object { fun savedId(uid: String) = "saved_$uid" }
}

// Настройки переписки принадлежат только одному пользователю.
data class ChatPreferences(val archived: Boolean = false, val hiddenIds: Set<String> = emptySet(),
    val removed: Boolean = false, val removedLastMessageId: String = "", val clearedAt: Long = 0L) {
    fun isRemoved(chat: Chat): Boolean = removed && removedLastMessageId == chat.lastMessageId
    fun shows(message: Message): Boolean = message.id !in hiddenIds && (clearedAt == 0L || message.createdAt > clearedAt)
    fun preview(chat: Chat): String = when {
        clearedAt > 0L && removedLastMessageId == chat.lastMessageId -> "Начните общение"
        chat.lastMessageId in hiddenIds -> "Сообщение скрыто у вас"
        chat.lastMessageId.isBlank() && hiddenIds.isNotEmpty() -> "Откройте переписку"
        else -> chat.lastMessage.ifBlank { "Начните общение" }
    }
}

fun ChatPreferences?.orDefault() = this ?: ChatPreferences()

// Небольшие вложения хранятся в Firestore как Blob.
data class Message(val id: String, val senderId: String, val text: String, val createdAt: Long,
    val read: Boolean, val pending: Boolean, val kind: String = "text",
    val media: ByteArray? = null, val reply: String = "", val edited: Boolean = false,
    val albumId: String = "", val albumIndex: Int = 0, val attachment: Attachment? = null) {
    fun preview(): String = when (kind) {
        "photo" -> "Фотография"
        "voice" -> "Голосовое сообщение"
        "video" -> "Видео"
        "circle" -> "Видеокружок"
        "file" -> "Файл: ${attachment?.name ?: text}"
        else -> text
    }
}
