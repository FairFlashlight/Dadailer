package com.dadailer.messenger.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dadailer.messenger.data.MessengerRepository
import com.dadailer.messenger.model.UserProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun Avatar(name: String, size: Int = 48, avatar: ByteArray? = null) {
    val image = remember(avatar) {
        avatar?.let { bytes -> runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            require(bounds.outWidth in 1..2048 && bounds.outHeight in 1..2048)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 320) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
        }.getOrNull() }
    }
    Surface(Modifier.size(size.dp), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        if (image != null) Image(image, contentDescription = tr("Аватар: {0}" , name),
            modifier = Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
        else Box(contentAlignment = Alignment.Center) {
            Text(name.take(1).uppercase(Locale.ROOT).ifBlank { "?" }, fontSize = (size / 2).sp,
                fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

@Composable
internal fun ProfileScreen(repository: MessengerRepository, me: UserProfile, changed: (UserProfile) -> Unit) {
    var name by rememberSaveable(me.uid) { mutableStateOf(me.displayName) }
    var bio by rememberSaveable(me.uid) { mutableStateOf(me.bio) }
    var avatar by remember(me.uid) { mutableStateOf(me.avatar) }
    var error by remember { mutableStateOf<String?>(null) }
    var notice by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var processing by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val camera = rememberCameraCapture(256, 40_000,
        onProcessing = { processing = it; if (it) { error = null; notice = "" } },
        onPhoto = { avatar = it; notice = "" }, onError = { error = it })
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            processing = true; error = null; notice = ""
            try {
                avatar = withContext(Dispatchers.IO) { compressPhoto(context, uri, 256, 40_000) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.localizedMessage ?: tr("Не удалось открыть фотографию") }
            finally { processing = false }
        }
    }
    val busy = saving || processing
    val dirty = name.trim() != me.displayName || bio.trim() != me.bio || !avatar.contentEquals(me.avatar)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(name, 112, avatar)
        Spacer(Modifier.height(12.dp))
        Text(name.ifBlank { me.displayName }, style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text("@${me.username}", color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Arrangement.Center) {
            PhotoSourceButton(if (avatar == null) tr("Добавить фото") else tr("Сменить фото"),
                enabled = !busy, gallery = { gallery.launch("image/*") }, camera = camera)
            if (avatar != null) TextButton(onClick = { avatar = null; notice = ""; error = null }, enabled = !busy) {
                Text(tr("Удалить"), color = MaterialTheme.colorScheme.error)
            }
        }
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(name, { name = it.take(60); notice = "" }, label = { Text(tr("Отображаемое имя")) },
            modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !busy)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(bio, { bio = it.take(250); notice = "" }, label = { Text(tr("О себе")) },
            modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 5, enabled = !busy,
            supportingText = { Text("${bio.length}/250") })
        Text(tr("Имя и username видны авторизованным пользователям. Видимость аватарки и описания меняется в настройках конфиденциальности."),
            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 8.dp)) }
        if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(vertical = 8.dp))
        Spacer(Modifier.height(12.dp))
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Button(onClick = {
            saving = true; error = null; notice = ""
            val updated = me.copy(displayName = name.trim(), bio = bio.trim(), avatar = avatar)
            repository.changeProfile(me.uid, updated.displayName, updated.bio, updated.avatar) { failure ->
                saving = false; error = failure
                if (failure == null) {
                    name = updated.displayName; bio = updated.bio
                    changed(updated); notice = tr("Профиль сохранён")
                }
            }
        }, enabled = !busy && name.isNotBlank() && dirty, modifier = Modifier.fillMaxWidth()) {
            Text(if (saving) tr("Сохранение…") else if (processing) tr("Обработка фото…") else tr("Сохранить профиль"))
        }
    }
}

@Composable
internal fun PublicProfileDialog(person: UserProfile, close: () -> Unit) {
    AlertDialog(onDismissRequest = close, title = { Text(tr("Профиль")) }, text = {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Avatar(person.displayName, 104, person.avatar)
            Spacer(Modifier.height(12.dp))
            Text(person.displayName, style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text("@${person.username}", color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(20.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            Text(tr("О себе"), modifier = Modifier.fillMaxWidth(), fontWeight = FontWeight.Bold)
            Text(person.bio.ifBlank { tr("Пользователь пока ничего не рассказал о себе.") },
                modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }, confirmButton = { TextButton(onClick = close) { Text(tr("Закрыть")) } })
}
