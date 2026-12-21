package com.easydev.app

import com.easydev.app.domain.AttachmentKind
import com.easydev.app.domain.MediaUploadResult
import com.easydev.app.domain.ModelGroup
import com.easydev.app.domain.ProviderStatus
import com.easydev.app.domain.Zen
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZenTest {

    @Test
    fun `classifies attachments by mime and extension`() {
        assertEquals(AttachmentKind.IMAGE, Zen.classify("image/png", "a.png"))
        assertEquals(AttachmentKind.VIDEO, Zen.classify("video/mp4", "a.mp4"))
        assertEquals(AttachmentKind.AUDIO, Zen.classify(null, "voice.m4a"))
        assertEquals(AttachmentKind.PDF, Zen.classify("application/pdf", "a.pdf"))
        assertEquals(AttachmentKind.ZIP, Zen.classify("application/zip", "a.zip"))
        assertEquals(
            AttachmentKind.DOC,
            Zen.classify(
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                "a.docx",
            ),
        )
        assertEquals(AttachmentKind.OTHER, Zen.classify("application/octet-stream", "a.bin"))
    }

    @Test
    fun `providers merge backend state with known catalogue`() {
        val json = JSONObject(
            """{"providers":[
              {"id":7,"provider":"openai","status":"connected","masked":"sk-…1234","statusDetail":"3 models available"},
              {"id":8,"provider":"anthropic","status":"error","statusDetail":"key rejected by provider (401)"}
            ]}"""
        )
        val providers = Zen.parseProviders(json)
        assertEquals(ProviderStatus.CONNECTED, providers.first { it.id == "openai" }.status)
        assertEquals(7L, providers.first { it.id == "openai" }.rowId)
        assertEquals(ProviderStatus.ERROR, providers.first { it.id == "anthropic" }.status)
        // Known providers stay visible even when the backend omits them.
        val openRouter = providers.first { it.id == "openrouter" }
        assertEquals(ProviderStatus.NOT_CONNECTED, openRouter.status)
        assertTrue(openRouter.supportsOAuth)
        assertTrue(providers.first { it.id == "ollama" }.local)
    }

    @Test
    fun `models group into connected free local with badges`() {
        val json = JSONObject(
            """{"data":[
              {"id":"gpt-x","provider":"openai","name":"GPT X","capabilities":["vision","tools"]},
              {"id":"llama:free","provider":"openrouter","free":true},
              {"id":"llama3","provider":"ollama"},
              {"id":"easydev-free-fast","owned_by":"easydev-zen","badges":["free","fast"],"capabilities":["chat","tools"],"resolves_to":"groq:llama-3.1-8b-instant"},
              {"id":"ollama:llama3.1","owned_by":"ollama","badges":["free"]}
            ]}"""
        )
        val models = Zen.parseModels(json, connectedProviderIds = setOf("openai"))
        val groups = Zen.groupModels(models).toMap()
        assertEquals(listOf("gpt-x"), groups[ModelGroup.CONNECTED]?.map { it.id })
        assertEquals(
            setOf("llama:free", "easydev-free-fast"),
            groups[ModelGroup.FREE]?.map { it.id }?.toSet(),
        )
        assertEquals(
            setOf("llama3", "ollama:llama3.1"),
            groups[ModelGroup.LOCAL]?.map { it.id }?.toSet(),
        )
        assertTrue(models.first { it.id == "easydev-free-fast" }.free)
        assertTrue(models.first { it.id == "gpt-x" }.badges().any { it.contains("vision") })
        // Zero-setup default is a free model.
        assertTrue(Zen.defaultModel(models, "")?.free == true)
        assertEquals("gpt-x", Zen.defaultModel(models, "gpt-x")?.id)
    }

    @Test
    fun `parses fallback hop headers defensively`() {
        assertEquals(emptyList<String>(), Zen.parseHops(null))
        assertEquals(emptyList<String>(), Zen.parseHops("  "))
        assertEquals(listOf("groq 429", "gemini"), Zen.parseHops("groq 429, gemini"))
        assertEquals(listOf("a", "b"), Zen.parseHops("a -> b"))
        assertEquals(listOf("a", "b"), Zen.parseHops("a>b"))
        assertEquals(listOf("a", "b"), Zen.parseHops("""["a","b"]"""))
    }

    @Test
    fun `model health parsed when gateway reports it`() {
        val json = JSONObject(
            """{"data":[
              {"id":"m1","provider":"groq","healthy":true},
              {"id":"m2","provider":"groq","status":"down"},
              {"id":"m3","provider":"groq"}
            ]}"""
        )
        val models = Zen.parseModels(json, emptySet())
        assertEquals(true, models.first { it.id == "m1" }.healthy)
        assertEquals(false, models.first { it.id == "m2" }.healthy)
        assertNull(models.first { it.id == "m3" }.healthy)
    }

    @Test
    fun `parses streaming deltas and done`() {
        assertEquals(
            "سلام",
            Zen.parseStreamDelta(
                """data: {"choices":[{"delta":{"content":"سلام"}}]}"""
            ),
        )
        assertEquals("", Zen.parseStreamDelta("""data: {"choices":[{"delta":{}}]}"""))
        assertNull(Zen.parseStreamDelta("data: [DONE]"))
        assertNull(Zen.parseStreamDelta(": keep-alive"))
    }

    @Test
    fun `chat request includes extracted context and image parts`() {
        val request = Zen.buildChatRequest(
            model = "zen-free-1",
            history = listOf("user" to "hi", "assistant" to "hello"),
            prompt = "summarize",
            attachments = listOf(
                MediaUploadResult(
                    kind = AttachmentKind.PDF, name = "a.pdf",
                    extractedText = "PDF TEXT",
                ),
                MediaUploadResult(
                    kind = AttachmentKind.IMAGE, name = "p.jpg",
                    url = "https://example.com/p.jpg",
                ),
            ),
        )
        assertEquals("zen-free-1", request.getString("model"))
        assertTrue(request.getBoolean("stream"))
        val messages = request.getJSONArray("messages")
        assertEquals(3, messages.length())
        val content = messages.getJSONObject(2).getJSONArray("content")
        assertTrue(content.getJSONObject(0).getString("text").contains("PDF TEXT"))
        assertEquals("image_url", content.getJSONObject(1).getString("type"))
    }

    @Test
    fun `media upload and usage parse tolerantly`() {
        val upload = Zen.parseMediaUpload(
            JSONObject("""{"file":{"id":"1","url":"https://x/f","transcript":"hello"}}"""),
            fallbackName = "v.m4a",
            fallbackMime = "audio/mp4",
        )
        assertEquals(AttachmentKind.AUDIO, upload.kind)
        assertEquals("hello", upload.extractedText)
        val usage = Zen.parseUsage(
            JSONObject("""{"usage":{"requests":12,"totalTokens":345,"plan":"free"}}""")
        )
        assertTrue(usage.contains("requests today: 12"))
        assertTrue(usage.contains("plan: free"))
    }

    @Test
    fun `builtin auto and local injected when server list lacks them`() {
        val onlyLatest = Zen.parseModels(
            JSONObject("""{"data":[{"id":"latest","provider":"zen"}]}"""),
            emptySet(),
        )
        val models = Zen.withBuiltinModels(onlyLatest)
        val groups = Zen.groupModels(models).toMap()
        assertEquals(listOf("auto", "easydev-free-code"), groups[ModelGroup.FREE]?.map { it.id })
        assertEquals(listOf("easydev-local", "easydev-local-code"), groups[ModelGroup.LOCAL]?.map { it.id })
        // Default is never the stray "latest", even if it was persisted.
        assertEquals("auto", Zen.defaultModel(onlyLatest, "latest")?.id)
        assertEquals("auto", Zen.defaultModel(emptyList(), "")?.id)
        assertEquals("auto", Zen.defaultModel(emptyList(), "latest")?.id)
        assertEquals(
            "easydev-local",
            Zen.defaultModel(emptyList(), "easydev-local")?.id,
        )
        // No duplicates when the server does return the aliases.
        val server = Zen.parseModels(
            JSONObject(
                """{"data":[{"id":"auto"},{"id":"easydev-local","provider":"local"}]}"""
            ),
            emptySet(),
        )
        assertEquals(4, Zen.withBuiltinModels(server).size)
        assertEquals(
            ModelGroup.LOCAL,
            server.first { it.id == "easydev-local" }.group,
        )
        assertTrue(server.first { it.id == "easydev-local" }.free)
    }

    @Test
    fun `strong free coding model preferred over 3b`() {
        assertEquals(
            "easydev-free-code",
            Zen.strongCodingModelId(listOf("local/qwen2.5-coder:3b", "easydev-free-code")),
        )
        assertEquals(
            "local/qwen2.5-coder:7b",
            Zen.strongCodingModelId(listOf("local/qwen2.5-coder:3b", "local/qwen2.5-coder:7b")),
        )
        assertTrue(Zen.isWeakCodingModel("local/qwen2.5-coder:3b"))
        assertTrue(Zen.isWeakCodingModel(""))
        assertFalse(Zen.isWeakCodingModel("easydev-free-code"))
    }

    @Test
    fun `terminal result parses stdout stderr exit code and cwd`() {
        val result = Zen.parseTerminalResult(
            JSONObject(
                """{"stdout":"hello\n","stderr":"warn","exitCode":2,"cwd":"/home/easy"}"""
            )
        )
        assertEquals("hello\nwarn", result.output)
        assertEquals(2, result.exitCode)
        assertEquals("/home/easy", result.cwd)
        val combined = Zen.parseTerminalResult(
            JSONObject("""{"output":"done","code":0}""")
        )
        assertEquals("done", combined.output)
        assertEquals(0, combined.exitCode)
        assertNull(combined.cwd)
    }

    @Test
    fun `openrouter start url carries token and redirect`() {
        val url = Zen.openRouterStartUrl("https://easy-dev.aivern.online", "a b")
        assertTrue(url.startsWith("https://easy-dev.aivern.online/me/providers/openrouter/oauth/start?"))
        assertTrue(url.contains("access_token=a+b"))
        assertTrue(url.contains("redirect_uri=easydev%3A%2F%2Foauth%2Fopenrouter"))
    }
}
