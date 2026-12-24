package com.dadailer.messenger.ui

import androidx.compose.foundation.clickable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dadailer.messenger.data.MessengerRepository
import com.dadailer.messenger.model.UserProfile

@Composable
internal fun SettingsScreen(repository: MessengerRepository, me: UserProfile, dark: Boolean,
                            toggleTheme: () -> Unit, archivedCount: Int, openProfile: () -> Unit,
                            openArchive: () -> Unit, openSaved: () -> Unit,
                            users: List<UserProfile>, blocked: Set<String>, blockedReady: Boolean, blockedError: String?,
                            removedCount: Int, openRemoved: () -> Unit) {
    var dialog by remember { mutableStateOf("") }
    var notice by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var privacyOpen by remember { mutableStateOf(false) }
    var blocksOpen by remember { mutableStateOf(false) }
    var faqOpen by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val email = repository.auth.currentUser?.email.orEmpty()
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        GlassPanel(Modifier.fillMaxWidth().clickable(onClick = openProfile)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(me.displayName, 64, me.avatar)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(me.displayName, style = MaterialTheme.typography.titleLarge)
                    Text("@${me.username}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(tr("Редактировать профиль"), color = MaterialTheme.colorScheme.primary)
                }
                Text("›")
            }
        }
        SettingsSection(tr("Оформление")) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Text(tr("Тёмная тема")); Text(if (dark) tr("Включена") else tr("Выключена"), style = MaterialTheme.typography.bodySmall) }
                Switch(dark, { toggleTheme() })
            }
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().padding(12.dp)) {
                Text(tr("Язык интерфейса"), fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(false to "Русский", true to "English").forEach { (english, label) ->
                        FilterChip(selected = AppLanguage.english == english, onClick = {
                            AppLanguage.english = english
                            context.getSharedPreferences("dadailer_settings", 0).edit().putBoolean("english", english).apply()
                        }, label = { Text(label) })
                    }
                }
            }
        }
        SettingsSection(tr("Чаты")) {
            SettingsItem(tr("Избранное"), tr("Ваши личные заметки"), openSaved)
            HorizontalDivider()
            SettingsItem(tr("Архив"), tr("Чатов в архиве: {0}" , archivedCount), openArchive)
            HorizontalDivider()
            SettingsItem(tr("Удалённые чаты"), tr("Скрытых чатов: {0}" , removedCount), openRemoved)
        }
        SettingsSection(tr("Конфиденциальность")) {
            SettingsItem(tr("Видимость профиля"), tr("Аватарка и описание")) { privacyOpen = true }
            HorizontalDivider()
            SettingsItem(tr("Заблокированные пользователи"), if (blockedReady) tr("Пользователей: {0}" , blocked.size) else tr("Загрузка…")) { blocksOpen = true }
        }
        SettingsSection(tr("Аккаунт")) {
            Column(Modifier.padding(12.dp)) { Text(tr("Электронная почта")); Text(email, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            HorizontalDivider()
            SettingsItem(tr("Сброс пароля"), tr("Отправить ссылку на почту")) { if (email.isNotBlank() && !busy) dialog = "password" }
            HorizontalDivider()
            SettingsItem(tr("Выйти из аккаунта"), tr("Завершить текущий сеанс")) { dialog = "logout" }
        }
        SettingsSection(tr("Приложение")) {
            SettingsItem(tr("Частые вопросы"), tr("Помощь и ограничения")) { faqOpen = true }
            HorizontalDivider()
            SettingsItem(tr("О Dadailer"), tr("Версия 1.5")) { dialog = "about" }
        }
        if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.primary)
        error?.let { Text(tr(it), color = MaterialTheme.colorScheme.error) }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
    if (faqOpen) FaqDialog { faqOpen = false }
    if (privacyOpen) PrivacyDialog(repository, me) { privacyOpen = false }
    if (blocksOpen) BlockedUsersDialog(repository, me.uid, users, blocked, blockedReady, blockedError) { blocksOpen = false }
    if (dialog.isNotBlank()) AlertDialog(onDismissRequest = { dialog = "" },
        title = { Text(when(dialog) { "password" -> tr("Сброс пароля"); "logout" -> tr("Выйти из аккаунта?"); else -> "Dadailer 1.5" }) },
        text = { Text(when(dialog) {
            "password" -> tr("Отправить ссылку для сброса пароля на {0}?" , email)
            "logout" -> tr("Ваши переписки останутся в аккаунте. Для возвращения потребуется войти снова.")
            else -> tr("Учебный мессенджер для Android. Личные и групповые чаты, медиа, сторис, звонки и настройки конфиденциальности.")
        }) },
        confirmButton = { TextButton(onClick = {
            val action = dialog; dialog = ""
            when(action) {
                "password" -> { busy = true; notice = ""; error = null; repository.resetPassword(email) {
                    busy = false; error = it; if (it == null) notice = tr("Ссылка для сброса пароля отправлена на почту.")
                } }
                "logout" -> repository.auth.signOut()
                else -> Unit
            }
        }) { Text(when(dialog) { "password" -> tr("Отправить"); "logout" -> tr("Выйти"); else -> tr("Закрыть") }) } },
        dismissButton = { if (dialog != "about") TextButton(onClick = { dialog = "" }) { Text(tr("Отмена")) } })
}

@Composable
private fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
    GlassPanel(Modifier.fillMaxWidth()) { Column(content = content) }
}

@Composable
private fun SettingsItem(title: String, subtitle: String, action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = action).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { Text(title); Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) }
        Text("›")
    }
}
