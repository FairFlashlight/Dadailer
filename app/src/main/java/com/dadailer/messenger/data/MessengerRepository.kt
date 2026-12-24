package com.dadailer.messenger.data

import com.dadailer.messenger.model.*
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.WriteBatch
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.SetOptions

// Вся работа с Firebase собрана в одном классе, отдельно от интерфейса.
class MessengerRepository {
    val auth = FirebaseAuth.getInstance()
    private val db = FirebaseFirestore.getInstance()
    private val users = db.collection("users")
    private val chats = db.collection("chats")
    private val usernames = db.collection("usernames")
    private val stories = db.collection("stories")

    fun authenticate(email: String, password: String, register: Boolean, done: (String?) -> Unit) {
        val task = if (register) auth.createUserWithEmailAndPassword(email, password)
                   else auth.signInWithEmailAndPassword(email, password)
        task.addOnCompleteListener { done(if (it.isSuccessful) null else errorText(it.exception)) }
    }

    fun resetPassword(email: String, done: (String?) -> Unit) {
        auth.sendPasswordResetEmail(email).addOnCompleteListener {
            done(if (it.isSuccessful) null else errorText(it.exception))
        }
    }

    private fun privateProfile(uid: String) = users.document(uid).collection("private").document("profile")

    private fun ownProfile(publicDoc: DocumentSnapshot, privateDoc: DocumentSnapshot?): UserProfile {
        val person = publicDoc.toProfile()
        return person.copy(
            bio = if (person.hideBio) privateDoc?.getString("bio").orEmpty() else person.bio,
            avatar = if (person.hideAvatar) privateDoc?.getBlob("avatar")?.toBytes() else person.avatar)
    }

    fun profile(uid: String, done: (UserProfile?, String?) -> Unit) {
        users.document(uid).get(Source.SERVER).addOnSuccessListener { doc ->
            if (!doc.exists()) done(null, null)
            else if (uid != auth.currentUser?.uid) done(doc.toProfile(), null)
            else privateProfile(uid).get(Source.SERVER).addOnSuccessListener { details ->
                done(ownProfile(doc, details), null)
            }.addOnFailureListener { done(null, errorText(it)) }
        }.addOnFailureListener { done(null, errorText(it)) }
    }

    fun listenOwnProfile(uid: String, done: (UserProfile?, String?) -> Unit): ListenerRegistration {
        var publicDoc: DocumentSnapshot? = null
        var privateDoc: DocumentSnapshot? = null
        fun publish() {
            val doc = publicDoc ?: return
            if (privateDoc != null && doc.exists()) done(ownProfile(doc, privateDoc), null)
        }
        val a = users.document(uid).addSnapshotListener { doc, error ->
            if (error != null) done(null, errorText(error)) else { publicDoc = doc; publish() }
        }
        val b = privateProfile(uid).addSnapshotListener { doc, error ->
            if (error != null) done(null, errorText(error)) else { privateDoc = doc; publish() }
        }
        return ListenerRegistration { a.remove(); b.remove() }
    }

    // Транзакция резервирует уникальный username и создаёт профиль одновременно.
    // getAfter в правилах Firestore проверяет обе записи как единое целое.
    fun createProfile(uid: String, username: String, name: String, done: (String?) -> Unit) {
        val profileRef = users.document(uid)
        val usernameRef = usernames.document(username)
        db.runTransaction { transaction ->
            val existingProfile = transaction.get(profileRef)
            if (existingProfile.exists()) return@runTransaction Unit
            if (transaction.get(usernameRef).exists()) throw IllegalStateException("Это имя пользователя уже занято")
            transaction.set(usernameRef, mapOf("uid" to uid))
            transaction.set(profileRef, mapOf(
                "uid" to uid, "username" to username, "displayName" to name,
                "createdAt" to FieldValue.serverTimestamp()
            ))
            Unit
        }.addOnSuccessListener { done(null) }.addOnFailureListener { done(errorText(it)) }
    }

