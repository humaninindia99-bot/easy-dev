package com.easydev.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.easydev.app.data.MessageAttachment
import com.easydev.app.domain.AttachmentKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Small Claude-like thumbnails for attachments — never a filename row. */
@Composable
fun AttachmentThumbs(
    attachments: List<MessageAttachment>,
    lang: String,
    generatedFullWidth: Boolean = false,
) {
    if (attachments.isEmpty()) return
    val generated = attachments.filter { it.generated && it.kind == "image" }
    val rest = attachments.filterNot { it.generated && it.kind == "image" }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (rest.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                rest.forEach { att -> AttachmentThumb(att, lang) }
            }
        }
        generated.forEach { att ->
            val bitmap = rememberBitmap(att)
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = Strings.t(lang, "generated_image"),
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(6.dp))
                        .border(
                            1.dp, MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(6.dp),
                        ),
                )
            } else {
                AttachmentThumb(att, lang)
            }
        }
        if (!generatedFullWidth && generated.isEmpty()) Unit
    }
}

@Composable
private fun AttachmentThumb(att: MessageAttachment, lang: String) {
    val bitmap = rememberBitmap(att)
    Box(
        modifier = Modifier.size(76.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = Strings.t(
                    lang,
                    when (att.kind) {
                        "video" -> "attachment_video"
                        "audio" -> "attachment_audio"
                        else -> "attachment_image"
                    },
                ),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(76.dp),
            )
            if (att.kind == "video") {
                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                    shape = CircleShape,
                    modifier = Modifier.size(30.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        GlyphIcon(Glyph.PLAY, size = 14.dp, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GlyphIcon(
                    when (att.kind) {
                        "audio" -> Glyph.MIC
                        "image" -> Glyph.IMAGE
                        else -> Glyph.FILE
                    },
                    size = 24.dp,
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    Strings.t(
                        lang,
                        when (att.kind) {
                            "video" -> "attachment_video"
                            "audio" -> "attachment_audio"
                            "image" -> "attachment_image"
                            else -> "attachment_file"
                        },
                    ),
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun rememberBitmap(att: MessageAttachment): Bitmap? {
    val context = LocalContext.current
    val state = produceState<Bitmap?>(initialValue = null, att) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    !att.imageBase64.isNullOrBlank() -> {
                        val bytes = Base64.decode(att.imageBase64, Base64.DEFAULT)
                        decodeSampled(bytes)
                    }
                    att.kind == "image" && !att.uri.isNullOrBlank() -> {
                        context.contentResolver.openInputStream(Uri.parse(att.uri))?.use {
                            decodeSampled(it.readBytes())
                        }
                    }
                    att.kind == "video" && !att.uri.isNullOrBlank() -> {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, Uri.parse(att.uri))
                            retriever.getFrameAtTime(0)
                        } finally {
                            runCatching { retriever.release() }
                        }
                    }
                    else -> null
                }
            }.getOrNull()
        }
    }
    return state.value
}

private fun decodeSampled(bytes: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (bounds.outWidth / sample > 1024 || bounds.outHeight / sample > 1024) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
}

/** Pending attachments above the composer: thumbnails + tiny status. */
@Composable
fun PendingAttachmentRow(
    attachments: List<PendingAttachment>,
    uploading: Boolean,
    lang: String,
    onRemove: (String) -> Unit,
    onRetry: (String) -> Unit,
) {
    if (attachments.isEmpty() && !uploading) return
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
    ) {
        attachments.forEach { att ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box {
                    AttachmentThumb(
                        MessageAttachment(
                            kind = when (att.kind) {
                                AttachmentKind.IMAGE -> "image"
                                AttachmentKind.VIDEO -> "video"
                                AttachmentKind.AUDIO -> "audio"
                                else -> "file"
                            },
                            name = att.name,
                            mime = att.mime,
                            uri = att.uri?.toString(),
                            imageBase64 = att.dataUri
                                ?.substringAfter("base64,", "")
                                ?.takeIf { it.isNotBlank() },
                        ),
                        lang,
                    )
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = CircleShape,
                        modifier = Modifier.align(Alignment.TopEnd)
                            .size(24.dp)
                            .clickable { onRemove(att.id) },
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = Strings.t(lang, "remove"),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    if (att.uploading) {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center).size(22.dp),
                            strokeWidth = 2.5.dp,
                        )
                    }
                }
                when {
                    att.error != null -> TextButton(
                        onClick = { onRetry(att.id) },
                        modifier = Modifier.heightIn(min = 36.dp),
                    ) {
                        Text(
                            Strings.t(lang, "upload_retry"),
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    att.uploading -> Text(
                        Strings.t(lang, "uploading"),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Text(
                        Strings.t(lang, "attachment_ready"),
                        fontSize = 11.sp,
                        color = LocalStatusColors.current.ok,
                    )
                }
            }
        }
        if (uploading && attachments.none { it.uploading }) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(Strings.t(lang, "uploading"), fontSize = 12.sp)
        }
    }
}

