package com.dadailer.messenger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import com.dadailer.messenger.ui.theme.DadailerTheme
import androidx.compose.ui.platform.LocalContext
import com.dadailer.messenger.data.MessengerRepository
import com.dadailer.messenger.model.UserProfile
import com.dadailer.messenger.ui.*
import com.google.firebase.auth.FirebaseAuth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        AppLanguage.english = getSharedPreferences("dadailer_settings", 0).getBoolean("english", false)
        setContent { DadailerApp() }
    }
}

@Composable
fun DadailerApp() {
    val repository = remember { MessengerRepository() }
    val systemDark = isSystemInDarkTheme()
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("dadailer_settings", 0) }
    var dark by remember { mutableStateOf(preferences.getBoolean("dark", systemDark)) }
    var uid by remember { mutableStateOf(repository.auth.currentUser?.uid) }

    // Firebase хранит сессию: после перезапуска не требуется повторный вход.
    DisposableEffect(repository) {
        val listener = FirebaseAuth.AuthStateListener { uid = it.currentUser?.uid }
        repository.auth.addAuthStateListener(listener)
        onDispose { repository.auth.removeAuthStateListener(listener) }
    }

    val top by animateColorAsState(if (dark) Color(0xFF211331) else Color(0xFFF1E7FF), label = "top")
    val bottom by animateColorAsState(if (dark) Color(0xFF100D16) else Color(0xFFFFFCFF), label = "bottom")
    SideEffect {
        findActivity(context)?.let { activity ->
            WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    DadailerTheme(darkTheme = dark) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(top, bottom))).systemBarsPadding().imePadding()) {
                val account = uid
                if (account == null) AuthScreen(repository)
                else key(account) {
                    AccountScreen(repository, account, dark) {
                        dark = !dark
                        preferences.edit().putBoolean("dark", dark).apply()
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountScreen(repository: MessengerRepository, uid: String, dark: Boolean, toggleTheme: () -> Unit) {
    var profile by remember { mutableStateOf<UserProfile?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(uid, attempt) {
        loading = true
        error = null
        repository.profile(uid) { result, failure ->
            profile = result
            error = failure
            loading = false
        }
    }
    val current = profile
    when {
        loading -> LoadingScreen()
        error != null -> RetryScreen(error.orEmpty(), { attempt++ }, { repository.auth.signOut() })
        current == null -> ProfileSetupScreen(repository, uid) { attempt++ }
        else -> HomeScreen(repository, current, dark, toggleTheme) { profile = it }
    }
}