    // Старые профили остаются совместимыми: новые поля добавляются при сохранении.
    fun changeProfile(uid: String, name: String, bio: String, avatar: ByteArray?, done: (String?) -> Unit) {
        if (name.isBlank() || name.length > 60 || bio.length > 250 ||
            (avatar != null && (avatar.isEmpty() || avatar.size > 40_000))) {
            done("Проверьте имя, описание и размер аватарки")
            return
        }
        updateProfile(uid, name, bio, avatar, null, null, done)
    }

    // Переносим скрытые поля в документ, доступный только владельцу.
    fun changePrivacy(uid: String, hideBio: Boolean, hideAvatar: Boolean, done: (String?) -> Unit) {
        updateProfile(uid, null, null, null, hideBio, hideAvatar, done)
    }

    private fun updateProfile(uid: String, name: String?, bio: String?, avatar: ByteArray?,
                              hideBio: Boolean?, hideAvatar: Boolean?, done: (String?) -> Unit) {
        val ref = users.document(uid)
        val details = privateProfile(uid)
        db.runTransaction { tx ->
            val publicDoc = tx.get(ref)
            val privateDoc = tx.get(details)
            val old = ownProfile(publicDoc, privateDoc)
            val nextBio = if (name != null) bio.orEmpty() else old.bio
            val nextAvatar = if (name != null) avatar else old.avatar
            val bioHidden = hideBio ?: old.hideBio
            val avatarHidden = hideAvatar ?: old.hideAvatar
            val publicChanges = mutableMapOf<String, Any>(
                "displayName" to (name ?: old.displayName), "hideBio" to bioHidden, "hideAvatar" to avatarHidden,
                "bio" to (if (bioHidden) FieldValue.delete() else nextBio),
                "avatar" to (if (!avatarHidden && nextAvatar != null) Blob.fromBytes(nextAvatar) else FieldValue.delete()))
            val privateChanges = mutableMapOf<String, Any>()
            if (bioHidden) privateChanges["bio"] = nextBio
            if (avatarHidden && nextAvatar != null) privateChanges["avatar"] = Blob.fromBytes(nextAvatar)
            tx.update(ref, publicChanges)
            tx.set(details, privateChanges)
            Unit
        }.addOnSuccessListener { done(null) }.addOnFailureListener { done(errorText(it)) }
    }

    private fun blocked(uid: String) = users.document(uid).collection("blocked")

    fun listenBlocked(uid: String, done: (Set<String>, String?) -> Unit): ListenerRegistration =
        blocked(uid).addSnapshotListener { snapshot, error ->
            if (error != null) done(emptySet(), errorText(error))
            else done(snapshot?.documents?.map { it.id }?.toSet().orEmpty(), null)
        }

    fun setBlocked(uid: String, other: String, value: Boolean, done: (String?) -> Unit) {
        val ref = blocked(uid).document(other)
        val task = if (value) ref.set(mapOf("createdAt" to FieldValue.serverTimestamp())) else ref.delete()
        task.addOnSuccessListener { done(null) }.addOnFailureListener { done(errorText(it)) }
    }

    // Подписки автоматически получают изменения из облачной базы.
    fun listenUsers(done: (List<UserProfile>, String?) -> Unit): ListenerRegistration =
        users.addSnapshotListener { snapshot, error ->
            if (error != null) done(emptyList(), errorText(error))
            else done(snapshot?.documents?.map { it.toProfile() }.orEmpty(), null)
        }

