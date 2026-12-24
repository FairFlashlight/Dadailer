package com.dadailer.messenger

import com.dadailer.messenger.model.*
import org.junit.Test

class PrivacyAndDeletionTest {
    @Test fun deletionAndPrivacyDefaults() {
        val old = UserProfile("a", "alice", "Alice", "Bio", byteArrayOf(1))
        val hidden = old.copy(hideBio = true, hideAvatar = true)
        val chat = Chat("c", listOf("a", "b"), "Старое", 100L, lastMessageId = "old")
        val message = Message("old", "b", "Старое", 100L, false, false)
        val next = message.copy(id = "new", createdAt = 201L, text = "Новое")
        val removed = ChatPreferences(removed = true, removedLastMessageId = "old", clearedAt = 200L)
        val restored = removed.copy(removed = false)
        check(!old.hideBio && !old.hideAvatar)
        check(hidden.bio == old.bio && hidden.avatar.contentEquals(old.avatar))
        check(!ChatPreferences().isRemoved(chat))
        check(ChatPreferences().shows(message))
        check(removed.isRemoved(chat))
        check(!removed.isRemoved(chat.copy(lastMessageId = "new")))
        check(!removed.shows(message))
        check(!removed.shows(message.copy(createdAt = 200L)))
        check(removed.shows(next))
        check(!removed.copy(hiddenIds = setOf("new")).shows(next))
        check(!restored.isRemoved(chat))
        check(!restored.shows(message))
        check(restored.preview(chat) == "Начните общение")
        check(restored.preview(chat.copy(lastMessageId = "new", lastMessage = "Новое")) == "Новое")
        check(messageRows(listOf(message, next).filter(removed::shows), emptySet()).single().first == next)
    }
}
