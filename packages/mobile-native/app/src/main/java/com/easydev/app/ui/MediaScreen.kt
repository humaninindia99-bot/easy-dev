package com.easydev.app.ui

import android.Manifest
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.domain.OfflineAssets
import com.easydev.app.domain.Zen

/**
 * Media studio: generate image (POST /media/generate-image), analyze a
 * file (POST /media/upload), transcribe voice
 * (POST /v1/audio/transcriptions) — plus the bundled offline models
 * (Whisper tiny + Piper Persian voice) with extract/verify.
 */
@Composable
fun MediaScreen(state: UiState, vm: AppViewModel) {
    val lang = state.settings.language
    val context = LocalContext.current
    var prompt by remember { mutableStateOf("") }
    var recording by remember { mutableStateOf(false) }
    val recorder = remember { VoiceRecorder(context) }
    DisposableEffect(Unit) { onDispose { recorder.cancel() } }
    LaunchedEffect(Unit) { vm.refreshOfflineStatus() }

    val analyzePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.analyzeMedia(uri) }
    val audioPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) vm.transcribeMedia(uri) }

    fun toggleRecording() {
        if (recording) {
            recording = false
            recorder.stop()?.let { vm.transcribeRecorded(it) }
        } else if (recorder.start()) {
            recording = true
        }
    }
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> if (granted) toggleRecording() }

    Column(
        modifier = Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlyphIcon(
                Glyph.SPARKLE, size = 22.dp,
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    Strings.t(lang, "media_title"),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    Strings.t(lang, "media_hint"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 19.sp,
                )
            }
            if (state.mediaBusy) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }

        // ---- Generate image ----
        MediaCard(
            glyph = Glyph.IMAGE,
            title = Strings.t(lang, "media_generate"),
            hint = Strings.t(lang, "media_generate_hint"),
        ) {
            OutlinedTextField(
                value = prompt, onValueChange = { prompt = it },
                label = { Text(Strings.t(lang, "media_prompt")) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
                maxLines = 4,
            )
            Button(
                onClick = { vm.generateImage(prompt) },
                enabled = prompt.isNotBlank() && !state.mediaBusy,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                GlyphIcon(Glyph.SPARKLE, size = 16.dp)
                Spacer(Modifier.width(7.dp))
                Text(
                    if (state.mediaBusy) Strings.t(lang, "media_working")
                    else Strings.t(lang, "media_generate_btn"),
                    fontWeight = FontWeight.Bold,
                )
            }
            state.mediaImageBase64?.let { base64 ->
                val bitmap = remember(base64) {
                    runCatching {
                        val bytes = Base64.decode(base64, Base64.DEFAULT)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    }.getOrNull()
                }
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = Strings.t(lang, "media_generate"),
                        modifier = Modifier.fillMaxWidth()
                            .border(
                                1.dp, MaterialTheme.colorScheme.outlineVariant,
                                RoundedCornerShape(16.dp),
                            ),
                    )
                }
                OutlinedButton(
                    onClick = { vm.attachGeneratedImage() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    GlyphIcon(Glyph.ATTACH, size = 16.dp)
                    Spacer(Modifier.width(7.dp))
                    Text(Strings.t(lang, "media_attach_image"))
                }
            }
            state.mediaImageUrl?.takeIf { state.mediaImageBase64 == null }?.let { url ->
                LtrIsolate {
                    Text(
                        url, style = statStyle(11.5f),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // ---- Analyze file ----
        MediaCard(
            glyph = Glyph.FILE,
            title = Strings.t(lang, "media_analyze"),
            hint = Strings.t(lang, "media_analyze_hint"),
        ) {
            Button(
                onClick = { analyzePicker.launch(Zen.PICKER_MIME_TYPES) },
                enabled = !state.mediaBusy,
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                GlyphIcon(Glyph.ATTACH, size = 16.dp)
                Spacer(Modifier.width(7.dp))
                Text(Strings.t(lang, "media_analyze_btn"), fontWeight = FontWeight.Bold)
            }
        }

        // ---- Transcribe voice ----
        MediaCard(
            glyph = Glyph.MIC,
            title = Strings.t(lang, "media_transcribe"),
            hint = Strings.t(lang, "media_transcribe_hint"),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { micPermission.launch(Manifest.permission.RECORD_AUDIO) },
                    enabled = !state.mediaBusy,
                    modifier = Modifier.weight(1f).height(50.dp),
                ) {
                    GlyphIcon(if (recording) Glyph.STOP else Glyph.MIC, size = 16.dp)
                    Spacer(Modifier.width(7.dp))
                    Text(
                        if (recording) Strings.t(lang, "stop_recording")
                        else Strings.t(lang, "media_record_btn"),
                        fontWeight = FontWeight.Bold,
                    )
                }
                OutlinedButton(
                    onClick = { audioPicker.launch(arrayOf("audio/*")) },
                    enabled = !state.mediaBusy,
                    modifier = Modifier.weight(1f).height(50.dp),
                ) {
                    Text(Strings.t(lang, "media_pick_audio"))
                }
            }
            if (recording) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HealthDot(
                        LocalStatusColors.current.err,
                        description = Strings.t(lang, "recording"), size = 9,
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        Strings.t(lang, "recording"),
                        color = LocalStatusColors.current.err, fontSize = 12.5.sp,
                    )
                }
            }
        }

        // ---- Result ----
        val resultText = state.mediaResultText
        if (resultText != null) {
            MediaCard(
                glyph = Glyph.CHECKLIST,
                title = state.mediaResultTitle ?: Strings.t(lang, "media_result"),
                hint = null,
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Text(
                            resultText,
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 23.sp,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { copyToClipboard(context, "media result", resultText) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        GlyphIcon(Glyph.COPY, size = 15.dp)
                        Spacer(Modifier.width(6.dp))
                        Text(Strings.t(lang, "copy"))
                    }
                    Button(
                        onClick = { vm.sendMediaResultToAssistant() },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    ) {
                        Text(Strings.t(lang, "media_send_to_chat"))
                    }
                }
            }
        }

        // ---- Bundled offline models ----
        SectionTitle(Strings.t(lang, "settings_offline"))
        OfflineAssetsSection(state, vm, lang)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun MediaCard(
    glyph: Glyph,
    title: String,
    hint: String?,
    content: @Composable () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
            .border(
                1.dp, MaterialTheme.colorScheme.outlineVariant,
                MaterialTheme.shapes.large,
            ),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        GlyphIcon(
                            glyph, size = 19.dp,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
            }
            if (hint != null) {
                Text(
                    hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 19.sp,
                )
            }
            content()
        }
    }
}