    fun listenChats(uid: String, done: (List<Chat>, String?) -> Unit): ListenerRegistration =
        chats.whereArrayContains("participants", uid).addSnapshotListener { snapshot, error ->
            if (error != null) done(emptyList(), errorText(error))
            else done(snapshot?.documents?.map { doc ->
                Chat(doc.id, (doc.get("participants") as? List<*>)?.filterIsInstance<String>().orEmpty(),
                    doc.getString("lastMessage").orEmpty(), doc.getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L, doc.getString("title").orEmpty(), doc.getString("lastMessageId").orEmpty(),
                    doc.getString("pinnedMessageId").orEmpty(), doc.getString("ownerId").orEmpty(),
                    (doc.get("adminIds") as? List<*>)?.filterIsInstance<String>().orEmpty(),
                    doc.getString("groupBio").orEmpty(), doc.getBlob("groupAvatar")?.toBytes(),
                    doc.getBoolean("allowText") ?: true, doc.getBoolean("allowPhotos") ?: true,
                    doc.getBoolean("allowVoice") ?: true, doc.getBoolean("allowPins") ?: true,
                    doc.getBoolean("allowInvites") ?: false)
            }?.sortedByDescending { it.updatedAt }.orEmpty(), null)
        }

    fun openSaved(uid: String, done: (String?, String?) -> Unit) {
        val id = Chat.savedId(uid)
        val ref = chats.document(id)
        db.runTransaction { tx ->
            val existing = tx.get(ref)
            if (!existing.exists()) tx.set(ref, mapOf("participants" to listOf(uid),
                "lastMessage" to "", "updatedAt" to FieldValue.serverTimestamp()))
            else if (existing.get("participants") != listOf(uid)) throw IllegalStateException("Некорректный чат Избранное")
            id
        }.addOnSuccessListener { done(it, null) }.addOnFailureListener { done(null, errorText(it)) }
    }

    private fun preferences(uid: String) = users.document(uid).collection("chatPreferences")

