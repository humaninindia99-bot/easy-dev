package com.easydev.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.domain.OfflineAssets

/**
 * Bundled offline assets (Whisper tiny, Piper Persian voice, JetBrains
 * Mono) with exact sizes and extract + SHA-256 verify. Shared by the
 * Settings (media itself lives inside both chats).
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
