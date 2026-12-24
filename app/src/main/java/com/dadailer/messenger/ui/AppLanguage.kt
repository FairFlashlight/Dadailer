package com.dadailer.messenger.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// Настройка локальная, не меняет язык сообщений или содержимое Firestore.
internal object AppLanguage {
    var english by mutableStateOf(false)
}
internal fun tr(source: String, vararg args: Any?): String = Translations.render(source, AppLanguage.english, *args)

// Переводим только системные подписи известных типов, а не пользовательский текст.
internal fun com.dadailer.messenger.model.Message.displayPreview(): String = when (kind) {
    "photo", "voice", "video", "circle" -> tr(preview())
    "file" -> tr("Файл: {0}", attachment?.name ?: text)
    else -> text
}