    fun listenPreferences(uid: String, done: (Map<String, ChatPreferences>, String?) -> Unit): ListenerRegistration =
        preferences(uid).addSnapshotListener { snapshot, error ->
            if (error != null) done(emptyMap(), errorText(error))
            else done(snapshot?.documents?.associate { doc ->
                doc.id to ChatPreferences(doc.getBoolean("archived") ?: false,
                    (doc.get("hiddenIds") as? List<*>)?.filterIsInstance<String>()?.toSet().orEmpty(),
                    doc.getBoolean("removed") ?: false, doc.getString("removedLastMessageId").orEmpty(),
                    doc.getTimestamp("clearedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L)
            }.orEmpty(), null)
        }

    fun archiveChat(uid: String, chatId: String, archived: Boolean, done: (String?) -> Unit) {
        preferences(uid).document(chatId).set(mapOf("archived" to archived), SetOptions.merge())
            .addOnSuccessListener { done(null) }.addOnFailureListener { done(errorText(it)) }
    }

    fun removeChat(uid: String, chatId: String, done: (String?) -> Unit) {
        val ref = preferences(uid).document(chatId)
        db.runTransaction { tx ->
            val chat = tx.get(chats.document(chatId))
            tx.set(ref, mapOf("removed" to true, "archived" to false,
                "removedLastMessageId" to chat.getString("lastMessageId").orEmpty(),
                "clearedAt" to FieldValue.serverTimestamp()), SetOptions.merge())
            Unit
        }.addOnSuccessListener { done(null) }.addOnFailureListener { done(errorText(it)) }
    }

    fun restoreChat(uid: String, chatId: String, done: (String?) -> Unit) {
        preferences(uid).document(chatId).set(mapOf("removed" to false, "archived" to false), SetOptions.merge())
            .addOnSuccessListener { done(null) }.addOnFailureListener { done(errorText(it)) }
    }

    fun hideMessage(uid: String, chatId: String, messageId: String, done: (String?) -> Unit) {
        preferences(uid).document(chatId).set(mapOf("hiddenIds" to FieldValue.arrayUnion(messageId)), SetOptions.merge())
            .addOnSuccessListener { done(null) }.addOnFailureListener { done(errorText(it)) }
    }

    // Каждый закреп — отдельный документ. Старый одиночный закреп тоже читается.
    fun setPinned(chatId: String, messageId: String, pinned: Boolean, done: (String?) -> Unit) {
        val chat = chats.document(chatId)
        val ref = chat.collection("pins").document(messageId)
        db.runTransaction { tx ->
            val parent = tx.get(chat)
            if (pinned) tx.set(ref, mapOf("createdAt" to FieldValue.serverTimestamp()))
            else {
                tx.delete(ref)
                if (parent.getString("pinnedMessageId") == messageId) tx.update(chat, "pinnedMessageId", "")
            }
            Unit
        }.addOnSuccessListener { done(null) }.addOnFailureListener { done(errorText(it)) }
    }

    fun listenPinIds(chatId: String, done: (List<String>, String?) -> Unit): ListenerRegistration {
        val chat = chats.document(chatId)
        var legacy = ""
        var ids = emptyList<String>()
        fun publish() = done((ids + listOf(legacy)).filter { it.isNotBlank() }.distinct(), null)
        val parent = chat.addSnapshotListener { doc, error ->
            if (error != null) done(emptyList(), errorText(error))
            else { legacy = doc?.getString("pinnedMessageId").orEmpty(); publish() }
        }
        val pins = chat.collection("pins").orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                if (error != null) done(emptyList(), errorText(error))
                else { ids = snapshot?.documents?.map { it.id }.orEmpty(); publish() }
            }
        return ListenerRegistration { parent.remove(); pins.remove() }
    }

    // История загружается порциями с курсором, без ограничения в 200 сообщений.
    fun historyPage(chatId: String, after: DocumentSnapshot?, clearedAt: Long = 0L, done: (List<Message>, DocumentSnapshot?, Boolean, String?) -> Unit) {
        var query: Query = chats.document(chatId).collection("messages")
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(40)
        if (clearedAt > 0L) query = query.whereGreaterThan("createdAt", com.google.firebase.Timestamp(java.util.Date(clearedAt)))
        if (after != null) query = query.startAfter(after)
        query.get(Source.SERVER).addOnSuccessListener { result ->
            done(result.documents.map { it.toMessage() }, result.documents.lastOrNull(), result.size() < 40, null)
        }.addOnFailureListener { done(emptyList(), after, false, errorText(it)) }
    }

    fun listenPinned(chatId: String, messageId: String, done: (Message?, String?) -> Unit): ListenerRegistration =
        chats.document(chatId).collection("messages").document(messageId).addSnapshotListener { doc, error ->
            if (error != null) done(null, errorText(error))
            else done(doc?.takeIf { it.exists() }?.toMessage(), null)
        }

    // Одинаковая пара пользователей получает один и тот же идентификатор чата.
    fun openChat(uid: String, other: String, done: (String?, String?) -> Unit) {
        val members = listOf(uid, other).sorted()
        val id = members.joinToString("_")
        val ref = chats.document(id)
        db.runTransaction { transaction ->
            if (!transaction.get(ref).exists()) {
                transaction.set(ref, mapOf("participants" to members, "lastMessage" to "",
                    "updatedAt" to FieldValue.serverTimestamp()))
            }
            id
        }.addOnSuccessListener { done(it, null) }.addOnFailureListener { done(null, errorText(it)) }
    }

    fun listenMessages(chatId: String, limit: Long, clearedAt: Long = 0L, done: (List<Message>, String?) -> Unit): ListenerRegistration {
        var query: Query = chats.document(chatId).collection("messages").orderBy("createdAt", Query.Direction.DESCENDING)
        if (clearedAt > 0L) query = query.whereGreaterThan("createdAt", com.google.firebase.Timestamp(java.util.Date(clearedAt)))
        return query.limit(limit).addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (error != null) done(emptyList(), errorText(error))
            else done(snapshot?.documents?.map { it.toMessage() }?.reversed().orEmpty(), null)
        }
    }