/**
 * Bundled offline assets (Whisper tiny, Piper Persian voice, JetBrains
 * Mono) with exact sizes and extract + SHA-256 verify. Shared by the
 * Media studio and Settings.
 */
@Composable
fun OfflineAssetsSection(state: UiState, vm: AppViewModel, lang: String) {
    val statuses = state.offlineStatuses.associateBy { it.asset.id }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            Strings.t(lang, "offline_hint"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 19.sp,
        )
        OfflineAssets.ALL.forEach { asset ->
            val status = statuses[asset.id]
            val isFont = asset.path.startsWith("res/font")
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
                    .border(
                        1.dp, MaterialTheme.colorScheme.outlineVariant,
                        MaterialTheme.shapes.medium,
                    ),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HealthDot(
                            color = when {
                                status?.verified == true || isFont ->
                                    LocalStatusColors.current.ok
                                status?.extracted == true ->
                                    LocalStatusColors.current.warn
                                else -> MaterialTheme.colorScheme.outline
                            },
                            size = 9,
                        )
                        LtrIsolate {
                            Text(
                                asset.displayName,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text(
                            OfflineAssets.humanSize(asset.sizeBytes),
                            style = statStyle(11.5f, FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Text(
                        Strings.t(lang, asset.purposeKey),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        when {
                            isFont -> Strings.t(lang, "offline_ready")
                            status?.verified == true ->
                                Strings.t(lang, "offline_verified")
                            status?.extracted == true -> Strings.t(lang, "offline_ready")
                            else -> Strings.t(lang, "offline_not_extracted")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status?.verified == true || isFont) {
                            LocalStatusColors.current.ok
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                    status?.detail?.let { detail ->
                        LtrIsolate {
                            Text(
                                detail, style = statStyle(11f),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    LtrIsolate {
                        Text(
                            asset.license, style = statStyle(10.5f),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                "${Strings.t(lang, "offline_total")}: " +
                    OfflineAssets.humanSize(OfflineAssets.totalBytes()),
                style = statStyle(12f, FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = { vm.extractOfflineAssets() },
                enabled = !state.offlineBusy,
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                if (state.offlineBusy) {
                    CircularProgressIndicator(
                        Modifier.size(16.dp), strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(7.dp))
                }
                Text(Strings.t(lang, "offline_extract"), fontSize = 13.sp)
            }
        }
    }
}
