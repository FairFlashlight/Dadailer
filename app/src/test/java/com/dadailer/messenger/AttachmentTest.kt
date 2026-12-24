package com.dadailer.messenger

import com.dadailer.messenger.model.*
import org.junit.Test

class AttachmentTest {
    @Test fun thumbnailLimits() {
        val video = Attachment("v.mp4", "video/mp4", 500_000, 1, 2000)
        check(video.valid("video")) // старые сообщения
        check(video.copy(thumbnail = ByteArray(THUMBNAIL_LIMIT)).valid("video"))
        check(video.copy(thumbnail = ByteArray(1)).valid("circle"))
        check(!video.copy(thumbnail = ByteArray(THUMBNAIL_LIMIT + 1)).valid("video"))
        check(!video.copy(thumbnail = ByteArray(0)).valid("video"))
        check(!video.copy(thumbnail = ByteArray(1)).valid("storyVideo"))
        check(!Attachment("x.pdf", "application/pdf", 1, 1, thumbnail = ByteArray(1)).valid("file"))
    }
    @Test fun splitJoinAndLimits() {
        for (size in listOf(1, 499_999, 500_000, 500_001, 1_000_000, 5_000_000, 10_000_000)) {
            val bytes = ByteArray(size) { (it % 251).toByte() }
            val info = Attachment("test.pdf", "application/pdf", size, chunkCount(size))
            val chunks = splitAttachment(bytes)
            check(info.valid("file"))
            check(chunks.size == info.count)
            check(chunks.all { it.size in 1..CHUNK_BYTES })
            check(joinAttachment(info, chunks).contentEquals(bytes))
        }
        val file = Attachment("test.pdf", "application/pdf", 500_001, 2)
        check(runCatching { joinAttachment(file, listOf(ByteArray(500_000))) }.isFailure)
        check(runCatching { joinAttachment(file, listOf(ByteArray(500_000), ByteArray(2))) }.isFailure)
        check(!file.copy(size = 10_000_001, count = 21).valid("file"))
        check(!file.copy(count = 1).valid("file"))
        check(!file.copy(name = "").valid("file"))
        check(chunkId(0) == "00" && chunkId(19) == "19")
        val video = Attachment("video.mp4", "video/mp4", 5_000_000, 10, 30_000)
        check(video.valid("circle"))
        check(!video.copy(durationMs = 30_001).valid("circle"))
        check(!video.copy(size = 5_000_001, count = 11).valid("circle"))
        check(video.copy(durationMs = 15_000).valid("storyVideo"))
        check(!video.copy(durationMs = 15_001).valid("storyVideo"))
        check(!video.copy(mime = "application/pdf").valid("video"))
        check(!video.copy(durationMs = 0).valid("video"))
        val photo = Attachment("story.jpg", "image/jpeg", 300_000, 1)
        check(photo.valid("photo"))
        check(!photo.copy(size = 300_001).valid("photo"))
        val story = Story("s", "a", 1000, "photo", photo)
        check(story.active(1000 + STORY_LIFETIME - 1))
        check(!story.active(1000 + STORY_LIFETIME))
        val message = Message("f", "a", "", 1000, false, false, "file", attachment = file)
        check(historyMatches(message, "Файлы", "test.pdf", "A"))
        check(!historyMatches(message, "Видео", "", "A"))
        check(historyMatches(message.copy(kind = "circle", attachment = video), "Видео", "", "A"))
        val group = Chat("g", listOf("a", "b"), "", 0, "Группа", ownerId = "a", allowPhotos = false)
        for (kind in listOf("file", "video", "circle")) {
            check(!group.canSend("b", kind))
            check(group.canSend("a", kind))
        }
        check(group.canSend("b", "text"))
    }
}
