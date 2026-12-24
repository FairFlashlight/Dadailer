package com.dadailer.messenger.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Лёгкая имитация стекла: полупрозрачный градиент, блик и тонкая граница.
// Без размытия соседних окон и без зависимости от версии Android.
@Composable
internal fun GlassPanel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(modifier = modifier, shape = MaterialTheme.shapes.large,
        color = Color.Transparent, contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .8f))) {
        Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(
            colors.surface.copy(alpha = .95f), colors.surfaceContainerHigh.copy(alpha = .86f)
        )))) { content() }
    }
}
