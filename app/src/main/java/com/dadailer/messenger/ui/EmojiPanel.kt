package com.dadailer.messenger.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val emojiGroups = listOf(
    "Лица" to "😀 😃 😄 😁 😆 😅 😂 🤣 😊 🙂 🙃 😉 😍 🥰 😘 😎 🤔 😴 😢 😭 😡 😱 🤯 🥳 😇 😋 😜 🤗 🫠 😐 🙄 😏 😬 🤩 😮 🤫".split(" "),
    "Жесты" to "👍 👎 👏 🙌 🤝 🙏 💪 ✌️ 🤞 👋 🤟 🤘 👌 🤙 ✋ 👊 🫶 💯".split(" "),
    "Сердца" to "❤️ 🧡 💛 💚 💙 💜 🖤 🤍 🤎 💔 💕 💞 💓 💗 💖 💘 💝 ✨".split(" "),
    "Разное" to "🔥 ⭐ 🌟 🎉 🎂 🎁 🎈 🎵 🎮 ⚽ 🏆 🍕 🍔 🍟 ☕ 🌈 🌙 ☀️ ❄️ 🐱 🐶 🐻 🦊 🌸 🌹 🚀 💻 📱 📷 💬".split(" ")
)

@Composable
internal fun EmojiPanel(onEmoji: (String) -> Unit) {
    var category by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            emojiGroups.forEachIndexed { index, group ->
                TextButton(onClick = { category = index }, contentPadding = PaddingValues(4.dp)) {
                    Text(tr(group.first), color = if (index == category) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Column(Modifier.heightIn(max = 144.dp).verticalScroll(rememberScrollState())) {
            emojiGroups[category].second.chunked(6).forEach { emojis ->
                Row(Modifier.fillMaxWidth()) {
                    emojis.forEach { emoji ->
                        TextButton(onClick = { onEmoji(emoji) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(0.dp)) { Text(emoji, fontSize = 23.sp) }
                    }
                    repeat(6 - emojis.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
