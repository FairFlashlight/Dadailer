package com.dadailer.messenger.model

const val CHUNK_BYTES = 500_000
const val FILE_LIMIT = 10_000_000
const val SHORT_LIMIT = 5_000_000
const val THUMBNAIL_LIMIT = 40_000
const val STORY_LIFETIME = 86_400_000L

data class Attachment(val name: String, val mime: String, val size: Int, val count: Int, val durationMs: Long = 0L,
                      val thumbnail: ByteArray? = null) {
    fun valid(kind: String): Boolean = name.isNotBlank() && name.length <= 180 && mime.isNotBlank() && mime.length <= 100 &&
        size in 1..attachmentLimit(kind) && count == chunkCount(size) &&
        (thumbnail == null || (kind in listOf("video", "circle") && thumbnail.size in 1..THUMBNAIL_LIMIT)) && when (kind) {
            "file" -> durationMs == 0L
            "photo" -> mime == "image/jpeg" && durationMs == 0L
            "video" -> mime.startsWith("video/") && durationMs > 0L
            "circle" -> mime.startsWith("video/") && durationMs in 1..30_000L
            "storyVideo" -> mime.startsWith("video/") && durationMs in 1..15_000L
            else -> false
        }
}
data class AttachmentDraft(val kind: String, val info: Attachment, val bytes: ByteArray)
data class Story(val id: String, val ownerId: String, val createdAt: Long, val kind: String, val attachment: Attachment) {
    fun active(now: Long) = createdAt > 0 && now - createdAt < STORY_LIFETIME
}
fun attachmentLimit(kind: String) = when (kind) {
    "circle", "storyVideo" -> SHORT_LIMIT
    "photo" -> 300_000
    else -> FILE_LIMIT
}
fun chunkCount(size: Int) = if (size <= 0) 0 else (size - 1) / CHUNK_BYTES + 1
fun chunkId(index: Int) = index.toString().padStart(2, '0')
fun chunkLength(size: Int, index: Int) = (size - index * CHUNK_BYTES).coerceIn(0, CHUNK_BYTES)
fun splitAttachment(bytes: ByteArray): List<ByteArray> = (0 until chunkCount(bytes.size)).map { i ->
    bytes.copyOfRange(i * CHUNK_BYTES, i * CHUNK_BYTES + chunkLength(bytes.size, i))
}
fun joinAttachment(info: Attachment, parts: List<ByteArray>): ByteArray {
    require(info.size in 1..FILE_LIMIT && info.count == chunkCount(info.size) && parts.size == info.count)
    val result = ByteArray(info.size)
    parts.forEachIndexed { index, bytes ->
        require(bytes.size == chunkLength(info.size, index)) { "Файл повреждён или загружен не полностью" }
        bytes.copyInto(result, index * CHUNK_BYTES)
    }
    return result
}

// Один кружок на автора, его истории идут от старой к новой. Свои — первыми.
fun storyGroups(stories: List<Story>, now: Long, uid: String): List<List<Story>> = stories
    .filter { it.active(now) }.distinctBy { it.id }.groupBy { it.ownerId }.values
    .map { it.sortedWith(compareBy<Story> { story -> story.createdAt }.thenBy { story -> story.id }) }
    .sortedWith(compareByDescending<List<Story>> { it.first().ownerId == uid }.thenByDescending { it.last().createdAt })