/** Inline image generation (replaces the old Media Studio screen). */
@Composable
fun GenerateImageDialog(
    lang: String,
    busy: Boolean,
    onDismiss: () -> Unit,
    onGenerate: (String) -> Unit,
) {
    var prompt by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlyphIcon(Glyph.SPARKLE, size = 20.dp, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(Strings.t(lang, "media_generate"))
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    Strings.t(lang, "media_generate_hint"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = prompt,
                    onValueChange = { prompt = it },
                    label = { Text(Strings.t(lang, "media_prompt")) },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 72.dp),
                    maxLines = 4,
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onGenerate(prompt.trim()) },
                enabled = prompt.isNotBlank() && !busy,
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        Modifier.size(15.dp), strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(7.dp))
                }
                Text(Strings.t(lang, "media_generate_btn"))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(Strings.t(lang, "close")) }
        },
    )
}

/**
 * The composer's "+" attach button (spec section 9): file, gallery or
 * camera, in both the assistant and coding conversations. Gallery uses
 * the system photo picker (no storage permission); camera uses the
 * preview contract and writes a JPEG to cache, so no FileProvider or
 * CAMERA permission grant is needed for the capture itself.
 */
@Composable
fun AttachButton(
    lang: String,
    onFiles: (List<Uri>) -> Unit,
    onGallery: (Uri) -> Unit,
    onCameraFile: (java.io.File) -> Unit,
) {
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    val filePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> if (uris.isNotEmpty()) onFiles(uris) }
    val galleryPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onGallery(uri) }
    val cameraLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.TakePicturePreview()
    ) { bitmap ->
        if (bitmap != null) {
            val file = java.io.File(
                context.cacheDir,
                "camera-${System.currentTimeMillis()}.jpg",
            )
            runCatching {
                file.outputStream().use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                }
            }.onSuccess { onCameraFile(file) }
        }
    }
    Box {
        androidx.compose.material3.IconButton(
            onClick = { menuOpen = true },
            modifier = Modifier.size(44.dp),
        ) {
            GlyphIcon(
                Glyph.PLUS, size = 20.dp,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                description = Strings.t(lang, "attach_file"),
            )
        }
        androidx.compose.material3.DropdownMenu(
            expanded = menuOpen,
            onDismissRequest = { menuOpen = false },
        ) {
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(Strings.t(lang, "attach_gallery")) },
                leadingIcon = { GlyphIcon(Glyph.IMAGE, size = 18.dp) },
                onClick = {
                    menuOpen = false
                    galleryPicker.launch(
                        androidx.activity.result.PickVisualMediaRequest(
                            androidx.activity.result.contract.ActivityResultContracts
                                .PickVisualMedia.ImageOnly,
                        ),
                    )
                },
            )
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(Strings.t(lang, "attach_camera")) },
                leadingIcon = { GlyphIcon(Glyph.IMAGE, size = 18.dp) },
                onClick = {
                    menuOpen = false
                    cameraLauncher.launch(null)
                },
            )
            androidx.compose.material3.DropdownMenuItem(
                text = { Text(Strings.t(lang, "attach_document")) },
                leadingIcon = { GlyphIcon(Glyph.FILE, size = 18.dp) },
                onClick = {
                    menuOpen = false
                    filePicker.launch(com.easydev.app.domain.Zen.PICKER_MIME_TYPES)
                },
            )
        }
    }
}
