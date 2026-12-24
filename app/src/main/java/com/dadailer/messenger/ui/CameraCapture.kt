package com.dadailer.messenger.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// Используем штатную камеру Android и получаем полноразмерный снимок, а не миниатюру.
private class CapturePhoto : ActivityResultContracts.TakePicture() {
    override fun createIntent(context: Context, input: Uri): Intent =
        super.createIntent(context, input).apply {
            clipData = ClipData.newRawUri("Dadailer photo", input)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
}

@Composable
internal fun rememberCameraCapture(
    maxDimension: Int = 1600,
    maxBytes: Int = 300_000,
    onProcessing: (Boolean) -> Unit,
    onPhoto: (ByteArray) -> Unit,
    onError: (String) -> Unit
): () -> Unit {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val directory = remember(context) { File(context.cacheDir, "camera_photos") }
    var pendingName by rememberSaveable { mutableStateOf<String?>(null) }
    val processing by rememberUpdatedState(onProcessing)
    val photo by rememberUpdatedState(onPhoto)
    val error by rememberUpdatedState(onError)
    val contract = remember { CapturePhoto() }
    val launcher = rememberLauncherForActivityResult(contract) { success ->
        val file = pendingName?.let { File(directory, it) }
        pendingName = null
        if (!success) {
            file?.delete()
        } else if (file == null || !file.isFile || file.length() == 0L) {
            file?.delete()
            error(tr("Камера не сохранила снимок. Попробуйте ещё раз."))
        } else {
            processing(true)
            scope.launch {
                try {
                    val bytes = withContext(Dispatchers.IO) {
                        val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", file)
                        compressPhoto(context, uri, maxDimension, maxBytes)
                    }
                    photo(bytes)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { error(e.localizedMessage ?: tr("Не удалось обработать снимок")) }
                finally { file.delete(); processing(false) }
            }
        }
    }
    fun launchPhoto() {
        if (pendingName == null) {
            var file: File? = null
            try {
                check(directory.isDirectory || directory.mkdirs()) { tr("Не удалось создать папку для снимка") }
                // Убираем оставшиеся после аварийного завершения старые временные снимки.
                directory.listFiles()?.filter { it.name.startsWith("capture_") &&
                    System.currentTimeMillis() - it.lastModified() > 24 * 60 * 60 * 1000L }?.forEach { it.delete() }
                val output = File.createTempFile("capture_", ".jpg", directory)
                file = output
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", output)
                pendingName = output.name
                launcher.launch(uri)
            } catch (e: Exception) {
                file?.delete(); pendingName = null
                error(if (e is ActivityNotFoundException) tr("На устройстве нет приложения камеры") else
                    e.localizedMessage ?: tr("Не удалось открыть камеру"))
            }
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) launchPhoto() else error(tr("Разрешите доступ к камере в настройках Android"))
    }
    return {
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) launchPhoto()
        else permission.launch(android.Manifest.permission.CAMERA)
    }
}

// Один вход для вложений, чтобы позднее сюда можно было добавить документы и видео.
@Composable
internal fun PhotoSourceButton(label: String? = null, enabled: Boolean,
                               gallery: () -> Unit, camera: () -> Unit, extra: List<Pair<String, () -> Unit>> = emptyList()) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        if (label == null) IconButton(onClick = { expanded = true }, enabled = enabled) { Text("＋", fontSize = 27.sp) }
        else TextButton(onClick = { expanded = true }, enabled = enabled) { Text(label) }
        DropdownMenu(expanded = expanded && enabled, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text(tr("Галерея")) }, onClick = { expanded = false; gallery() })
            DropdownMenuItem(text = { Text(tr("Камера")) }, onClick = { expanded = false; camera() })
            extra.forEach { (name, action) -> DropdownMenuItem(text = { Text(name) }, onClick = { expanded = false; action() }) }
        }
    }
}
