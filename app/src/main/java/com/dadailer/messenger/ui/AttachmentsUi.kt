package com.dadailer.messenger.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.SurfaceTexture
import android.graphics.Bitmap
import android.os.Build
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.TextureView
import android.view.View
import android.view.ViewOutlineProvider
import android.graphics.Outline
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.dadailer.messenger.model.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.io.ByteArrayOutputStream
import java.io.File

internal fun sizeLabel(bytes: Int) = if (bytes < 1_000_000) tr("{0} КБ" , (bytes + 999) / 1000) else
    String.format(java.util.Locale.getDefault(), tr("%.1f МБ"), bytes / 1_000_000.0)

// Извлекаем кадр на устройстве. Ошибка декодирования не мешает отправить видео.
private fun videoThumbnail(retriever: MediaMetadataRetriever, duration: Long): ByteArray? = runCatching {
    val timeUs = (duration / 5).coerceIn(0L, 1000L) * 1000L
    val frame = if (Build.VERSION.SDK_INT >= 27) {
        retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 320)
    } else retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    frame ?: return@runCatching null
    try {
        val ratio = (320f / maxOf(frame.width, frame.height)).coerceAtMost(1f)
        val small = if (ratio < 1f) Bitmap.createScaledBitmap(frame,
            (frame.width * ratio).toInt().coerceAtLeast(1), (frame.height * ratio).toInt().coerceAtLeast(1), true) else frame
        try {
            var result: ByteArray? = null
            for (quality in listOf(75, 55, 35, 20)) {
                val out = ByteArrayOutputStream()
                if (small.compress(Bitmap.CompressFormat.JPEG, quality, out) && out.size() in 1..THUMBNAIL_LIMIT) {
                    result = out.toByteArray(); break
                }
            }
            result
        } finally { if (small !== frame) small.recycle() }
    } finally { frame.recycle() }
}.getOrNull()

private fun thumbnailFromFile(file: File, duration: Long): ByteArray? = runCatching {
    val retriever = MediaMetadataRetriever()
    try { retriever.setDataSource(file.absolutePath); videoThumbnail(retriever, duration) }
    finally { retriever.release() }
}.getOrNull()

private fun readDraft(context: Context, uri: Uri, kind: String): AttachmentDraft {
    val resolver = context.contentResolver
    val limit = attachmentLimit(kind)
    val name = runCatching { resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } }.getOrNull()?.replace(Regex("[\\p{Cntrl}/\\\\]"), "_")?.take(180)?.ifBlank { null }
        ?: if (kind == "file") "document" else "video.mp4"
    val mime = if (kind == "file") resolver.getType(uri)?.take(100) ?: "application/octet-stream"
        else resolver.getType(uri)?.takeIf { it.startsWith("video/") }?.take(100) ?: "video/mp4"
    val bytes = resolver.openInputStream(uri)?.use { input ->
        val out = ByteArrayOutputStream(); val buffer = ByteArray(32_768)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(out.size() + n <= limit) { tr("Файл больше {0}. Выберите меньший файл или уменьшите качество видео." , sizeLabel(limit)) }
            out.write(buffer, 0, n)
        }
        out.toByteArray()
    } ?: error(tr("Не удалось прочитать файл"))
    require(bytes.isNotEmpty()) { tr("Файл пуст") }
    var thumbnail: ByteArray? = null
    val duration = if (kind == "file") 0L else {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            require(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes") { tr("Выберите видеофайл") }
            val length = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            if (kind in listOf("video", "circle")) thumbnail = videoThumbnail(retriever, length)
            length
        } finally { retriever.release() }
    }
    if (kind == "circle") require(duration in 1..30_000L) { tr("Видеокружок должен быть не длиннее 30 секунд") }
    if (kind == "storyVideo") require(duration in 1..15_000L) { tr("Видеоистория должна быть не длиннее 15 секунд") }
    val info = Attachment(name, mime, bytes.size, chunkCount(bytes.size), duration, thumbnail)
    require(info.valid(kind)) { tr("Неподдерживаемый формат файла") }
    return AttachmentDraft(kind, info, bytes)
}

