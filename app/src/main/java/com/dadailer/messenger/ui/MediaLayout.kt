package com.dadailer.messenger.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

// Отдельное окно просмотра: медиа занимает весь экран, кнопки рисуются поверх.
@Composable
internal fun MediaDialog(close: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
            controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { controller?.show(WindowInsetsCompat.Type.systemBars()) }
        }
        Box(Modifier.fillMaxSize().background(Color.Black), content = content)
    }
}

@Composable
internal fun MediaTextButton(label: String, enabled: Boolean = true, click: () -> Unit) {
    TextButton(onClick = click, enabled = enabled, colors = ButtonDefaults.textButtonColors(contentColor = Color.White, disabledContentColor = Color.White.copy(alpha = .4f)), contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)) { Text(label) }
}

@Composable
internal fun ZoomPhoto(bytes: ByteArray, modifier: Modifier = Modifier, crop: Boolean = false,
                       tap: () -> Unit = {}, previous: (() -> Unit)? = null, next: (() -> Unit)? = null) {
    var scale by remember(bytes, crop) { mutableFloatStateOf(1f) }
    var offset by remember(bytes, crop) { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 5f)
        offset = if (scale == 1f) Offset.Zero else Offset((offset.x + pan.x).coerceIn(-1800f, 1800f), (offset.y + pan.y).coerceIn(-1800f, 1800f))
    }
    val onTap by rememberUpdatedState(tap)
    val onPrevious by rememberUpdatedState(previous)
    val onNext by rememberUpdatedState(next)
    val swipe = if (scale == 1f && (previous != null || next != null)) Modifier.pointerInput(bytes) {
        var distance = 0f
        detectHorizontalDragGestures(onDragStart = { distance = 0f }, onDragEnd = {
            if (distance > 60.dp.toPx()) onPrevious?.invoke()
            else if (distance < -60.dp.toPx()) onNext?.invoke()
        }) { change, amount -> change.consume(); distance += amount }
    } else Modifier
    Box(modifier.clipToBounds().then(swipe).pointerInput(bytes) {
        detectTapGestures(onTap = { onTap() }, onDoubleTap = {
            scale = if (scale > 1f) 1f else 2.5f; offset = Offset.Zero
        })
    }.transformable(transform, canPan = { scale > 1f }), contentAlignment = Alignment.Center) {
        PhotoView(bytes, Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y), contentScale = if (crop) ContentScale.Crop else ContentScale.Fit)
    }
}
