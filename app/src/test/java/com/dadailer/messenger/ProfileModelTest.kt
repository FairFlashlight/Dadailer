package com.dadailer.messenger

import com.dadailer.messenger.model.UserProfile
import org.junit.Assert.*
import org.junit.Test

class ProfileModelTest {
    @Test
    fun oldProfileHasDefaultDetails() {
        val profile = UserProfile("uid", "username", "Name")
        assertEquals("", profile.bio)
        assertNull(profile.avatar)
    }

    @Test
    fun profileChangesPreserveIdentity() {
        val old = UserProfile("uid", "username", "Name")
        val updated = old.copy(displayName = "New name", bio = "About", avatar = byteArrayOf(1, 2))
        assertEquals(old.uid, updated.uid)
        assertEquals(old.username, updated.username)
        assertArrayEquals(byteArrayOf(1, 2), updated.avatar)
        assertNull(updated.copy(avatar = null).avatar)
    }
}
