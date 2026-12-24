package com.dadailer.messenger.model

private val linkPattern = Regex("""(?:https?://|www\.)[^\s<>"']+""", RegexOption.IGNORE_CASE)

fun messageLinks(text: String): List<String> = linkPattern.findAll(text).mapNotNull { match ->
    val link = match.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
    if (link.startsWith("www.", true)) "https://$link" else link
}.filter { it.substringAfter("://").isNotBlank() }.distinct().toList()

fun historyMatches(message: Message, section: String, query: String, author: String): Boolean {
    val category = when (section) {
        "Фотографии" -> message.kind == "photo" && message.media != null
        "Голосовые" -> message.kind == "voice" && message.media != null
        "Видео" -> message.kind in listOf("video", "circle") && message.attachment != null
        "Файлы" -> message.kind == "file" && message.attachment != null
        "Ссылки" -> message.kind == "text" && messageLinks(message.text).isNotEmpty()
        else -> true
    }
    return category && (query.isBlank() || listOf(message.text, message.preview(), message.reply, author, message.attachment?.name.orEmpty())
        .any { it.contains(query.trim(), ignoreCase = true) })
}

fun commonGroups(chats: List<Chat>, uid: String, other: String): List<Chat> =
    chats.filter { it.title.isNotBlank() && uid in it.participants && other in it.participants }
