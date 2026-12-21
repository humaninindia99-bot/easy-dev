package com.easydev.app

import com.easydev.app.domain.OfflineAssets
import com.easydev.app.domain.Zen
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class OfflineAssetsTest {

    @Test
    fun `bundled offline assets exceed 100 MB legitimately`() {
        // Whisper ggml-tiny + Piper fa voice + config + JetBrains Mono.
        assertEquals(77_691_713L, OfflineAssets.WHISPER_TINY.sizeBytes)
        assertEquals(63_221_984L, OfflineAssets.PIPER_FA_AMIR.sizeBytes)
        assertTrue(OfflineAssets.totalBytes() > 100L * 1024 * 1024)
        OfflineAssets.ALL.forEach { asset ->
            assertEquals("${asset.id} sha256 length", 64, asset.sha256.length)
            assertTrue("${asset.id} license", asset.license.isNotBlank())
        }
    }

    @Test
    fun `ggml header parses multilingual tiny hparams`() {
        val bytes = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(OfflineAssets.GGML_MAGIC)
            putInt(51865) // n_vocab (multilingual; tiny.en is 51864)
            putInt(1500)  // n_audio_ctx
            putInt(384)   // n_audio_state
            putInt(6)     // n_audio_head
            putInt(4)     // n_audio_layer
            putInt(448)   // n_text_ctx
            putInt(384)   // n_text_state
            putInt(6)     // n_text_head
            putInt(4)     // n_text_layer
            putInt(80)    // n_mels
            putInt(1)     // f16
        }.array()
        val header = OfflineAssets.parseGgmlHeader(bytes)
        assertEquals(51865, header?.nVocab)
        assertEquals(80, header?.nMels)
        assertTrue(header?.multilingual == true)
        assertNull(OfflineAssets.parseGgmlHeader(ByteArray(48)))
        assertNull(OfflineAssets.parseGgmlHeader(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `generated image parser accepts openai and flat shapes`() {
        val openAi = Zen.parseGeneratedImage(
            JSONObject("""{"data":[{"url":"https://x/img.png","revised_prompt":"a cat"}]}"""),
        )
        assertEquals("https://x/img.png", openAi.url)
        assertEquals("a cat", openAi.revisedPrompt)

        val flat = Zen.parseGeneratedImage(
            JSONObject("""{"b64_json":"aGVsbG8=","model":"img-1"}"""),
        )
        assertEquals("aGVsbG8=", flat.base64)
        assertEquals("img-1", flat.model)

        val dataUri = Zen.parseGeneratedImage(
            JSONObject("""{"image":"data:image/png;base64,aGVsbG8="}"""),
        )
        assertEquals("aGVsbG8=", dataUri.base64)
    }

    @Test
    fun `transcription parser reads text aliases`() {
        assertEquals("سلام", Zen.parseTranscription(JSONObject("""{"text":"سلام"}""")))
        assertEquals(
            "hello",
            Zen.parseTranscription(JSONObject("""{"transcript":"hello"}""")),
        )
        assertEquals("", Zen.parseTranscription(JSONObject("{}")))
    }
}