internal class AttachmentPicker(val file: () -> Unit, val video: () -> Unit, val record: (String) -> Unit)

@Composable
internal fun rememberAttachmentPicker(story: Boolean = false, onBusy: (Boolean) -> Unit,
                                      onDraft: (AttachmentDraft) -> Unit, onError: (String) -> Unit): AttachmentPicker {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val busy by rememberUpdatedState(onBusy)
    val result by rememberUpdatedState(onDraft)
    val error by rememberUpdatedState(onError)
    var pendingFile by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingKind by rememberSaveable { mutableStateOf("video") }
    val dir = remember { File(context.cacheDir, "camera_videos") }
    fun process(uri: Uri, kind: String, cleanup: File? = null) {
        busy(true)
        scope.launch {
            try { result(withContext(Dispatchers.IO) { readDraft(context, uri, kind) }) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { error(e.localizedMessage ?: tr("Не удалось прочитать вложение")) }
            finally { cleanup?.delete(); busy(false) }
        }
    }
    val file = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) process(uri, "file")
    }
    val video = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) process(uri, if (story) "storyVideo" else "video")
    }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { response ->
        val output = pendingFile?.let { File(dir, it) }
        val kind = pendingKind; pendingFile = null
        if (response.resultCode == android.app.Activity.RESULT_OK) {
            if (output != null && output.length() > 0) {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", output)
                process(uri, kind, output)
            } else if (response.data?.data != null) {
                output?.delete(); process(response.data!!.data!!, kind)
            } else { output?.delete(); error(tr("Камера не сохранила видео")) }
        } else output?.delete()
    }
    fun launchVideo(kind: String) {
        if (pendingFile == null) {
            var output: File? = null
            try {
                check(dir.isDirectory || dir.mkdirs()) { tr("Не удалось создать временную папку") }
                dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > STORY_LIFETIME }?.forEach { it.delete() }
                val f = File.createTempFile("video_", ".mp4", dir); output = f
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", f)
                pendingFile = f.name; pendingKind = kind
                camera.launch(Intent(MediaStore.ACTION_VIDEO_CAPTURE).apply {
                    putExtra(MediaStore.EXTRA_OUTPUT, uri)
                    putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 0)
                    putExtra(MediaStore.EXTRA_SIZE_LIMIT, attachmentLimit(kind).toLong())
                    if (kind != "video") putExtra(MediaStore.EXTRA_DURATION_LIMIT, if (kind == "circle") 30 else 15)
                    clipData = ClipData.newRawUri("Dadailer video", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                })
            } catch (e: Exception) { output?.delete(); pendingFile = null; error(tr("Не удалось открыть видеокамеру: {0}" , e.localizedMessage.orEmpty())) }
        }
    }
    var permissionKind by rememberSaveable { mutableStateOf("video") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) launchVideo(permissionKind) else error(tr("Разрешите доступ к камере в настройках Android"))
    }
    return AttachmentPicker({ file.launch("*/*") }, { video.launch("video/*") }, { kind ->
        if (androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) launchVideo(kind)
        else { permissionKind = kind; permission.launch(android.Manifest.permission.CAMERA) }
    })
}

