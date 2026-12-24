package com.dadailer.messenger.model

// Фото остаются отдельными документами. На экране объединяем только явно помеченные альбомы.
data class MessageRow(val key: String, val messages: List<Message>) {
    val first: Message get() = messages.first()
    val isAlbum: Boolean get() = messages.size > 1
}

fun messageRows(messages: List<Message>, hiddenIds: Set<String>): List<MessageRow> {
    val rows = linkedMapOf<String, MutableList<Message>>()
    for (message in messages) {
        if (message.id in hiddenIds) continue
        val key = if (message.kind == "photo" && message.albumId.isNotBlank())
            "album:${message.senderId}:${message.albumId}" else "message:${message.id}"
        rows.getOrPut(key) { mutableListOf() }.add(message)
    }
    return rows.map { (key, members) ->
        MessageRow(key, if (key.startsWith("album:")) members.sortedBy { it.albumIndex } else members.toList())
    }
}
