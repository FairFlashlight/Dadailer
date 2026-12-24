package com.dadailer.messenger.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private val questions = listOf(
    "Как начать переписку?" to "Нажмите + на главном экране и найдите пользователя по имени или username. Для группы выберите от двух до четырёх собеседников.",
    "Почему файл не отправляется?" to "Документы и видео — до 10 МБ, видеокружочки и видеосторис — до 5 МБ. Кружочки до 30 секунд, видеосторис до 15 секунд. Фото сжимаются до 300 КБ.",
    "Кто видит мои истории?" to "Истории доступны зарегистрированным пользователям в течение 24 часов. Можно удалить свою историю раньше.",
    "Почему звонок не соединяется?" to "Звонки используют WebRTC без платного TURN-сервера. Попробуйте одну сеть Wi-Fi, проверьте разрешения камеры и микрофона. В некоторых сетях прямое соединение невозможно.",
    "Почему нет уведомлений?" to "Разрешите уведомления в настройках Android. Они работают, пока процесс Dadailer не выгружен системой. Полноценные фоновые push-уведомления пока не поддерживаются.",
    "Нужно ли платить или включать VPN?" to "Приложение не требует оплаты, карты или VPN. Используется бесплатная квота Firebase. Доступность зависит от сети и облачного сервиса.",
    "Как скрыть профиль или заблокировать пользователя?" to "Откройте настройки конфиденциальности. Можно скрыть аватар и описание, а также запретить личные сообщения от выбранного пользователя. Общие группы не затрагиваются.",
    "Как вернуть чат из архива?" to "Откройте архив в верхней панели. Удерживайте чат и выберите возврат из архива."
)

@Composable
internal fun FaqDialog(close: () -> Unit) {
    var expanded by remember { mutableIntStateOf(-1) }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().systemBarsPadding().padding(12.dp)) {
                GlassPanel(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = close) { Text("‹") }
                        Text(tr("Частые вопросы"), style = MaterialTheme.typography.titleLarge)
                    }
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    questions.forEachIndexed { index, (question, answer) ->
                        GlassPanel(Modifier.fillMaxWidth()) {
                            Column {
                                Row(Modifier.fillMaxWidth().clickable { expanded = if (expanded == index) -1 else index }.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(tr(question), Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                    Text(if (expanded == index) "−" else "+", color = MaterialTheme.colorScheme.primary)
                                }
                                AnimatedVisibility(expanded == index) {
                                    Text(tr(answer), Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
