package com.dadailer.messenger.ui

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.media.MediaPlayer
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import androidx.activity.ComponentActivity
import java.io.ByteArrayOutputStream
import java.io.File

// Уменьшаем фотографию, чтобы она поместилась в документ Firestore.
internal fun compressPhoto(context: Context, uri: Uri, maxDimension: Int = 1600,
                           maxBytes: Int = 300_000): ByteArray {
    val resolver = context.contentResolver
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    require(bounds.outWidth > 0 && bounds.outHeight > 0) { tr("Формат фотографии не поддерживается") }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxDimension) sample *= 2
    var bitmap = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: error(tr("Не удалось открыть фотографию"))
    try {
        val orientation = runCatching { resolver.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1) } }.getOrNull()
        val angle = when (orientation) { ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f }
        if (angle != 0f) {
            val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(angle) }, true)
            if (rotated !== bitmap) { bitmap.recycle(); bitmap = rotated }
        }
        // Для аватарок ограничиваем и размер изображения, и вес файла.
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest > maxDimension) {
            val scale = maxDimension.toFloat() / largest
            val smaller = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1), true)
            if (smaller !== bitmap) { bitmap.recycle(); bitmap = smaller }
        }
        repeat(5) {
            for (quality in listOf(82, 65, 48, 32)) {
                val output = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)
                if (output.size() <= maxBytes) return output.toByteArray()
            }
            val smaller = Bitmap.createScaledBitmap(bitmap, (bitmap.width * 0.7).toInt().coerceAtLeast(1), (bitmap.height * 0.7).toInt().coerceAtLeast(1), true)
            if (smaller !== bitmap) { bitmap.recycle(); bitmap = smaller }
        }
        error(tr("Не удалось уменьшить фото до {0} КБ" , maxBytes / 1000))
    } finally { bitmap.recycle() }
}

internal fun findActivity(context: Context): ComponentActivity? = when (context) {
    is ComponentActivity -> context
    is ContextWrapper -> findActivity(context.baseContext)
    else -> null
}

// Запись и воспроизведение AAC/M4A. Временные файлы удаляются после использования.
internal const val MAX_VOICE_SECONDS = 60

internal class ChatAudio(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var recordingFile: File? = null
    private var player: MediaPlayer? = null
    private var playbackFile: File? = null

    @Suppress("DEPRECATION")
    fun startRecording() {
        stopPlaying(); stopRecording(false)
        val file = File.createTempFile("dadailer_record_", ".m4a", context.cacheDir)
        recordingFile = file
        try {
            val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()
            recorder = r
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(22050)
            r.setAudioEncodingBitRate(32000)
            r.setOutputFile(file.absolutePath)
            r.prepare(); r.start()
        } catch (e: Exception) { stopRecording(false); throw e }
    }

    fun stopRecording(keep: Boolean): ByteArray? {
        val r = recorder ?: run { recordingFile?.delete(); recordingFile = null; return null }
        val file = recordingFile
        recorder = null; recordingFile = null
        try {
            r.stop()
            if (!keep) return null
            require(file != null && file.length() in 1L..300_000L) { tr("Запись слишком большая или пустая") }
            return file.readBytes()
        } catch (e: Exception) { if (keep) throw e; return null }
        finally { runCatching { r.release() }; file?.delete() }
    }

    fun play(bytes: ByteArray, finished: () -> Unit, failed: () -> Unit) {
        stopPlaying()
        val file = File.createTempFile("dadailer_play_", ".m4a", context.cacheDir)
        playbackFile = file
        try {
            file.writeBytes(bytes)
            val p = MediaPlayer()
            player = p
            p.setDataSource(file.absolutePath)
            p.setOnCompletionListener { stopPlaying(); finished() }
            p.setOnErrorListener { _, _, _ -> stopPlaying(); failed(); true }
            p.prepare(); p.start()
        } catch (e: Exception) { stopPlaying(); throw e }
    }

    fun positionMs(): Int = runCatching { player?.currentPosition ?: 0 }.getOrDefault(0)
    fun durationMs(): Int = runCatching { player?.duration ?: 0 }.getOrDefault(0)
    fun pause() { player?.pause() }
    fun resume() { player?.start() }
    @Suppress("DEPRECATION")
    fun seek(positionMs: Int) {
        val p = player ?: return
        val target = positionMs.coerceIn(0, p.duration.coerceAtLeast(0))
        if (Build.VERSION.SDK_INT >= 26) p.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST)
        else p.seekTo(target)
    }

    fun stopPlaying() { runCatching { player?.release() }; player = null; playbackFile?.delete(); playbackFile = null }
    fun close() { stopRecording(false); stopPlaying() }
}

// Читаем настоящую длительность из M4A, в том числе у старых голосовых сообщений.
internal fun voiceDuration(context: Context, bytes: ByteArray): Long? {
    val file = File.createTempFile("dadailer_duration_", ".m4a", context.cacheDir)
    val retriever = MediaMetadataRetriever()
    return try {
        file.writeBytes(bytes)
        retriever.setDataSource(file.absolutePath)
        retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
    } finally { runCatching { retriever.release() }; file.delete() }
}

internal fun durationLabel(seconds: Long): String = "%02d:%02d".format(java.util.Locale.ROOT, seconds / 60, seconds % 60)