@Composable
private fun VideoCover(info: Attachment, modifier: Modifier, circle: Boolean = false, loading: Boolean = false) {
    Box(modifier.clip(if (circle) CircleShape else MaterialTheme.shapes.medium).background(Color(0xFF25232E)),
        contentAlignment = Alignment.Center) {
        info.thumbnail?.let { PhotoView(it, Modifier.matchParentSize(), maxDimension = 320, contentScale = ContentScale.Crop) }
        Box(Modifier.size(46.dp).background(Color.Black.copy(alpha = .60f), CircleShape), contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator(Modifier.size(25.dp), color = Color.White, strokeWidth = 2.dp)
            else Text("▶", color = Color.White, fontSize = 23.sp)
        }
        Text(durationLabel(info.durationMs / 1000), Modifier.align(if (circle) Alignment.BottomCenter else Alignment.BottomEnd)
            .padding(bottom = if (circle) 18.dp else 7.dp, end = if (circle) 0.dp else 7.dp)
            .background(Color.Black.copy(alpha = .70f), MaterialTheme.shapes.small).padding(horizontal = 7.dp, vertical = 3.dp),
            color = Color.White, style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
internal fun AttachmentSummary(kind: String, info: Attachment) {
    when (kind) {
        "circle" -> VideoCover(info, Modifier.size(112.dp), circle = true)
        "video" -> VideoCover(info, Modifier.width(230.dp).height(150.dp))
        else -> Text(when (kind) { "storyVideo" -> tr("▶ Видео"); "photo" -> tr("Фотография"); else -> "▤ ${info.name}" },
            style = MaterialTheme.typography.titleMedium)
    }
    Text(sizeLabel(info.size) + if (info.durationMs > 0 && kind !in listOf("video", "circle")) " · ${durationLabel(info.durationMs / 1000)}" else "", style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun AttachmentDraftDialog(draft: AttachmentDraft, busy: Boolean, error: String?, action: String,
                                   send: () -> Unit, close: () -> Unit) {
    AlertDialog(onDismissRequest = { if (!busy) close() }, title = { Text(tr("Предпросмотр вложения")) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            AttachmentSummary(draft.kind, draft.info)
            if (draft.kind == "photo") PhotoView(draft.bytes, Modifier.fillMaxWidth().height(180.dp))
            else if (draft.kind != "file") Text(tr("{0}\nВидео будет доступно для воспроизведения после отправки." , draft.info.name))
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            error?.let { Text(tr(it), color = MaterialTheme.colorScheme.error) }
        } }, confirmButton = { TextButton(onClick = send, enabled = !busy) { Text(action) } },
        dismissButton = { TextButton(onClick = close, enabled = !busy) { Text(tr("Отмена")) } })
}

// TextureView сохраняет пропорции видео и позволяет обрезать видеокружок по кругу.
@Composable
private fun VideoPlayer(file: File, circle: Boolean, onError: (String) -> Unit,
                        modifier: Modifier = Modifier.fillMaxSize(), inline: Boolean = false,
                        story: Boolean = false, held: Boolean = false,
                        controls: Boolean = true, toggleControls: () -> Unit = {},
                        crop: Boolean = false, progress: (Float) -> Unit = {}, completed: () -> Unit = {}, playingChanged: (Boolean) -> Unit = {}, seekingChanged: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val player = remember(file) { MediaPlayer() }
    var ready by remember(file) { mutableStateOf(false) }
    var playing by remember(file) { mutableStateOf(false) }
    var position by remember(file) { mutableIntStateOf(0) }
    var duration by remember(file) { mutableIntStateOf(0) }
    var ended by remember(file) { mutableStateOf(false) }
    var foreground by remember { mutableStateOf(true) }
    var seeking by remember(file) { mutableStateOf(false) }
    var seekPosition by remember(file) { mutableFloatStateOf(0f) }
    val error by rememberUpdatedState(onError)
    val onSeekingChanged by rememberUpdatedState(seekingChanged)
    LaunchedEffect(seeking) { onSeekingChanged(seeking) }
    val onPlayingChanged by rememberUpdatedState(playingChanged)
    LaunchedEffect(playing) { onPlayingChanged(playing) }
    val onProgress by rememberUpdatedState(progress)
    val onComplete by rememberUpdatedState(completed)
    val fill by rememberUpdatedState(circle || crop)
    val paused by rememberUpdatedState(held || !foreground)
    fun fit(view: TextureView) {
        val vw = runCatching { player.videoWidth }.getOrDefault(0)
        val vh = runCatching { player.videoHeight }.getOrDefault(0)
        val w = view.width; val h = view.height
        if (vw <= 0 || vh <= 0 || w <= 0 || h <= 0) return
        val scale = if (fill) maxOf(w.toFloat()/vw, h.toFloat()/vh) else minOf(w.toFloat()/vw, h.toFloat()/vh)
        view.setTransform(android.graphics.Matrix().apply { setScale(vw*scale/w, vh*scale/h, w/2f, h/2f) })
    }
    DisposableEffect(player) {
        val activity = findActivity(context)
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
                foreground = false
                if (ready) { runCatching { player.pause() }; playing = false }
            } else if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) foreground = true
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer); runCatching { player.release() } }
    }
    LaunchedEffect(ready, held, foreground, ended, story) {
        if (ready && story && !ended) runCatching {
            if (held || !foreground) { player.pause(); playing = false }
            else { player.start(); playing = true }
        }
    }
    LaunchedEffect(ready, playing) {
        while (ready && playing) {
            position = runCatching { player.currentPosition }.getOrDefault(0)
            if (duration > 0) onProgress((position.toFloat()/duration).coerceIn(0f,1f))
            delay(100)
        }
    }
    fun toggle() {
        if (!ready) return
        runCatching {
            if (playing) { player.pause(); playing = false }
            else { if (ended || position >= duration) { player.seekTo(0); position = 0; ended = false }; player.start(); playing = true }
        }.onFailure { error(tr("Не удалось воспроизвести видео")) }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(if (circle) Modifier.aspectRatio(1f).fillMaxSize().clip(CircleShape).background(Color.Black) else Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            AndroidView(factory = { ctx -> TextureView(ctx).apply {
                if (circle) { outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) { outline.setOval(0, 0, view.width, view.height) }
                }; clipToOutline = true }
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var surface: android.view.Surface? = null
                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        try {
                            val s = android.view.Surface(texture); surface = s
                            player.reset(); ready = false; playing = false; ended = false
                            player.setDataSource(file.absolutePath); player.setSurface(s)
                            player.setOnPreparedListener { p ->
                                duration = p.duration; position = 0; ready = true; fit(this@apply)
                                if (!paused) { p.start(); playing = true }
                            }
                            player.setOnVideoSizeChangedListener { _, _, _ -> fit(this@apply) }
                            player.setOnCompletionListener { playing = false; ended = true; position = duration; onProgress(1f); onComplete() }
                            player.setOnErrorListener { _, _, _ -> ready = false; playing = false; error(tr("Не удалось воспроизвести видео")); true }
                            player.prepareAsync()
                        } catch (_: Exception) { error(tr("Не удалось открыть видео")) }
                    }
                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) { fit(this@apply) }
                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                        runCatching { player.reset() }; ready = false; playing = false; surface?.release(); surface = null; return true
                    }
                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {}
                }
            } }, update = { view -> if (ready) fit(view) }, modifier = Modifier.fillMaxSize())
            if (!story) Box(Modifier.matchParentSize().clickable { if (inline) toggle() else toggleControls() })
            if (!ready) CircularProgressIndicator(color = Color.White)
            if (inline && ready) {
                val fraction = if (duration > 0) (position.toFloat()/duration).coerceIn(0f,1f) else 0f
                Canvas(Modifier.matchParentSize().padding(3.dp)) {
                    drawArc(Color.White.copy(alpha=.35f), -90f, 360f, false, style = Stroke(3.dp.toPx()))
                    drawArc(Color.White, -90f, fraction*360f, false, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
                }
                if (!playing) MediaTextButton("▶") { toggle() }
                Text(durationLabel(position.toLong()/1000), Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp).background(Color.Black.copy(alpha=.6f), CircleShape).padding(horizontal=8.dp, vertical=3.dp), color=Color.White)
            }
        }
        if (!inline && !story && controls && ready) {
            Box(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = .55f), CircleShape)) {
                MediaTextButton(if (playing) "Ⅱ" else "▶") { toggle() }
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha=.62f)).safeDrawingPadding().padding(horizontal=12.dp, vertical=4.dp)) {
                Slider(value = (if (seeking) seekPosition else position.toFloat()).coerceIn(0f, duration.coerceAtLeast(1).toFloat()), onValueChange = { seeking = true; seekPosition = it },
                    onValueChangeFinished = { if (seeking) { position = seekPosition.toInt(); runCatching { player.seekTo(position) }; ended = position >= duration; seeking = false } }, valueRange = 0f..duration.coerceAtLeast(1).toFloat(),
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color.White.copy(alpha=.35f)))
                Text("${durationLabel((if (seeking) seekPosition.toLong() else position.toLong())/1000)} / ${durationLabel(duration.toLong()/1000)}", color=Color.White)
            }
        }
    }
}