    // Создатель новой группы становится владельцем.
    fun createGroup(uid: String, title: String, others: List<String>, done: (String?, String?) -> Unit) {
        val ref = chats.document()
        ref.set(mapOf("participants" to (others + uid).distinct(), "title" to title,
            "lastMessage" to "", "updatedAt" to FieldValue.serverTimestamp(),
            "ownerId" to uid, "adminIds" to emptyList<String>()))
            .addOnSuccessListener { done(ref.id, null) }.addOnFailureListener { done(null, errorText(it)) }
    }

    fun updateGroup(chatId: String, title: String, bio: String, avatar: ByteArray?,
                    text: Boolean, photos: Boolean, voice: Boolean, pins: Boolean, invites: Boolean,
                    done: (String?) -> Unit) {
        val changes = mapOf<String, Any>("title" to title.trim(), "groupBio" to bio.trim(),
            "groupAvatar" to (avatar?.let { Blob.fromBytes(it) } ?: FieldValue.delete()),
            "allowText" to text, "allowPhotos" to photos, "allowVoice" to voice,
            "allowPins" to pins, "allowInvites" to invites)
        chats.document(chatId).update(changes).addOnSuccessListener { done(null) }
            .addOnFailureListener { done(errorText(it)) }
    }

    fun changeGroupMember(chatId: String, member: String, add: Boolean, done: (String?) -> Unit) {
        val change = if (add) FieldValue.arrayUnion(member) else FieldValue.arrayRemove(member)
        chats.document(chatId).update("participants", change).addOnSuccessListener { done(null) }
            .addOnFailureListener { done(errorText(it)) }
    }

    fun changeGroupAdmin(chatId: String, member: String, promote: Boolean, done: (String?) -> Unit) {
        val change = if (promote) FieldValue.arrayUnion(member) else FieldValue.arrayRemove(member)
        chats.document(chatId).update("adminIds", change).addOnSuccessListener { done(null) }
            .addOnFailureListener { done(errorText(it)) }
    }

    fun listenGroupAccess(chatId: String, removed: () -> Unit): ListenerRegistration =
        chats.document(chatId).addSnapshotListener { doc, error ->
            if (error?.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                (doc != null && !doc.metadata.isFromCache && !doc.exists())) removed()
        }

    // Атомарно записываем сообщение и обновляем список чатов.
    fun send(chatId: String, uid: String, text: String, kind: String = "text",
             media: ByteArray? = null, reply: String = "", done: (String?) -> Unit) {
        if (media != null && media.size > 300_000) { done("Вложение слишком большое"); return }
        val chat = chats.document(chatId)
        val message = chat.collection("messages").document()
        val data = mutableMapOf<String, Any>("senderId" to uid, "text" to text,
            "createdAt" to FieldValue.serverTimestamp(), "read" to false, "kind" to kind, "reply" to reply)
        if (media != null) data["media"] = Blob.fromBytes(media)
        val preview = when (kind) { "photo" -> "Фотография"; "voice" -> "Голосовое сообщение"; else -> text }
        val batch = db.batch()
        batch.set(message, data)
        batch.update(chat, mapOf("lastMessage" to preview, "lastMessageId" to message.id,
            "updatedAt" to FieldValue.serverTimestamp()))
        batch.commit().addOnSuccessListener { done(null) }.addOnFailureListener { done(sendErrorText(it)) }
    }

