package com.easydev.app.data

import android.content.Context
import com.easydev.app.domain.GgmlHeader
import com.easydev.app.domain.OfflineAsset
import com.easydev.app.domain.OfflineAssets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Extracts/verifies the bundled offline models (see domain/OfflineAssets).
 * Assets are stored uncompressed in the APK, so extraction is a straight
 * copy into filesDir/models; every file is checked against the manifest
 * size + SHA-256 before it is reported ready. The extracted paths are what
 * a native whisper.cpp / Piper runtime would open — the UI surfaces them
 * (Settings → Offline assets, Media → Transcribe) instead of pretending
 * inference already runs on-device.
 */
object OfflineAssetStore {

    data class AssetStatus(
        val asset: OfflineAsset,
        val extracted: Boolean,
        val verified: Boolean,
        val extractedPath: String? = null,
        val detail: String? = null,
    )

    fun modelsDir(context: Context): File =
        File(context.filesDir, "models").apply { mkdirs() }

    fun extractedFile(context: Context, asset: OfflineAsset): File =
        File(modelsDir(context), File(asset.path).name)

    /** Status without hashing (cheap): presence + exact size. */
    fun status(context: Context): List<AssetStatus> =
        OfflineAssets.MODELS.map { asset ->
            val file = extractedFile(context, asset)
            val present = file.isFile && file.length() == asset.sizeBytes
            AssetStatus(
                asset = asset,
                extracted = present,
                verified = false,
                extractedPath = if (present) file.absolutePath else null,
            )
        }

    /**
     * Extracts every model asset (skipping already-correct files), verifies
     * SHA-256 of each extracted file, and parses the Whisper ggml header +
     * Piper config so the caller can show real model facts.
     */
    suspend fun extractAndVerify(context: Context): List<AssetStatus> =
        withContext(Dispatchers.IO) {
            OfflineAssets.MODELS.map { asset ->
                runCatching {
                    val target = extractedFile(context, asset)
                    if (!target.isFile || target.length() != asset.sizeBytes) {
                        val tmp = File(target.parentFile, target.name + ".tmp")
                        context.assets.open(asset.path).use { input ->
                            tmp.outputStream().use { output -> input.copyTo(output, 256 * 1024) }
                        }
                        check(tmp.length() == asset.sizeBytes) {
                            "size mismatch for ${asset.id}: ${tmp.length()} != ${asset.sizeBytes}"
                        }
                        if (target.exists()) target.delete()
                        check(tmp.renameTo(target)) { "cannot move ${asset.id} into place" }
                    }
                    val digest = sha256(target)
                    AssetStatus(
                        asset = asset,
                        extracted = true,
                        verified = digest == asset.sha256,
                        extractedPath = target.absolutePath,
                        detail = detailFor(asset, target),
                    )
                }.getOrElse { e ->
                    AssetStatus(
                        asset = asset,
                        extracted = false,
                        verified = false,
                        detail = e.message,
                    )
                }
            }
        }

    /** Real facts read back from the extracted file itself. */
    private fun detailFor(asset: OfflineAsset, file: File): String? = when (asset.id) {
        OfflineAssets.WHISPER_TINY.id -> {
            val head = ByteArray(48)
            file.inputStream().use { it.read(head) }
            val header: GgmlHeader? = OfflineAssets.parseGgmlHeader(head)
            header?.let {
                "ggml · vocab ${it.nVocab} · ${if (it.multilingual) "multilingual" else "english"} · " +
                    "audio ${it.nAudioLayer} layers · mels ${it.nMels}"
            }
        }
        OfflineAssets.PIPER_FA_AMIR_CONFIG.id -> runCatching {
            val json = JSONObject(file.readText())
            val rate = json.optJSONObject("audio")?.optInt("sample_rate") ?: 0
            val speakers = json.optInt("num_speakers", 1)
            val voice = json.optJSONObject("espeak")?.optString("voice").orEmpty()
            "Piper VITS · espeak voice $voice · $rate Hz · $speakers speaker"
        }.getOrNull()
        else -> null
    }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