private suspend fun cacheAttachment(context: Context, info: Attachment, bytes: ByteArray): File = withContext(Dispatchers.IO) {
    val dir = File(context.cacheDir, "attachments").apply { mkdirs() }
    dir.listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > STORY_LIFETIME }?.forEach { it.delete() }
    val ext = info.name.substringAfterLast('.', "bin").takeIf { it.matches(Regex("[A-Za-z0-9]{1,10}")) } ?: "bin"
    File.createTempFile("Dadailer_", ".$ext", dir).apply { writeBytes(bytes) }
}

@Composable
internal fun InlineCircle(info: Attachment, active: Boolean, load: ((ByteArray?, String?) -> Unit) -> Unit,
                          start: () -> Unit, stop: () -> Unit, full: () -> Unit) {
    val context = LocalContext.current
    var file by remember { mutableStateOf<File?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val currentLoad by rememberUpdatedState(load)
    val onStop by rememberUpdatedState(stop)
    LaunchedEffect(active) {
        if (active && file == null) {
            error = null
            try {
                val result = suspendCancellableCoroutine<Pair<ByteArray?, String?>> { cont -> currentLoad { b,e -> if (cont.isActive) cont.resume(b to e) } }
                val bytes = result.first ?: throw IllegalStateException(result.second ?: tr("Не удалось загрузить видео"))
                file = cacheAttachment(context, info, bytes)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = e.localizedMessage ?: tr("Не удалось загрузить видео"); onStop() }
        }
    }
    DisposableEffect(Unit) { onDispose { onStop() } }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        val f = file
        if (active && f != null) VideoPlayer(f, true, { error = it; onStop() }, Modifier.size(200.dp), inline = true)
        else VideoCover(info, Modifier.size(200.dp).clip(CircleShape).clickable { if (active) stop() else start() },
            circle = true, loading = active)
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (active) TextButton(onClick = stop) { Text(tr("Стоп")) }
            TextButton(onClick = full) { Text(tr("Открыть")) }
        }
    }
}

