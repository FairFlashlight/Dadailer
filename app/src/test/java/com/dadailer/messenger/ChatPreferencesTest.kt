package com.dadailer.messenger

import com.dadailer.messenger.model.Chat
import com.dadailer.messenger.model.ChatPreferences
import com.dadailer.messenger.model.orDefault
import org.junit.Assert.*
import org.junit.Test

class ChatPreferencesTest {
    private val chat = Chat("chat", listOf("a", "b"), "Текст", 10L, lastMessageId = "msg")

    @Test fun savedChatHasOneParticipant() {
        assertTrue(Chat(Chat.savedId("a"), listOf("a"), "", 0L).isSaved)
        assertFalse(chat.isSaved)
        assertNotEquals(Chat.savedId("a"), Chat.savedId("b"))
    }

    @Test fun hiddenLastMessageDoesNotAppearInPreview() {
        assertEquals("Сообщение скрыто у вас", ChatPreferences(hiddenIds = setOf("msg")).preview(chat))
        assertEquals("Текст", ChatPreferences(hiddenIds = setOf("other")).preview(chat))
        assertEquals("Откройте переписку", ChatPreferences(hiddenIds = setOf("msg")).preview(chat.copy(lastMessageId = "")))
    }

    @Test fun oldChatsUseDefaultPreferences() {
        val preferences: ChatPreferences? = null
        assertFalse(preferences.orDefault().archived)
        assertTrue(preferences.orDefault().hiddenIds.isEmpty())
        assertEquals("Текст", preferences.orDefault().preview(chat))
    }
}
