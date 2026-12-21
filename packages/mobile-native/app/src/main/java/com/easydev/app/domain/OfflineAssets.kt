package com.easydev.app.domain

/**
 * Bundled offline assets: real, referenced models/fonts shipped inside the
 * APK (stored uncompressed — see `androidResources.noCompress` in
 * app/build.gradle.kts) so voice features work without a download step.
 *
 *  - Whisper ggml-tiny (multilingual, incl. Persian): on-device speech
 *    recognition model for whisper.cpp-style runtimes. The app extracts and
 *    verifies it (Settings → Offline assets, Media → Transcribe); server
 *    transcription (POST /v1/audio/transcriptions) stays the primary path
 *    until a native whisper runtime is linked.
 *  - Piper fa_IR-amir-medium (VITS ONNX, Persian TTS voice, CC0 dataset)
 *    plus its inference config JSON.
 *  - JetBrains Mono (res/font, OFL) — the code/terminal/mono face.
 *
 * Every entry carries its exact size and SHA-256; [com.easydev.app.data]
 * extraction code verifies both before marking an asset ready, and the
 * manifest JSON in assets/models/manifest.json mirrors this table.
 */
data class OfflineAsset(
    val id: String,
    /** Path inside assets/ (or res/font for fonts). */
    val path: String,
    val displayName: String,
    val purposeKey: String,
    val sizeBytes: Long,
    val sha256: String,
    val license: String,
    val sourceUrl: String,
)

object OfflineAssets {

    val WHISPER_TINY = OfflineAsset(
        id = "whisper-ggml-tiny",
        path = "models/ggml-tiny.bin",
        displayName = "Whisper tiny (multilingual)",
        purposeKey = "offline_whisper_purpose",
        sizeBytes = 77_691_713L,
        sha256 = "be07e048e1e599ad46341c8d2a135645097a538221678b7acdd1b1919c6e1b21",
        license = "MIT (OpenAI Whisper weights, whisper.cpp ggml conversion)",
        sourceUrl = "https://huggingface.co/ggerganov/whisper.cpp",
    )

    val PIPER_FA_AMIR = OfflineAsset(
        id = "piper-fa-ir-amir-medium",
        path = "models/fa_IR-amir-medium.onnx",
        displayName = "Piper fa_IR-amir (Persian voice)",
        purposeKey = "offline_piper_purpose",
        sizeBytes = 63_221_984L,
        sha256 = "e8c2f4c8381bec787bec81cedf6d0b32ddeb5eaeb136cc1c554014614eefe443",
        license = "CC0 dataset (Piper voices, rhasspy/piper-voices)",
        sourceUrl = "https://huggingface.co/rhasspy/piper-voices",
    )

    val PIPER_FA_AMIR_CONFIG = OfflineAsset(
        id = "piper-fa-ir-amir-config",
        path = "models/fa_IR-amir-medium.onnx.json",
        displayName = "Piper fa_IR-amir config",
        purposeKey = "offline_piper_config_purpose",
        sizeBytes = 6_067L,
        sha256 = "fd8f253ea8b1233416d13fecc224ac72aede19e6eaf10a8ec9002dae46969130",
        license = "CC0 dataset (Piper voices, rhasspy/piper-voices)",
        sourceUrl = "https://huggingface.co/rhasspy/piper-voices",
    )

    /** Model/config assets extracted to filesDir on demand. */
    val MODELS: List<OfflineAsset> = listOf(WHISPER_TINY, PIPER_FA_AMIR, PIPER_FA_AMIR_CONFIG)