internal data class StoryPlayback(val author: String, val avatar: ByteArray?, val time: String,
                                  val index: Int, val count: Int, val previous: () -> Unit,
                                  val next: () -> Unit, val delete: (() -> Unit)? = null)

@Composable
internal fun AttachmentViewer(kind: String, info: Attachment, load: ((ByteArray?, String?) -> Unit) -> Unit,
                              close: () -> Unit, forward: ((AttachmentDraft) -> Unit)? = null, story: StoryPlayback? = null,
                              onThumbnail: ((ByteArray) -> Unit)? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bytes by remember { mutableStateOf<ByteArray?>(null) }
    var temp by remember { mutableStateOf<File?>(null) }
    var loading by remember { mutableStateOf(true) }
    var status by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var saving by remember { mutableStateOf(false) }
    val currentLoad by rememberUpdatedState(load)
    val currentThumbnailCallback by rememberUpdatedState(onThumbnail)
    var generatedThumbnail by remember { mutableStateOf<ByteArray?>(null) }
    LaunchedEffect(attempt) {
        loading = true; status = null; bytes = null; temp = null
        try {
            val data = suspendCancellableCoroutine<Pair<ByteArray?, String?>> { cont ->
                currentLoad { b, e -> if (cont.isActive) cont.resume(b to e) }
            }
            bytes = data.first; status = data.second
            val b = data.first
            if (b != null && kind != "photo") {
                val cached = cacheAttachment(context, info, b)
                temp = cached
                if (kind in listOf("video", "circle") && info.thumbnail == null) {
                    generatedThumbnail = withContext(Dispatchers.IO) { thumbnailFromFile(cached, info.durationMs) }
                    generatedThumbnail?.let { currentThumbnailCallback?.invoke(it) }
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { status = e.localizedMessage ?: tr("Не удалось открыть файл") }
        finally { loading = false }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(info.mime)) { uri ->
        val b = bytes
        if (uri != null && b != null) scope.launch {
            saving = true
            try { withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(b) } ?: error(tr("Нет доступа")) }; status = tr("Файл сохранён") }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { status = tr("Не удалось сохранить файл") }
            finally { saving = false }
        }
    }
    var controls by remember { mutableStateOf(true) }
    var crop by remember { mutableStateOf(false) }
    var videoPlaying by remember { mutableStateOf(false) }
    var videoSeeking by remember { mutableStateOf(false) }
    var actions by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var foreground by remember { mutableStateOf(true) }
    val nextStory by rememberUpdatedState(story?.next)
    val previousStory by rememberUpdatedState(story?.previous)
    val dismiss by rememberUpdatedState(close)
    DisposableEffect(context) {
        val activity = findActivity(context)
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) { foreground = false; held = false }
            else if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) foreground = true
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(story != null, loading, bytes, held, foreground, saving, attempt) {
        if (story != null && kind == "photo" && !loading && bytes != null && !held && foreground && !saving) {
            while (progress < 1f) { delay(50); progress = (progress + .01f).coerceAtMost(1f) }
            nextStory?.invoke()
        }
    }
    LaunchedEffect(videoPlaying) { if (kind != "photo" && !videoPlaying) controls = true }
    LaunchedEffect(controls, videoPlaying, saving, videoSeeking, actions) {
        if (story == null && controls && videoPlaying && !saving && !videoSeeking && !actions) { delay(4000); controls = false }
    }
    if (kind == "file") {
        Dialog(onDismissRequest = { if (!saving) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                    TextButton(onClick = close, enabled = !saving) { Text(tr("Закрыть")) }
                    AttachmentSummary(kind, info)
                    Spacer(Modifier.height(16.dp))
                    if (loading) { LinearProgressIndicator(Modifier.fillMaxWidth()); Text(tr("Загрузка файла…")) }
                    val data = bytes; val f = temp
                    if (!loading && data != null && f != null) {
                        Button(onClick = {
                            runCatching {
                                val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", f)
                                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(uri, info.mime); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }, tr("Открыть файл")))
                            }.onFailure { status = tr("Нет приложения для открытия файла. Скачайте его.") }
                        }) { Text(tr("Открыть файл")) }
                        TextButton(onClick = { save.launch(info.name) }, enabled = !saving) { Text(tr("Скачать")) }
                        if (forward != null) TextButton(onClick = { forward(AttachmentDraft(kind, info, data)) }) { Text(tr("Переслать")) }
                    } else if (!loading) TextButton(onClick = { attempt++ }) { Text(tr("Повторить загрузку")) }
                    if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                    status?.let { Text(it, Modifier.padding(8.dp)) }
                }
            }
        }
    } else MediaDialog(close = { if (!saving) close() }) {
        val data = bytes; val f = temp
        val available = !loading && data != null && (kind == "photo" || f != null)
        if (available && data != null) {
            if (kind == "photo") {
                if (story == null) ZoomPhoto(data, Modifier.fillMaxSize(), crop, tap = { controls = !controls })
                else PhotoView(data, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            } else if (f != null) VideoPlayer(f, kind == "circle", { status = it }, story = story != null,
                held = held || saving, controls = controls, toggleControls = { controls = !controls }, crop = crop,
                progress = { if (story != null) progress = it }, completed = { nextStory?.invoke() }, playingChanged = { videoPlaying = it }, seekingChanged = { videoSeeking = it })
        } else Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (loading) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Color.White); Text(tr("Загрузка…"), color = Color.White, modifier = Modifier.padding(12.dp))
            } else MediaTextButton(tr("Повторить загрузку")) { progress = 0f; attempt++ }
        }
        if (story != null) {
            // Слой жестов поверх истории: удержание, переход по краям, свайп вниз.
            if (available && !saving) Box(Modifier.matchParentSize().pointerInput(Unit) {
                detectTapGestures(onPress = { held = true; try { tryAwaitRelease() } finally { held = false } }, onLongPress = {}, onTap = { point ->
                    if (point.x < size.width * .35f) previousStory?.invoke() else nextStory?.invoke()
                })
            }.pointerInput(Unit) {
                var distance = 0f
                detectVerticalDragGestures(onDragStart = { distance = 0f; held = true }, onDragCancel = { held = false }, onDragEnd = {
                    held = false; if (distance > 70.dp.toPx()) dismiss()
                }) { change, amount -> change.consume(); distance += amount }
            })
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha=.45f)).safeDrawingPadding().padding(horizontal=10.dp, vertical=6.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(story.count) { i ->
                        val fraction = when { i < story.index -> 1f; i == story.index -> progress; else -> 0f }
                        Box(Modifier.weight(1f).height(3.dp).background(Color.White.copy(alpha=.35f), CircleShape)) {
                            Box(Modifier.fillMaxWidth(fraction.coerceIn(0f,1f)).fillMaxHeight().background(Color.White, CircleShape))
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top=8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(story.author, 36, story.avatar)
                    Column(Modifier.weight(1f).padding(horizontal=8.dp)) { Text(story.author, color=Color.White); Text(story.time, color=Color.White.copy(alpha=.8f), style=MaterialTheme.typography.labelSmall) }
                    MediaTextButton("×", click = close)
                }
            }
            Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha=.45f)).safeDrawingPadding(), horizontalArrangement=Arrangement.SpaceBetween) {
                MediaTextButton(tr("Скачать"), enabled=available && !saving) { save.launch(info.name) }
                story.delete?.let { action -> MediaTextButton(tr("Удалить"), click = action) }
            }
        } else if (controls || !available || status != null || saving) {
            Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().background(Color.Black.copy(alpha=.55f)).safeDrawingPadding(), verticalAlignment = Alignment.CenterVertically) {
                MediaTextButton(tr("‹ Назад"), enabled=!saving, click=close)
                Column(Modifier.weight(1f)) {
                    Text(if (kind == "circle") tr("Видеокружок") else if (kind == "photo") tr("Фото") else tr("Видео"), color=Color.White)
                    Text(sizeLabel(info.size), color=Color.White.copy(alpha=.75f), style=MaterialTheme.typography.labelSmall)
                }
                if (kind != "circle") MediaTextButton(if (crop) tr("Целиком") else tr("Заполнить")) { crop = !crop }
                if (available && data != null) {
                    Box {
                        MediaTextButton("⋮") { actions = true }
                        DropdownMenu(expanded=actions, onDismissRequest={ actions=false }) {
                            DropdownMenuItem(text={ Text(tr("Скачать")) }, onClick={ actions=false; save.launch(info.name) }, enabled=!saving)
                            if (forward != null) DropdownMenuItem(text={ Text(tr("Переслать")) }, onClick={ actions=false; forward(AttachmentDraft(kind, info.copy(thumbnail = info.thumbnail ?: generatedThumbnail), data)) })
                        }
                    }
                }
            }
        }
        if (saving || status != null) Column(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha=.8f), MaterialTheme.shapes.medium).padding(12.dp), horizontalAlignment=Alignment.CenterHorizontally) {
            if (saving) CircularProgressIndicator(color=Color.White)
            status?.let { Text(it, color=Color.White); MediaTextButton("OK") { status=null } }
        }
    }
}
