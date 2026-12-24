package com.dadailer.messenger

import com.dadailer.messenger.model.Chat
import org.junit.Test

class GroupModelTest {
    @Test fun rolesAndPermissions() {
        val group = Chat("g", listOf("a", "b", "c"), "", 0, "Группа", ownerId = "a", adminIds = listOf("b"))
        check(group.isGroup && !group.isSaved)
        check(group.isOwner("a") && group.isAdmin("a"))
        check(!group.isOwner("b") && group.isAdmin("b"))
        check(!group.isAdmin("c") && !group.isAdmin("x"))
        check(group.role("a") == "Владелец")
        check(group.role("b") == "Администратор")
        check(group.role("c") == "Участник")
        check(group.canSend("c", "photo") && group.canSend("c", "voice"))
        check(group.canPin("c") && !group.canInvite("c"))
        check(group.canInvite("b"))
        val restricted = group.copy(allowText = false, allowPhotos = false, allowVoice = false, allowPins = false)
        check(!restricted.canSend("c"))
        check(!restricted.canSend("c", "photo") && !restricted.canSend("c", "voice"))
        check(!restricted.canPin("c"))
        check(restricted.canSend("a", "photo") && restricted.canSend("b", "voice") && restricted.canPin("b"))
        check(!restricted.canSend("x") && !restricted.canPin("x") && !restricted.canInvite("x"))
        val mediaRestricted = group.copy(allowPhotos = false, allowVoice = false, allowInvites = true)
        check(mediaRestricted.canSend("c") && !mediaRestricted.canSend("c", "photo") && !mediaRestricted.canSend("c", "voice"))
        check(mediaRestricted.canInvite("c"))
        val legacy = group.copy(ownerId = "", adminIds = emptyList())
        check(!legacy.isAdmin("a") && legacy.canSend("a") && legacy.canPin("a"))
        val alone = group.copy(participants = listOf("a"), adminIds = emptyList())
        check(alone.isGroup && !alone.isSaved && alone.isOwner("a"))
        val saved = Chat("saved_a", listOf("a"), "", 0)
        check(saved.isSaved && !saved.isGroup && saved.canSend("a") && !saved.canInvite("a"))
        val direct = Chat("a_b", listOf("a", "b"), "", 0)
        check(!direct.isGroup && !direct.isSaved && direct.canSend("b") && direct.canPin("b"))
        check(!direct.isAdmin("a"))
        check(!group.copy(participants = listOf("a", "c")).isAdmin("b"))
    }
}