    // Альбом: отдельные документы с общим идентификатором, один атомарный пакет.
    fun sendPhotos(chatId: String, uid: String, photos: List<ByteArray>, reply: String, done: (String?) -> Unit) {
        if (photos.size !in 1..10 || photos.any { it.size !in 1..300_000 }) {
            done("Можно отправить от 1 до 10 фотографий до 300 КБ каждая"); return
        }
        val chat = chats.document(chatId)
        val messages = chat.collection("messages")
        val prefix = messages.document().id
        val batch = db.batch()
        var lastId = ""
        photos.forEachIndexed { index, bytes ->
            val ref = messages.document(prefix + "_" + index.toString().padStart(2, '0'))
            val data = mutableMapOf<String, Any>("senderId" to uid, "text" to "", "kind" to "photo",
                "media" to Blob.fromBytes(bytes), "reply" to if (index == 0) reply else "",
                "read" to false, "createdAt" to FieldValue.serverTimestamp())
            if (photos.size > 1) {
                data["albumId"] = prefix
                data["albumIndex"] = index
            }
            batch.set(ref, data)
            lastId = ref.id
        }
        batch.update(chat, mapOf("lastMessage" to if (photos.size > 1) "Фотоальбом (${photos.size})" else "Фотография", "lastMessageId" to lastId,
            "updatedAt" to FieldValue.serverTimestamp()))
        batch.commit().addOnSuccessListener { done(null) }.addOnFailureListener { done(sendErrorText(it)) }
    }

    // Изменяем или удаляем только своё сообщение. Если оно последнее, обновляем и превью.
    fun changeMessage(chatId: String, message: Message, newText: String?, done: (String?) -> Unit) {
        val chat = chats.document(chatId)
        val ref = chat.collection("messages").document(message.id)
        db.runTransaction { tx ->
            val current = tx.get(ref)
            val parent = tx.get(chat)
            if (!current.exists()) throw IllegalStateException("Сообщение уже удалено")
            val actor = auth.currentUser?.uid.orEmpty()
            val admins = (parent.get("adminIds") as? List<*>)?.filterIsInstance<String>().orEmpty()
            val moderator = !parent.getString("title").isNullOrEmpty() &&
                (actor == parent.getString("ownerId") || actor in admins)
            if (current.getString("senderId") != actor && (newText != null || !moderator))
                throw IllegalStateException("Нет прав на это сообщение")
            val lastId = parent.getString("lastMessageId")
            val isLast = lastId == message.id || (lastId == null &&
                parent.getTimestamp("updatedAt") == current.getTimestamp("createdAt") &&
                parent.getString("lastMessage") == current.getString("text"))
            if (newText == null) {
                val count = current.getLong("chunkCount")?.toInt()?.coerceIn(0, 20) ?: 0
                repeat(count) { tx.delete(ref.collection("chunks").document(chunkId(it))) }
                tx.delete(ref); tx.delete(chat.collection("pins").document(message.id))
            }
            else tx.update(ref, mapOf("text" to newText, "edited" to true))
            if (isLast) tx.update(chat, mapOf("lastMessage" to (newText ?: "Сообщение удалено"),
                "lastMessageId" to message.id, "updatedAt" to FieldValue.serverTimestamp()))
            Unit
        }.addOnSuccessListener { done(null) }.addOnFailureListener { done(errorText(it)) }
    }

    fun markRead(chatId: String, messages: List<Message>, uid: String) {
        val unread = messages.filter { it.senderId != uid && !it.read && !it.pending }
        if (unread.isEmpty()) return
        val batch = db.batch()
        unread.forEach { batch.update(chats.document(chatId).collection("messages").document(it.id), "read", true) }
        batch.commit()
    }

    private fun DocumentSnapshot.toMessage() = Message(id, getString("senderId").orEmpty(), getString("text").orEmpty(),
        getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()?.time ?: 0L,
        getBoolean("read") ?: false, metadata.hasPendingWrites(), getString("kind") ?: "text",
        getBlob("media")?.toBytes(), getString("reply").orEmpty(), getBoolean("edited") ?: false,
        getString("albumId").orEmpty(), getLong("albumIndex")?.toInt() ?: 0, toAttachment())

