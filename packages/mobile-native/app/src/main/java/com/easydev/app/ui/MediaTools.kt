package com.easydev.app.ui

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.speech.tts.TextToSpeech
import java.io.File
import java.util.Locale

/**
 * Text-to-speech for assistant answers (Android TTS, Persian + English).
 * Language follows the app language, with an English fallback when the
 * device has no Persian voice installed.
 */
class TtsSpeaker(context: Context) {
    private var ready = false
    private val tts = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
    }

    fun speak(text: String, lang: String) {
        if (!ready || text.isBlank()) return
        val locale = if (lang == "fa") Locale("fa", "IR") else Locale.US
        val result = tts.setLanguage(locale)
        if (result == TextToSpeech.LANG_MISSING_DATA ||
            result == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            tts.setLanguage(Locale.US)
        }
        // Strip markdown noise so it does not read out symbols.
        val clean = text
            .replace(Regex("```[\\s\\S]*?```"), " code ")
            .replace(Regex("[#>*`_~|]"), " ")
            .take(3_500)
        tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "zen-answer")
    }

    fun stop() {
        runCatching { tts.stop() }
    }

    fun shutdown() {
        runCatching { tts.stop(); tts.shutdown() }
    }
}

/**
 * In-app voice recording (m4a/AAC) for multimodal chat: the file is uploaded
 * to /media/upload and the backend transcript becomes chat context.
 */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    var recording: Boolean = false
        private set

    fun start(): Boolean {
        if (recording) return true
        val file = File(context.cacheDir, "zen-voice-${System.currentTimeMillis()}.m4a")
        val rec = if (Build.VERSION.SDK_INT >= 31) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION") MediaRecorder()
        }
        return try {
            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            rec.setAudioSamplingRate(44_100)
            rec.setAudioEncodingBitRate(96_000)
            rec.setOutputFile(file.absolutePath)
            rec.prepare()
            rec.start()
            recorder = rec
            outputFile = file
            recording = true
            true
        } catch (e: Exception) {
            runCatching { rec.release() }
            recording = false
            false
        }
    }

    /** Stops and returns the recorded file (null when nothing usable). */
    fun stop(): File? {
        val rec = recorder ?: return null
        recorder = null
        recording = false
        val file = outputFile
        outputFile = null
        return try {
            rec.stop()
            rec.release()
            if (file != null && file.length() > 0) file else null
        } catch (e: Exception) {
            runCatching { rec.release() }
            null
        }
    }

    fun cancel() {
        stop()?.delete()
    }
}
