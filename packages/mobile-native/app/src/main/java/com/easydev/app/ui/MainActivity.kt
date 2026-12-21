package com.easydev.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.easydev.app.data.Screen
import com.easydev.app.domain.AppMode
import java.util.concurrent.Executor

class MainActivity : FragmentActivity() {

    private var pendingDeepLink by androidx.compose.runtime.mutableStateOf<String?>(null)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* best effort */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingDeepLink = intent?.dataString
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val vm: AppViewModel = viewModel()
            val state by vm.state.collectAsState()

            LaunchedEffect(state.loading, pendingDeepLink) {
                val link = pendingDeepLink
                if (!state.loading && link != null) {
                    pendingDeepLink = null
                    if (link.startsWith("easydev://oauth")) {
                        vm.onOAuthReturn()
                    } else {
                        vm.importQr(link)
                    }
                }
            }

            EasyDevTheme(state.settings.theme, state.settings.fontScale) {
                val direction = if (state.settings.language == "fa") {
                    LayoutDirection.Rtl
                } else LayoutDirection.Ltr
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    EasyDevRoot(state, vm, activity = this@MainActivity)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingDeepLink = intent.dataString
    }

    /** Shows the system biometric / device-credential prompt. */
    fun authenticate(title: String, subtitle: String, onSuccess: () -> Unit, onError: (String) -> Unit) {
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        val can = BiometricManager.from(this).canAuthenticate(authenticators)
        if (can != BiometricManager.BIOMETRIC_SUCCESS) {
            onError("Biometric / device credential not available ($can)")
            return
        }
        val executor: Executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this, executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onError(errString.toString())
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }
}