    private fun DocumentSnapshot.toAttachment(): Attachment? {
        val name = getString("fileName") ?: return null
        val size = getLong("fileSize") ?: return null
        val count = getLong("chunkCount") ?: return null
        if (size !in 1L..FILE_LIMIT.toLong() || count !in 1L..20L) return null
        return Attachment(name, getString("mimeType").orEmpty(), size.toInt(), count.toInt(), getLong("durationMs") ?: 0L,
            getBlob("thumbnail")?.toBytes()?.takeIf { it.size in 1..THUMBNAIL_LIMIT })
    }

    private fun attachmentFields(info: Attachment): Map<String, Any> = mapOf(
        "fileName" to info.name, "mimeType" to info.mime, "fileSize" to info.size,
        "chunkCount" to info.count, "durationMs" to info.durationMs) +
        (info.thumbnail?.let { mapOf("thumbnail" to Blob.fromBytes(it)) } ?: emptyMap())

    private fun writeChunks(batch: WriteBatch, ref: DocumentReference, bytes: ByteArray) {
        splitAttachment(bytes).forEachIndexed { i, part ->
            batch.set(ref.collection("chunks").document(chunkId(i)), mapOf("index" to i, "data" to Blob.fromBytes(part)))
        }
    }

    // Метаданные и части файла записываются одним атомарным пакетом.
    fun sendAttachment(chatId: String, uid: String, draft: AttachmentDraft, reply: String, done: (String?) -> Unit) {
        if (draft.kind !in listOf("file", "video", "circle") || !draft.info.valid(draft.kind) || draft.bytes.size != draft.info.size) {
            done("Недопустимый размер или формат вложения"); return
        }
        val chat = chats.document(chatId)
        val ref = chat.collection("messages").document()
        val batch = db.batch()
        batch.set(ref, attachmentFields(draft.info) + mapOf("senderId" to uid, "text" to "", "kind" to draft.kind,
            "read" to false, "reply" to reply, "createdAt" to FieldValue.serverTimestamp()))
        writeChunks(batch, ref, draft.bytes)
        val preview = when (draft.kind) { "video" -> "Видео"; "circle" -> "Видеокружок"; else -> "Файл: ${draft.info.name}" }
        batch.update(chat, mapOf("lastMessage" to preview, "lastMessageId" to ref.id, "updatedAt" to FieldValue.serverTimestamp()))
        batch.commit().addOnSuccessListener { done(null) }.addOnFailureListener { done(sendErrorText(it)) }
    }

    private fun readChunks(ref: DocumentReference, info: Attachment, done: (ByteArray?, String?) -> Unit) {
        if (info.size !in 1..FILE_LIMIT || info.count != chunkCount(info.size)) { done(null, "Неверные метаданные файла"); return }
        // Только по запросу, с сервера: проверяются текущие права доступа.
        val tasks = (0 until info.count).map { ref.collection("chunks").document(chunkId(it)).get(Source.SERVER) }
        Tasks.whenAllSuccess<DocumentSnapshot>(tasks).addOnSuccessListener { docs ->
            try {
                val parts = docs.sortedBy { it.id }.mapIndexed { i, doc ->
                    check(doc.id == chunkId(i) && doc.getLong("index") == i.toLong()) { "Не хватает части файла" }
                    doc.getBlob("data")?.toBytes() ?: error("Не хватает части файла")
                }
                done(joinAttachment(info, parts), null)
            } catch (e: Exception) { done(null, errorText(e)) }
        }.addOnFailureListener { done(null, errorText(it)) }
    }

    fun loadAttachment(chatId: String, message: Message, done: (ByteArray?, String?) -> Unit) {
        val info = message.attachment
        if (info == null || !info.valid(message.kind)) { done(null, "Файл недоступен"); return }
        readChunks(chats.document(chatId).collection("messages").document(message.id), info, done)
    }

    // Для старых видео: только автор может один раз добавить отсутствующую обложку.
    fun saveVideoThumbnail(chatId: String, message: Message, bytes: ByteArray) {
        if (message.kind !in listOf("video", "circle") || message.attachment?.thumbnail != null ||
            bytes.size !in 1..THUMBNAIL_LIMIT) return
        chats.document(chatId).collection("messages").document(message.id)
            .update("thumbnail", Blob.fromBytes(bytes))
    }

