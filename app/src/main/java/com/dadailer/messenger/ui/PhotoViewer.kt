package com.dadailer.messenger.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.dadailer.messenger.data.MessengerRepository
import com.dadailer.messenger.model.Message
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal data class PhotoSelection(val photos: List<Message>, val selectedId: String)

@Composable
internal fun PhotoViewer(selection: PhotoSelection, repository: MessengerRepository, uid: String, close: () -> Unit) {
    if (selection.photos.isEmpty()) return
    var index by remember(selection) { mutableIntStateOf(selection.photos.indexOfFirst { it.id == selection.selectedId }.coerceAtLeast(0)) }
    val photo = selection.photos[index]
    val bytes = photo.media ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var pendingSave by remember { mutableStateOf<ByteArray?>(null) }
    var controls by remember { mutableStateOf(true) }
    var crop by remember(photo.id) { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        val data = pendingSave; pendingSave = null
        if (uri != null && data != null) scope.launch {
            busy = true
            status = try {
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(data) } ?: error(tr("Нет доступа к файлу")) }
                tr("Фотография сохранена")
            } catch (_: Exception) { tr("Не удалось сохранить фотографию") }
            finally { busy = false }
        }
    }
    MediaDialog(close = close) {
        ZoomPhoto(bytes, Modifier.fillMaxSize(), crop, tap = { controls = !controls },
            previous = if (index > 0) ({ index-- }) else null,
            next = if (index < selection.photos.lastIndex) ({ index++ }) else null)
        if (controls || busy || status.isNotBlank()) {
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha = .55f)).safeDrawingPadding(), verticalAlignment = Alignment.CenterVertically) {
                MediaTextButton(tr("‹ Назад"), click = close)
                Text("${index + 1} / ${selection.photos.size}", Modifier.weight(1f), color = Color.White)
                MediaTextButton(if (crop) tr("Целиком") else tr("Заполнить")) { crop = !crop }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .55f)).safeDrawingPadding()) {
                if (selection.photos.size > 1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    MediaTextButton(tr("‹ Предыдущее"), index > 0 && !busy) { index-- }
                    MediaTextButton(tr("Следующее ›"), index < selection.photos.lastIndex && !busy) { index++ }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    MediaTextButton(tr("Скачать"), enabled = !busy, click = {
                        pendingSave = bytes
                        save.launch("Dadailer_${photo.id}.jpg")
                    })
                    MediaTextButton(tr("Поделиться"), enabled = !busy, click = {
                        scope.launch {
                            busy = true
                            try {
                                val file = withContext(Dispatchers.IO) {
                                    val dir = File(context.cacheDir, "shared_photos").apply { mkdirs() }
                                    dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }
                                    File.createTempFile("Dadailer_", ".jpg", dir).apply { writeBytes(bytes) }
                                }
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "image/jpeg"; putExtra(Intent.EXTRA_STREAM, uri)
                                    clipData = android.content.ClipData.newRawUri(tr("Фото"), uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, tr("Поделиться фотографией")))
                            } catch (_: Exception) { status = tr("Не удалось поделиться фотографией") }
                            finally { busy = false }
                        }
                    })
                    MediaTextButton(tr("В Избранное"), enabled = !busy, click = {
                        busy = true; status = ""
                        repository.openSaved(uid) { id, failure ->
                            if (id == null) { busy = false; status = failure ?: tr("Не удалось открыть Избранное") }
                            else repository.send(id, uid, "", "photo", bytes) { error ->
                                busy = false; status = error ?: tr("Добавлено в Избранное")
                            }
                        }
                    })
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (status.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) { Text(status, Modifier.weight(1f).padding(8.dp), color = Color.White); MediaTextButton("OK") { status = "" } }
            }
        }
    }
}