@Composable
private fun EasyDevRoot(state: UiState, vm: AppViewModel, activity: MainActivity) {
    val lang = state.settings.language
    val snackbar = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(state.notice) {
        state.notice?.let {
            snackbar.showSnackbar(it)
            vm.clearNotice()
        }
    }

    // Biometric lock gate
    if (!state.unlocked) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(32.dp),
            ) {
                Text("easydev", fontFamily = FontFamily.Monospace, fontSize = 32.sp,
                    fontWeight = FontWeight.ExtraBold, color = AccentGreen)
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                    activity.authenticate(
                        title = Strings.t(lang, "unlock"),
                        subtitle = Strings.t(lang, "unlock_hint"),
                        onSuccess = { vm.setUnlocked() },
                        onError = { /* stay locked; user can retry */ },
                    )
                }) { Text("🔒 ${Strings.t(lang, "unlock")}") }
            }
        }
        LaunchedEffect(Unit) {
            activity.authenticate(
                title = Strings.t(lang, "unlock"),
                subtitle = Strings.t(lang, "unlock_hint"),
                onSuccess = { vm.setUnlocked() },
                onError = { /* stay locked */ },
            )
        }
        return
    }

    if (state.loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            LoadingState(Strings.t(lang, "loading"))
        }
        return
    }

    // Offline mode (cached data) keeps the full UI reachable read-only.
    // Assistant mode only needs an account; Coding needs a server.
    val assistant = state.appMode == AppMode.ASSISTANT
    val showNav = when {
        state.screen == Screen.AUTH || state.screen == Screen.CONNECT -> false
        assistant -> state.accountEmail != null
        else -> state.connected || state.offline
    }
    val showModeSwitch = state.accountEmail != null &&
        state.screen != Screen.AUTH && state.screen != Screen.CONNECT &&
        state.screen != Screen.CONNECT_AI
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (showNav) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    val items = if (assistant) listOf(
                        Screen.ASSISTANT to ("✨" to Strings.t(lang, "chat")),
                        Screen.CONNECT_AI to ("🔌" to Strings.t(lang, "connect_ai")),
                        Screen.SETTINGS to ("⚙" to Strings.t(lang, "settings")),
                    ) else listOf(
                        Screen.CHAT to ("💬" to Strings.t(lang, "chat")),
                        Screen.SESSIONS to ("🗂" to Strings.t(lang, "sessions")),
                        Screen.FILES to ("📁" to Strings.t(lang, "files")),
                        Screen.TERMINAL to ("⌨" to Strings.t(lang, "terminal")),
                        Screen.GIT to ("⎇" to Strings.t(lang, "git")),
                        Screen.SETTINGS to ("⚙" to Strings.t(lang, "settings")),
                    )
                    items.forEach { (screen, iconLabel) ->
                        NavigationBarItem(
                            selected = state.screen == screen,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                vm.go(screen)
                            },
                            icon = { Text(iconLabel.first, fontSize = 17.sp) },
                            label = { Text(iconLabel.second, fontSize = 10.sp, maxLines = 1) },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (showModeSwitch) ModeSwitch(state, vm)
            if (state.reconnecting && !assistant) {
                ErrorBanner(
                    "${Strings.t(lang, "reconnecting")} (${state.reconnectAttempt})",
                    retryLabel = Strings.t(lang, "retry"),
                    onRetry = { vm.retryError() },
                )
            } else if (state.offline && !state.connected && !assistant) {
                ErrorBanner(
                    Strings.t(lang, "offline_cached"),
                    retryLabel = Strings.t(lang, "retry"),
                    onRetry = { vm.retryError() },
                )
            }
            state.error?.let { error ->
                ErrorBanner(
                    error,
                    onDismiss = { vm.clearError() },
                    retryLabel = Strings.t(lang, "retry"),
                    onRetry = { vm.retryError() },
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when {
                    state.screen == Screen.AUTH -> AuthScreen(state, vm)
                    state.screen == Screen.CONNECT_AI -> ConnectAiScreen(state, vm)
                    state.screen == Screen.ASSISTANT -> AssistantScreen(state, vm)
                    state.screen == Screen.CONNECT ||
                        (!state.connected && !state.offline && !assistant) ->
                        ConnectScreen(state, vm)
                    state.screen == Screen.CHAT -> ChatScreen(state, vm)
                    state.screen == Screen.SESSIONS -> SessionsScreen(state, vm)
                    state.screen == Screen.FILES -> FilesScreen(state, vm)
                    state.screen == Screen.TERMINAL -> TerminalScreen(state, vm)
                    state.screen == Screen.GIT -> GitScreen(state, vm)
                    state.screen == Screen.SETTINGS -> SettingsScreen(state, vm) { enable ->
                        if (enable) {
                            activity.authenticate(
                                title = Strings.t(lang, "biometric"),
                                subtitle = Strings.t(lang, "unlock_hint"),
                                onSuccess = { vm.updateSettings { it.copy(biometricLock = true) } },
                                onError = { vm.updateSettings { it.copy(biometricLock = false) } },
                            )
                        } else {
                            vm.updateSettings { it.copy(biometricLock = false) }
                        }
                    }
                }
            }
        }
    }

    // Last-crash dialog (recorded by CrashHandler on a previous run)
    state.lastCrash?.let { crash ->
        val context = LocalContext.current
        AlertDialog(
            onDismissRequest = { vm.dismissCrash() },
            title = { Text("⚠ ${Strings.t(lang, "crash_title")}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        Strings.t(lang, "crash_hint"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = CodeBg, shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                crash,
                                color = TextDark, fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp, lineHeight = 14.sp,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { copyToClipboard(context, "crash log", crash) }) {
                        Text(Strings.t(lang, "copy"))
                    }
                    Button(onClick = { vm.dismissCrash() }) {
                        Text(Strings.t(lang, "dismiss"))
                    }
                }
            },
        )
    }

    // Permission dialog (queue head)
    state.permissions.firstOrNull()?.let { perm ->
        AlertDialog(
            onDismissRequest = { /* must answer explicitly */ },
            title = { Text("⚠ ${Strings.t(lang, "permission")}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (state.permissions.size > 1) {
                        Text(
                            "+${state.permissions.size - 1}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Surface(
                        color = CodeBg, shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "${perm.tool}  →  ${perm.target}",
                            color = Amber, fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp, lineHeight = 18.sp,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        vm.answerPermission(perm, "reject")
                    }) {
                        Text(Strings.t(lang, "reject"), color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { vm.answerPermission(perm, "always") }) {
                        Text(Strings.t(lang, "allow_always"))
                    }
                    Button(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        vm.answerPermission(perm, "once")
                    }) { Text(Strings.t(lang, "allow_once")) }
                }
            },
        )
    }

    // Diff dialog
    state.diff?.let { diff ->
        AlertDialog(
            onDismissRequest = { vm.clearDiff() },
            title = { Text(Strings.t(lang, "changes")) },
            text = {
                Box(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    DiffView(diff, lang)
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.clearDiff() }) { Text(Strings.t(lang, "close")) }
            },
        )
    }
}