    fun publishStory(uid: String, draft: AttachmentDraft, done: (String?) -> Unit) {
        if (draft.kind !in listOf("photo", "storyVideo") || !draft.info.valid(draft.kind) || draft.bytes.size != draft.info.size) {
            done("Недопустимая история"); return
        }
        val ref = stories.document()
        val batch = db.batch()
        batch.set(ref, attachmentFields(draft.info) + mapOf("ownerId" to uid, "kind" to draft.kind,
            "createdAt" to FieldValue.serverTimestamp()))
        writeChunks(batch, ref, draft.bytes)
        batch.commit().addOnSuccessListener { done(null) }.addOnFailureListener { done(errorText(it)) }
    }

    fun listenStories(done: (List<Story>, String?) -> Unit): ListenerRegistration {
        val since = com.google.firebase.Timestamp(java.util.Date(System.currentTimeMillis() - STORY_LIFETIME))
        return stories.whereGreaterThan("createdAt", since).orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(100).addSnapshotListener { snap, error ->
                if (error != null) done(emptyList(), errorText(error))
                else done(snap?.documents?.mapNotNull { it.toStory() }.orEmpty(), null)
            }
    }

    private fun DocumentSnapshot.toStory(): Story? {
        val info = toAttachment() ?: return null
        val kind = getString("kind") ?: return null
        if (kind !in listOf("photo", "storyVideo") || !info.valid(kind)) return null
        return Story(id, getString("ownerId").orEmpty(), getTimestamp("createdAt")?.toDate()?.time ?: 0L, kind, info)
    }

    fun loadStory(story: Story, done: (ByteArray?, String?) -> Unit) {
        if (!story.active(System.currentTimeMillis())) { done(null, "История уже истекла"); return }
        readChunks(stories.document(story.id), story.attachment, done)
    }

    fun deleteStory(story: Story, done: (String?) -> Unit) {
        val ref = stories.document(story.id)
        val batch = db.batch()
        repeat(story.attachment.count.coerceIn(0, 20)) { batch.delete(ref.collection("chunks").document(chunkId(it))) }
        batch.delete(ref)
        batch.commit().addOnSuccessListener { done(null) }.addOnFailureListener { done(errorText(it)) }
    }

    // Без платного TTL: владелец очищает свои истёкшие истории при открытии раздела.
    fun cleanExpiredStories(uid: String) {
        stories.whereEqualTo("ownerId", uid).get(Source.SERVER).addOnSuccessListener { snap ->
            snap.documents.mapNotNull { it.toStory() }.filter { !it.active(System.currentTimeMillis()) && it.createdAt > 0L }
                .forEach { deleteStory(it) {} }
        }
    }

    private fun DocumentSnapshot.toProfile() = UserProfile(id, getString("username").orEmpty(),
        getString("displayName").orEmpty(), getString("bio").orEmpty(), getBlob("avatar")?.toBytes(),
        getBoolean("hideBio") ?: false, getBoolean("hideAvatar") ?: false)

    private fun sendErrorText(error: Exception): String =
        if (error is com.google.firebase.firestore.FirebaseFirestoreException &&
            error.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED)
            "Отправка недоступна: возможно, чат заблокирован или ограничены права группы. Проверьте также правила Firebase."
        else errorText(error)

    private fun errorText(error: Exception?): String {
        val message = error?.localizedMessage.orEmpty()
        return when {
            message.contains("PERMISSION_DENIED", true) -> "Нет доступа. Проверьте правила Firestore."
            message.contains("network", true) || message.contains("UNAVAILABLE", true) -> "Ошибка сети. Проверьте интернет."
            else -> message.ifBlank { "Не удалось выполнить операцию" }
        }
    }
}
