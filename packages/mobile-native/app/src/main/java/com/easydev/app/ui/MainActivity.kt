package com.easydev.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.viewmodel.compose.viewModel
import com.easydev.app.data.Screen
import com.easydev.app.data.ChatTarget
import java.util.concurrent.Executor

class MainActivity : FragmentActivity() {

    private var pendingDeepLink by androidx.compose.runtime.mutableStateOf<String?>(null)
    private var pendingShare by androidx.compose.runtime.mutableStateOf<Intent?>(null)

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* best effort */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        pendingDeepLink = intent?.dataString
        if (intent?.action == Intent.ACTION_SEND ||
            intent?.action == Intent.ACTION_SEND_MULTIPLE
        ) {
            pendingShare = intent
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            val vm: AppViewModel = viewModel()
            val state by vm.state.collectAsState()

            LaunchedEffect(state.loading, pendingShare) {
                val share = pendingShare
                if (!state.loading && share != null) {
                    pendingShare = null
                    handleShare(share, vm)
                }
            }

            LaunchedEffect(state.loading, pendingDeepLink) {
                val link = pendingDeepLink
                if (!state.loading && link != null) {
                    pendingDeepLink = null
                    if (link.startsWith("easydev://auth")) {
                        val code = android.net.Uri.parse(link).getQueryParameter("code")
                        if (!code.isNullOrBlank()) vm.googleBrowserLogin(code)
                    } else if (link.startsWith("easydev://oauth")) {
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
        if (intent.action == Intent.ACTION_SEND ||
            intent.action == Intent.ACTION_SEND_MULTIPLE
        ) {
            pendingShare = intent
        }
    }

    /**
     * Shared text prefills the composer; shared files become pending
     * attachments. Nothing is sent without the user pressing send.
     */
    private fun handleShare(intent: Intent, vm: AppViewModel) {
        val text = intent.getStringExtra(Intent.EXTRA_TEXT)
        if (!text.isNullOrBlank()) vm.onSharedText(text)
        val uris = mutableListOf<android.net.Uri>()
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                ?.let { uris.addAll(it) }
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<android.net.Uri>(Intent.EXTRA_STREAM)
                ?.let { uris.add(it) }
        }
        uris.forEach { vm.addAttachment(it) }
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
        Box(
            modifier = Modifier.fillMaxSize().statusBarsPadding(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(32.dp),
            ) {
                EasyDevWordmark(fontSize = 38.sp)
                Spacer(Modifier.height(16.dp))
                Button(onClick = {
                    activity.authenticate(
                        title = Strings.t(lang, "unlock"),
                        subtitle = Strings.t(lang, "unlock_hint"),
                        onSuccess = { vm.setUnlocked() },
                        onError = { /* stay locked; user can retry */ },
                    )
                }, modifier = Modifier.height(52.dp)) {
                    Icon(
                        Icons.Filled.Lock, contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(Strings.t(lang, "unlock"))
                }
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

    // Unified single chat (see UnifiedChat.kt): Assistant, Coding agent
    // and Team are chat targets on one surface; sessions/files/terminal/
    // git/tools/skills/MCP/models/Connect/settings open as panels over
    // the chat. Auth is the only pre-chat gate. Windows gets the same
    // unified chat through the web UI its Electron shell loads.
    val coding = state.target == ChatTarget.CODING
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (state.reconnecting && coding) {
                ErrorBanner(
                    "${Strings.t(lang, "reconnecting")} (${state.reconnectAttempt})",
                    lang = lang,
                    retryLabel = Strings.t(lang, "retry"),
                    onRetry = { vm.retryError() },
                )
            } else if (state.offline && !state.connected && coding) {
                ErrorBanner(
                    Strings.t(lang, "offline_cached"),
                    lang = lang,
                    retryLabel = Strings.t(lang, "retry"),
                    onRetry = { vm.retryError() },
                )
            }
            state.error?.let { error ->
                ErrorBanner(
                    error,
                    lang = lang,
                    onDismiss = { vm.clearError() },
                    retryLabel = Strings.t(lang, "retry"),
                    onRetry = { vm.retryError() },
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                if (state.screen == Screen.AUTH) {
                    AuthScreen(state, vm)
                } else {
                    UnifiedChatScreen(state, vm) { enable ->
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
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Warning, contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(Strings.t(lang, "crash_title"))
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        Strings.t(lang, "crash_hint"),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Surface(
                        color = CodeBg, shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                crash,
                                color = CodeText, fontFamily = JetBrainsMono,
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
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Filled.Warning, contentDescription = null,
                        tint = LocalStatusColors.current.warn, modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(Strings.t(lang, "permission"))
                }
            },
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
                        color = CodeBg, shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "${perm.tool}  →  ${perm.target}",
                            color = LocalStatusColors.current.warn, fontFamily = JetBrainsMono,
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