    /** JetBrains Mono static weights in res/font (referenced by Type.kt). */
    val FONTS: List<OfflineAsset> = listOf(
        OfflineAsset(
            id = "jetbrains-mono-regular",
            path = "res/font/jetbrains_mono_regular.ttf",
            displayName = "JetBrains Mono Regular",
            purposeKey = "offline_font_purpose",
            sizeBytes = 273_900L,
            sha256 = "a0bf60ef0f83c5ed4d7a75d45838548b1f6873372dfac88f71804491898d138f",
            license = "SIL OFL 1.1 (assets/licenses/JetBrainsMono-OFL.txt)",
            sourceUrl = "https://github.com/JetBrains/JetBrainsMono",
        ),
        OfflineAsset(
            id = "jetbrains-mono-medium",
            path = "res/font/jetbrains_mono_medium.ttf",
            displayName = "JetBrains Mono Medium",
            purposeKey = "offline_font_purpose",
            sizeBytes = 273_860L,
            sha256 = "31c92d01a8a08528b718a43addf0ad3df0af2ca4b7b3290a452f70f358e14d3d",
            license = "SIL OFL 1.1 (assets/licenses/JetBrainsMono-OFL.txt)",
            sourceUrl = "https://github.com/JetBrains/JetBrainsMono",
        ),
        OfflineAsset(
            id = "jetbrains-mono-bold",
            path = "res/font/jetbrains_mono_bold.ttf",
            displayName = "JetBrains Mono Bold",
            purposeKey = "offline_font_purpose",
            sizeBytes = 277_828L,
            sha256 = "5590990c82e097397517f275f430af4546e1c45cff408bde4255dad142479dcb",
            license = "SIL OFL 1.1 (assets/licenses/JetBrainsMono-OFL.txt)",
            sourceUrl = "https://github.com/JetBrains/JetBrainsMono",
        ),
        OfflineAsset(
            id = "jetbrains-mono-italic",
            path = "res/font/jetbrains_mono_italic.ttf",
            displayName = "JetBrains Mono Italic",
            purposeKey = "offline_font_purpose",
            sizeBytes = 276_840L,
            sha256 = "9d0a1f7a708e6af183f1193b7e81d40da294f5c67682c085d8401c60aac8ded4",
            license = "SIL OFL 1.1 (assets/licenses/JetBrainsMono-OFL.txt)",
            sourceUrl = "https://github.com/JetBrains/JetBrainsMono",
        ),
    )

    val ALL: List<OfflineAsset> = MODELS + FONTS

    /** Exact bundled bytes for the manifest above (APK size math). */
    fun totalBytes(assets: List<OfflineAsset> = ALL): Long = assets.sumOf { it.sizeBytes }

    fun humanSize(bytes: Long): String = when {
        bytes >= 1024L * 1024 -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "$bytes B"
    }

    /**
     * Validates a ggml model header: magic 0x67676d6c ("ggml") followed by
     * the hparams block (n_vocab, n_audio_ctx, … as little-endian int32).
     * Returns the parsed hparams, or null when the bytes are not ggml —
     * used to prove the extracted Whisper file is a real model, not a stub.
     */
    fun parseGgmlHeader(bytes: ByteArray): GgmlHeader? {
        if (bytes.size < 4 + 11 * 4) return null
        fun int32At(offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or
                ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
                ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
                ((bytes[offset + 3].toInt() and 0xFF) shl 24)
        if (int32At(0) != GGML_MAGIC) return null
        return GgmlHeader(
            nVocab = int32At(4),
            nAudioCtx = int32At(8),
            nAudioState = int32At(12),
            nAudioHead = int32At(16),
            nAudioLayer = int32At(20),
            nTextCtx = int32At(24),
            nTextState = int32At(28),
            nTextHead = int32At(32),
            nTextLayer = int32At(36),
            nMels = int32At(40),
            f16 = int32At(44),
        )
    }

    /** 'ggml' as a little-endian int32 (0x67676d6c). */
    const val GGML_MAGIC: Int = 0x67676d6c
}

data class GgmlHeader(
    val nVocab: Int,
    val nAudioCtx: Int,
    val nAudioState: Int,
    val nAudioHead: Int,
    val nAudioLayer: Int,
    val nTextCtx: Int,
    val nTextState: Int,
    val nTextHead: Int,
    val nTextLayer: Int,
    val nMels: Int,
    val f16: Int,
) {
    /** Multilingual Whisper models have a >51k vocab (tiny.en is 51864). */
    val multilingual: Boolean get() = nVocab > 51_864
}
