package com.easydev.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.sp
import android.content.Intent
import android.net.Uri
import com.easydev.app.domain.CompanionDefaults
import com.easydev.app.domain.Urls
import kotlinx.coroutines.launch

/**
 * First screen: register / log in to the companion server.
 * The companion URL is pre-filled (works out of the box) and editable.
 */
@Composable
fun AuthScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    val haptics = LocalHapticFeedback.current
    var registerMode by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var email by remember(state.accountEmail) { mutableStateOf(state.accountEmail ?: "") }
    var password by remember { mutableStateOf("") }
    var companionUrl by remember(state.companionUrl) { mutableStateOf(state.companionUrl) }
    var showAdvanced by remember { mutableStateOf(false) }
    var addServerMode by remember { mutableStateOf(false) }
    var serverName by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf("") }
    var serverToken by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var googleBusy by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxSize().statusBarsPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(Modifier.height(36.dp))
        // Wordmark is always LTR (see Wordmark.kt) — in the Persian RTL
        // layout the old three-Text Row rendered "_deveasy".
        EasyDevWordmark(fontSize = 44.sp)
        Text(
            Strings.t(lang, "auth_hint"),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 22.sp,
        )
        Spacer(Modifier.height(4.dp))

        // Logged in but no server yet / choosing a server.
        if (state.accountEmail != null && !state.connected) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "${Strings.t(lang, "welcome")}${state.accountName?.let { ", $it" } ?: ""}",
                        fontWeight = FontWeight.Bold,
                    )
                    Text(state.accountEmail, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.companionServers.isNotEmpty()) {
                        SectionTitle(Strings.t(lang, "my_servers"))
                        state.companionServers.forEach { server ->
                            OutlinedButton(
                                onClick = { vm.selectCompanionServer(server) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("${server.name}  ·  ${server.url}", fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                    TextButton(
                        onClick = { addServerMode = !addServerMode },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Text("+ ${Strings.t(lang, "add_my_server")}")
                    }
                    if (addServerMode) {
                        OutlinedTextField(
                            value = serverName, onValueChange = { serverName = it },
                            label = { Text(Strings.t(lang, "server_name")) },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                        )
                        OutlinedTextField(
                            value = serverUrl, onValueChange = { serverUrl = it },
                            label = { Text(Strings.t(lang, "server_url")) },
                            placeholder = { Text("https://host:4096") },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        )
                        OutlinedTextField(
                            value = serverToken, onValueChange = { serverToken = it },
                            label = { Text(Strings.t(lang, "token")) },
                            modifier = Modifier.fillMaxWidth(), singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                        )
                        Button(
                            onClick = { vm.addCompanionServer(serverName, serverUrl, serverToken) },
                            enabled = serverUrl.isNotBlank() && !state.busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(Strings.t(lang, "add_my_server")) }
                    }
                    TextButton(onClick = { vm.logout() }) {
                        Text(Strings.t(lang, "logout"), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }

        // Login / register tabs
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(modifier = Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    onClick = { registerMode = false },
                    enabled = registerMode,
                    modifier = Modifier.weight(1f),
                ) { Text(Strings.t(lang, "login")) }
                Button(
                    onClick = { registerMode = true },
                    enabled = !registerMode,
                    modifier = Modifier.weight(1f),
                ) { Text(Strings.t(lang, "register")) }
            }
        }

        if (registerMode) {
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text(Strings.t(lang, "your_name")) },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
            )
        }
        OutlinedTextField(
            value = email, onValueChange = { email = it },
            label = { Text(Strings.t(lang, "email")) },
            placeholder = { Text("you@example.com") },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
        )
        OutlinedTextField(
            value = password, onValueChange = { password = it },
            label = { Text(Strings.t(lang, "password")) },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )

        TextButton(
            onClick = { showAdvanced = !showAdvanced },
            modifier = Modifier.heightIn(min = 48.dp),
        ) {
            Icon(
                if (showAdvanced) Icons.Filled.KeyboardArrowDown
                else Icons.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                "${Strings.t(lang, "companion_url")}: " + companionUrl.ltrIsolate(),
                fontSize = 12.sp, fontFamily = JetBrainsMono,
            )
        }
        if (showAdvanced) {
            OutlinedTextField(
                value = companionUrl, onValueChange = { companionUrl = it },
                label = { Text(Strings.t(lang, "companion_url")) },
                placeholder = { Text(CompanionDefaults.DEFAULT_URL) },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )
        }

        Button(
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                if (registerMode) {
                    vm.register(companionUrl, email, password, name.ifBlank { null })
                } else {
                    vm.login(companionUrl, email, password)
                }
            },
            enabled = email.isNotBlank() && password.isNotEmpty() && !state.busy,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            shape = MaterialTheme.shapes.medium,
        ) {
            if (state.busy) {
                CircularProgressIndicator(
                    Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            } else {
                Text(
                    if (registerMode) Strings.t(lang, "register") else Strings.t(lang, "login"),
                    fontWeight = FontWeight.Bold, fontSize = 16.sp,
                )
            }
        }

        Spacer(Modifier.height(8.dp))
        // Continue with Google (Credential Manager). Graceful when the build
        // has no GOOGLE_WEB_CLIENT_ID yet.
        OutlinedButton(
            onClick = {
                if (!GoogleSignIn.configured) {
                    vm.showGoogleNotConfigured()
                } else if (!googleBusy) {
                    googleBusy = true
                    scope.launch {
                        when (val result = GoogleSignIn.requestIdToken(context)) {
                            is GoogleSignIn.Result.Success ->
                                vm.googleLogin(companionUrl, result.idToken)
                            is GoogleSignIn.Result.Failure ->
                                if (result.noAccount) {
                                    // No Google account on device: browser OAuth,
                                    // returns via easydev://auth deep link.
                                    val base = Urls.normalize(companionUrl)
                                        ?: CompanionDefaults.DEFAULT_URL
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse("$base/auth/oauth/google/start?client=android"),
                                            )
                                        )
                                    }.onFailure { vm.showGoogleError(result.message) }
                                } else if (!result.cancelled) {
                                    vm.showGoogleError(result.message)
                                }
                        }
                        googleBusy = false
                    }
                }
            },
            enabled = !state.busy && !googleBusy,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = MaterialTheme.shapes.medium,
        ) {
            if (googleBusy) {
                CircularProgressIndicator(Modifier.height(18.dp).width(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text("G  ${Strings.t(lang, "google_signin")}", fontWeight = FontWeight.Bold)
        }
        if (!GoogleSignIn.configured) {
            Text(
                Strings.t(lang, "google_disabled"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 19.sp,
            )
        }
        OutlinedButton(onClick = { vm.showDirectMode() }, modifier = Modifier.fillMaxWidth()) {
            Text(Strings.t(lang, "direct_mode"))
        }
        OutlinedButton(
            onClick = { vm.updateSettings { it.copy(language = if (lang == "fa") "en" else "fa") } },
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (lang == "fa") "English" else "فارسی") }
    }
}
