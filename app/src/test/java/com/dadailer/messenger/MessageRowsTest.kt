package com.dadailer.messenger

import com.dadailer.messenger.model.*
import org.junit.Assert.*
import org.junit.Test

class MessageRowsTest {
    private fun photo(id: String, index: Int, album: String = "album", sender: String = "a") =
        Message(id, sender, "", 1L, false, false, kind = "photo", albumId = album, albumIndex = index)
    private val text = Message("text", "a", "hello", 2L, false, false)

    @Test fun photosShareOneRowInSelectionOrder() {
        val rows = messageRows(listOf(photo("p2", 2), photo("p0", 0), photo("p1", 1), text), emptySet())
        assertEquals(2, rows.size)
        assertTrue(rows.first().isAlbum)
        assertEquals(listOf("p0", "p1", "p2"), rows.first().messages.map { it.id })
        assertEquals(text, rows.last().first)
    }

    @Test fun hidingOnePhotoDoesNotHideTheOthers() {
        val rows = messageRows(listOf(photo("p0", 0), photo("p1", 1), photo("p2", 2)), setOf("p1"))
        assertEquals(listOf("p0", "p2"), rows.single().messages.map { it.id })
    }

    @Test fun oldPhotosAndDifferentAlbumsStaySeparate() {
        val rows = messageRows(listOf(photo("old1", 0, ""), photo("old2", 1, ""),
            photo("p0", 0, "first"), photo("p1", 0, "second")), emptySet())
        assertEquals(4, rows.size)
        assertTrue(rows.none { it.isAlbum })
    }

    @Test fun albumsFromDifferentSendersAreNotMerged() {
        assertEquals(2, messageRows(listOf(photo("a0", 0), photo("b0", 0, sender = "b")), emptySet()).size)
    }

    @Test fun partialAlbumKeepsStableKeyAndEmptyHistoryIsSafe() {
        val first = photo("p0", 0)
        val second = photo("p1", 1)
        val full = messageRows(listOf(first, second), emptySet()).single()
        val partial = messageRows(listOf(first, second), setOf(first.id)).single()
        assertEquals(full.key, partial.key)
        assertFalse(partial.isAlbum)
        assertTrue(messageRows(listOf(first, second), setOf(first.id, second.id)).isEmpty())
        assertTrue(messageRows(emptyList(), emptySet()).isEmpty())
    }
}
