package com.easydev.companion

import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.PartData
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.call
import io.ktor.server.auth.authenticate
import io.ktor.server.request.header
import io.ktor.server.request.receive
import io.ktor.server.request.receiveText
import io.ktor.server.request.receiveMultipart
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondText
import io.ktor.server.routing.Route
import io.ktor.server.routing.delete
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.core.readBytes
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.readUTF8Line
import io.ktor.utils.io.writeFully
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.slf4j.LoggerFactory
import java.security.SecureRandom
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger

private val zenLog = LoggerFactory.getLogger("easydev-zen")

/**
 * Easy Dev Zen: an OpenAI-compatible gateway over a pool of (mostly free-tier)
 * providers. Keys come from the environment only, are rotated round-robin,
 * cooled down on 429, and requests fall back across providers/models.
 * Key values are never logged or returned.
 */

data class ProviderDef(
    val id: String,
    val name: String,
    val defaultBaseUrl: String,
    /** Env vars holding comma-separated keys, in priority order. */
    val keyEnvVars: List<String>,
    /** alias -> real model id on this provider. */
    val models: Map<String, String>,
    val needsKey: Boolean = true,
    val docsUrl: String? = null,
    /** Honest free-tier terms (trial/eval/region/data caveats), shown in Connect AI. */
    val note: String? = null,
)

/** All free-agent alias ids (cloud + local catalog, see Catalog.kt). */
val ZEN_ALIASES: List<String> = FREE_AGENTS.map { it.id }

/** Short alias name ("fast") for a full alias ("easydev-free-fast"); "auto" stays "auto". */
fun aliasShort(model: String): String? = when (model.trim().lowercase()) {
    "easydev-free-fast", "fast" -> "fast"
    "easydev-free-code", "code" -> "code"
    "easydev-free-vision", "vision" -> "vision"
    "easydev-free-reasoning", "reasoning" -> "reasoning"
    "auto" -> "auto"
    else -> null
}

val ALIAS_META: Map<String, Triple<String, List<String>, List<String>>> = mapOf(
    // short -> (description, badges, capabilities)
    "fast" to Triple("Fast free chat", listOf("free", "fast"), listOf("chat", "tools", "streaming")),
    "code" to Triple("Coding model", listOf("free", "code"), listOf("chat", "tools", "streaming", "code")),
    "vision" to Triple("Vision / image understanding", listOf("free", "vision"), listOf("chat", "vision", "streaming")),
    "reasoning" to Triple("Reasoning model", listOf("free", "reasoning"), listOf("chat", "tools", "streaming", "reasoning")),
    "auto" to Triple("Auto-pick (vision if images, code if tools, else fast)", listOf("free", "auto"), listOf("chat", "tools", "vision", "streaming")),
)

/**
 * Fallback order of providers per alias. Packet is a late fallback.
 * Trial/evaluation-only and tiny-quota providers sit late; keyless
 * anonymous tiers (Kilo/OVHcloud/AI Horde, opt-in via *_KEYLESS_ENABLED)
 * sit before paid BYOK providers but after keyed free tiers. DashScope
 * sits late (free quota rolls into pay-as-you-go billing) and OpenCode
 * Zen is BYOK-only (never pooled). GitHub Models was retired
 * 2026-07-30, so "github" is deliberately absent: it stays in the catalog
 * only for GitHub OAuth identity linking, never for inference routing.
 */
val ALIAS_PROVIDER_ORDER: Map<String, List<String>> = mapOf(
    // A user's own connected key always goes first (see candidatesFor);
    // this order only ranks providers within the own/pooled groups.
    // Coarena first: it is the proven fast route on this deployment (HRMP
    // answers in ~1s through it); Packet is a late fallback (403-prone).
    "fast" to listOf(
        "coarena", "groq", "gemini", "zai", "cloudflare", "openrouter", "cerebras",
        "sambanova", "aihubmix", "ollama-cloud", "gonka", "nvidia", "kilo", "modelscope",
        "siliconflow", "cohere", "aion", "llm7", "amd-tokenlab", "scaleway", "vercel",
        "fireworks", "baseten", "huggingface", "pollinations-text", "ovh", "aihorde",
        "mistral", "dashscope", "openai", "anthropic", "deepseek", "xai", "opencode-zen",
        "freellmapi", "packet", "ollama",
    ),
    "code" to listOf(
        "coarena", "groq", "gemini", "zai", "openrouter", "kilo", "nvidia", "aihubmix",
        "ollama-cloud", "gonka", "modelscope", "cloudflare", "cerebras", "sambanova",
        "siliconflow", "cohere", "scaleway", "amd-tokenlab", "vercel", "fireworks",
        "baseten", "huggingface", "llm7", "aion", "pollinations-text", "ovh", "aihorde",
        "mistral", "dashscope", "openai", "anthropic", "deepseek", "xai", "opencode-zen",
        "freellmapi", "packet", "ollama",
    ),
    "vision" to listOf(
        "gemini", "zai", "openrouter", "kilo", "nvidia", "sambanova", "aihubmix",
        "ollama-cloud", "cloudflare", "cerebras", "modelscope", "cohere", "scaleway",
        "ovh", "mistral", "dashscope", "openai", "anthropic", "xai", "ollama",
    ),
    "reasoning" to listOf(
        "openrouter", "gemini", "groq", "nvidia", "kilo", "zai", "cloudflare", "cerebras",
        "sambanova", "aihubmix", "ollama-cloud", "gonka", "modelscope", "cohere",
        "siliconflow", "aion", "llm7", "amd-tokenlab", "scaleway", "vercel", "fireworks",
        "baseten", "huggingface", "pollinations-text", "ovh", "aihorde", "mistral",
        "dashscope", "openai", "anthropic", "deepseek", "xai", "opencode-zen", "packet",
        "freellmapi", "coarena", "ollama",
    ),
)

/** A user's own connected provider (Connect AI): key + optional base/model overrides. */
data class OwnProviderKey(
    val key: String?,
    val baseUrl: String? = null,
    val model: String? = null,
)

fun providerCatalog(env: Map<String, String>): List<ProviderDef> {
    fun envPrefix(id: String): String = id.uppercase().replace('-', '_')
    fun base(id: String, default: String): String =
        env["${envPrefix(id)}_BASE_URL"]?.takeIf { it.isNotBlank() }?.trimEnd('/') ?: default
    fun model(id: String, alias: String, default: String): String =
        env["${envPrefix(id)}_MODEL_${alias.uppercase()}"]?.takeIf { it.isNotBlank() } ?: default
    fun def(
        id: String, name: String, defaultBase: String, keyVars: List<String>,
        fast: String?, code: String?, vision: String?, reasoning: String?,
        needsKey: Boolean = true, docs: String? = null, note: String? = null,
    ): ProviderDef {
        val models = buildMap {
            fast?.let { put("fast", model(id, "fast", it)) }
            code?.let { put("code", model(id, "code", it)) }
            vision?.let { put("vision", model(id, "vision", it)) }
            reasoning?.let { put("reasoning", model(id, "reasoning", it)) }
        }
        return ProviderDef(id, name, base(id, defaultBase), keyVars, models, needsKey, docs, note)
    }
    val cloudflareAccount = env["CLOUDFLARE_ACCOUNT_ID"]?.takeIf { it.isNotBlank() }
    val ollamaBase = env["OLLAMA_BASE_URL"]?.takeIf { it.isNotBlank() }?.trimEnd('/')
        ?.let { if (it.endsWith("/v1")) it else "$it/v1" } ?: "http://127.0.0.1:11434/v1"
    return listOf(
        def("groq", "Groq", "https://api.groq.com/openai/v1", listOf("GROQ_API_KEYS", "GROQ_API_KEY"),
            // Llama 3.1/3.3 + R1-distill shut down on Groq (2026-08-16 /
            // 2025-10-02); gpt-oss is the free-plan replacement. No current
            // free vision model, so vision is intentionally absent.
            "openai/gpt-oss-20b", "openai/gpt-oss-120b", null,
            "openai/gpt-oss-120b", docs = "https://console.groq.com/keys",
            note = "Free plan with per-model daily limits; no card. Current free models are gpt-oss-20b/120b."),
        def("gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta/openai",
            listOf("GEMINI_API_KEYS", "GEMINI_API_KEY", "GOOGLE_AI_API_KEYS"),
            // Gemini 2.0 shut down and 2.5 Flash/Pro left AI Studio/free
            // tier in 2026; 3.5 Flash-Lite / 3.8 Flash are the successors.
            "gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-3.8-flash", "gemini-3.8-flash",
            docs = "https://aistudio.google.com/apikey",
            note = "Free tier in Google AI Studio (rate-limited, region-dependent). Free-tier data may be used to improve Google products."),
        def("openrouter", "OpenRouter", "https://openrouter.ai/api/v1",
            listOf("OPENROUTER_API_KEYS", "OPENROUTER_API_KEY"),
            // :free lineup rotates; these were listed 2026-12-21. Override
            // with OPENROUTER_MODEL_* (or openrouter/free) when it churns.
            "nvidia/nemotron-3.5-lightning:free", "recursive/flint-v1.1:free",
            "google/gemma-4-31b-it:free", "nvidia/nemotron-3-ultra-550b-a55b:free",
            docs = "https://openrouter.ai/keys",
            note = ":free models are $0 but capped (about 20/min, 50/day until $10 lifetime credit). The free lineup rotates."),
        def("cloudflare", "Cloudflare Workers AI",
            if (cloudflareAccount != null) "https://api.cloudflare.com/client/v4/accounts/$cloudflareAccount/ai/v1"
            else "https://api.cloudflare.com/client/v4/accounts/ACCOUNT_ID/ai/v1",
            listOf("CLOUDFLARE_API_TOKENS", "CLOUDFLARE_API_TOKEN", "CLOUDFLARE_API_KEYS"),
            "@cf/openai/gpt-oss-20b", "@cf/qwen/qwen2.5-coder-32b-instruct",
            "@cf/google/gemma-4-26b-a4b-it", "@cf/openai/gpt-oss-120b",
            docs = "https://dash.cloudflare.com/profile/api-tokens",
            note = "Workers Free includes 10,000 Neurons/day shared across models. Needs CLOUDFLARE_ACCOUNT_ID plus a token."),
        def("mistral", "Mistral", "https://api.mistral.ai/v1", listOf("MISTRAL_API_KEYS", "MISTRAL_API_KEY"),
            // No free API tier since Nov 2026 (Free mode is browser-only);
            // Codestral retires 2026-12-31. Kept as paid BYOK, late fallback.
            "mistral-small-latest", "mistral-small-latest", "mistral-small-latest", "mistral-large-latest",
            docs = "https://console.mistral.ai/api-keys",
            note = "Paid API: Mistral Free mode no longer includes API access, so a key needs billing/prepaid credits."),
        def("cerebras", "Cerebras", "https://api.cerebras.ai/v1", listOf("CEREBRAS_API_KEYS", "CEREBRAS_API_KEY"),
            // Old Llama/Qwen ids deprecated in 2026; no permanent free
            // tier any more (one-time $5/30-day trial after adding a card).
            "gpt-oss-120b", "gpt-oss-120b", "qwen-3.8-27b", "gpt-oss-120b",
            docs = "https://cloud.cerebras.ai",
            note = "Trial only: one-time $5 credit for 30 days after adding a payment method; no permanent free tier."),
        def("github", "GitHub (identity only)", "https://models.github.ai/inference",
            listOf("GITHUB_MODELS_TOKEN", "GITHUB_MODELS_TOKENS"),
            "openai/gpt-4o-mini", "openai/gpt-4o", "openai/gpt-4o", "openai/o4-mini",
            docs = "https://github.com/settings/tokens",
            note = "GitHub Models was retired 2026-07-30 (playground, catalog and inference API gone). " +
                "GitHub OAuth here only links your GitHub identity; it does not provide model inference and never routes chat."),
        // ---- additional free-tier providers (verified Dec 2026 against
        // provider docs/directories; see packages/companion/README.md).
        // A provider only joins the pool when its key env var is set (or,
        // for the official keyless tiers, *_KEYLESS_ENABLED=true), so
        // nothing here is "connected" by default or uses shared keys.
        def("zai", "Z.ai (GLM)", "https://api.z.ai/api/paas/v4",
            listOf("ZAI_API_KEYS", "ZAI_API_KEY", "Z_AI_API_KEY"),
            "glm-4.5-flash", "glm-4.7-flash", "glm-4.6v-flash", "glm-4.7-flash",
            docs = "https://z.ai/manage-apikey/apikey-list",
            note = "GLM-4.5-Flash, GLM-4.7-Flash and GLM-4.6V-Flash are priced Free ($0 in/out); other GLM models on the same key are billed. Concurrency-limited."),
        def("nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1",
            listOf("NVIDIA_API_KEYS", "NVIDIA_API_KEY", "NVIDIA_NIM_API_KEY"),
            "openai/gpt-oss-20b", "deepseek-ai/deepseek-v4.1-flash",
            "nvidia/nemotron-3.5-super-vl-120b-a12b", "nvidia/nemotron-3-ultra-550b-a55b",
            docs = "https://build.nvidia.com/models",
            note = "Free Endpoint models for prototyping under NVIDIA API Trial Terms (rate-limited, some regions excluded, do not send confidential data). Only models marked Free Endpoint are free."),
        def("sambanova", "SambaNova Cloud", "https://api.sambanova.ai/v1",
            listOf("SAMBANOVA_API_KEYS", "SAMBANOVA_API_KEY"),
            "gpt-oss-120b", "gpt-oss-120b", "gemma-4-31B-it", "gpt-oss-120b",
            docs = "https://cloud.sambanova.ai/apis",
            note = "Free tier (no payment method): 20 requests/day and 200k tokens/day per model. SambaCloud models are Preview/evaluation-only and can be removed at short notice."),
        def("kilo", "Kilo AI Gateway (free models)", "https://ai-gateway.kilo.ai/api/v1",
            listOf("KILO_API_KEYS", "KILO_API_KEY"),
            "kilo-auto/free", "kilo-auto/free", "nvidia/nemotron-3.5-super-vl:free",
            "nvidia/nemotron-3-ultra-550b-a55b:free",
            needsKey = false, docs = "https://kilo.ai/docs/gateway/authentication",
            note = "Official anonymous access to free models (per-IP limits; a Kilo key raises them per account). " +
                "Free routes may log prompts/outputs and use them for improvement, incl. NVIDIA trial endpoints: no personal/confidential data. " +
                "Pooled keyless use is opt-in: set KILO_KEYLESS_ENABLED=true."),
        def("modelscope", "ModelScope API-Inference", "https://api-inference.modelscope.cn/v1",
            listOf("MODELSCOPE_API_KEYS", "MODELSCOPE_API_KEY", "MODELSCOPE_ACCESS_TOKEN"),
            "Qwen/Qwen3.5-35B-A3B", "Qwen/Qwen3.5-35B-A3B", "Qwen/Qwen3.5-35B-A3B",
            "deepseek-ai/DeepSeek-V4-Pro-0813",
            docs = "https://modelscope.cn/my/myaccesstoken",
            note = "Free API-Inference for registered users (daily call caps), but requires binding an Alibaba Cloud account with real-name verification; positioned for development/testing, no SLA."),
        def("siliconflow", "SiliconFlow (China free models)", "https://api.siliconflow.cn/v1",
            listOf("SILICONFLOW_API_KEYS", "SILICONFLOW_API_KEY", "SILICONFLOW_CN_API_KEY"),
            "Qwen/Qwen3-8B", "Qwen/Qwen3-8B", null, "THUDM/GLM-Z1-9B-0414",
            docs = "https://cloud.siliconflow.cn/account/ak",
            note = "Zero-priced small models on the China platform only, after real-name verification with accepted CN/HK/Macau/Taiwan documents; the free roster rotates. " +
                "International api.siliconflow.com is pay-as-you-go (override SILICONFLOW_BASE_URL)."),
        def("cohere", "Cohere (trial key)", "https://api.cohere.com/compatibility/v1",
            listOf("COHERE_API_KEYS", "COHERE_API_KEY"),
            "command-r7b-12-2024", "command-a-03-2025", "command-a-vision-07-2025",
            "command-a-reasoning-08-2025",
            docs = "https://dashboard.cohere.com/api-keys",
            note = "Free trial key: 1,000 API calls/month, 20 chat requests/min per model. Trial keys are for evaluation/personal use, not production or commercial use."),
        def("aion", "Aion Labs", "https://api.aionlabs.ai/v1",
            listOf("AION_API_KEYS", "AION_LABS_API_KEY", "AIONLABS_API_KEY"),
            "aion-labs/aion-3.5-mini", "aion-labs/aion-3.5-mini", null, "aion-labs/aion-2.0",
            docs = "https://www.aionlabs.ai/app/api-keys/",
            note = "Free tier with a small daily token allowance (about 20k tokens/day); API keys activate after verifying a payment card (never charged). Models are tuned for roleplay/storytelling."),
        def("llm7", "LLM7.io", "https://api.llm7.io/v1",
            listOf("LLM7_API_KEYS", "LLM7_API_KEY", "LLM7_TOKEN"),
            "gpt-oss:20b", "codestral-latest", null, "gpt-oss:120b",
            docs = "https://dash.llm7.io",
            note = "A few models still answer on a small unpublished free allowance, but LLM7 no longer publishes a free plan/limits and the rest is pay-as-you-go; expect 429s. Not keyless here on purpose."),
        def("scaleway", "Scaleway Generative APIs", "https://api.scaleway.ai/v1",
            listOf("SCALEWAY_API_KEYS", "SCALEWAY_API_KEY", "SCW_SECRET_KEY"),
            "gpt-oss-120b", "deepseek-v4.1-flash-1017", "mistral-small-3.2-24b-instruct-2506",
            "gpt-oss-120b",
            docs = "https://www.scaleway.com/en/docs/generative-apis/",
            note = "One-time free allowance of 1M tokens (then per-token billing); a validated payment method is required for the account."),
        def("huggingface", "Hugging Face Inference Providers", "https://router.huggingface.co/v1",
            listOf("HUGGINGFACE_API_KEYS", "HF_TOKEN", "HUGGINGFACE_API_KEY", "HF_API_KEY"),
            "openai/gpt-oss-120b", "openai/gpt-oss-120b", null, "openai/gpt-oss-120b",
            docs = "https://huggingface.co/settings/tokens",
            note = "No free credits for free accounts any more: routed inference needs bought credits or PRO included credits. Token needs the Inference Providers permission."),
        def("pollinations-text", "Pollinations (text)", "https://gen.pollinations.ai/v1",
            listOf("POLLINATIONS_TEXT_API_KEYS", "POLLINATIONS_TEXT_API_KEY", "POLLINATIONS_API_KEY"),
            "openai/gpt-5.4-nano", "deepseek/deepseek-v4.1-flash-1017", null,
            "deepseek/deepseek-v4.1-flash-1017",
            docs = "https://enter.pollinations.ai/keys",
            note = "Keyed Pollinations text API: generation spends account Pollen/Quest balance and model pricing varies, so it is not guaranteed free. " +
                "Separate from image generation (POLLINATIONS_TOKEN is not reused here)."),
        def("ovh", "OVHcloud AI Endpoints", "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1",
            listOf("OVH_API_KEYS", "OVH_API_KEY", "OVH_AI_ENDPOINTS_ACCESS_TOKEN", "AI_ENDPOINT_API_KEY"),
            "gpt-oss-20b", "Meta-Llama-3_3-70B-Instruct", "Qwen2.5-VL-72B-Instruct", "gpt-oss-120b",
            needsKey = false,
            docs = "https://docs.ovhcloud.com/en/guides/public-cloud/ai-machine-learning/ai-endpoints-getting-started",
            note = "Official anonymous tier: 2 requests/min per IP per model. With an API key, chat models are billed per token (key needs a Public Cloud project with payment method). " +
                "Pooled keyless use is opt-in: set OVH_KEYLESS_ENABLED=true."),
        def("aihubmix", "AIHubMix (free models)", "https://aihubmix.com/v1",
            listOf("AIHUBMIX_API_KEYS", "AIHUBMIX_API_KEY"),
            "glm-4.7-flash-free", "coding-minimax-m3-free", "gemma-4-31b-it-free",
            "coding-glm-5.4-free",
            docs = "https://aihubmix.com",
            note = "Only the *-free models are $0 (rate-limited, lineup rotates); other models on the same key are billed from account balance."),
        def("ollama-cloud", "Ollama Cloud", "https://ollama.com/v1",
            listOf("OLLAMA_CLOUD_API_KEYS", "OLLAMA_CLOUD_API_KEY"),
            "gpt-oss:20b", "deepseek-v4-pro:0813", "gemma4:31b", "deepseek-v4-pro:0813",
            docs = "https://ollama.com",
            note = "Ollama Cloud free plan with usage limits (heavier models consume more); paid plans raise them. Separate from local Ollama (OLLAMA_BASE_URL)."),
        def("gonka", "Gonka Broker", "https://proxy.gonkabroker.com/v1",
            listOf("GONKA_API_KEYS", "GONKA_API_KEY"),
            "deepseek-ai/DeepSeek-V4-Flash-0731", "zai-org/GLM-5.3-Flash", null,
            "MiniMaxAI/MiniMax-M2.7",
            docs = "https://proxy.gonkabroker.com",
            note = "Free-tier access via the Gonka broker proxy; quotas, model lineup and availability vary and can change or end without notice."),
        def("vercel", "Vercel AI Gateway (free models)", "https://ai-gateway.vercel.sh/v1",
            listOf("VERCEL_AI_GATEWAY_API_KEYS", "VERCEL_AI_GATEWAY_API_KEY", "AI_GATEWAY_API_KEY"),
            "nvidia/nemotron-3.5-lightning-free", "recursive/flint-v1.1", null,
            "recursive/flint-v1.1",
            docs = "https://vercel.com/ai-gateway",
            note = "Free models on Vercel AI Gateway require a payment card on file on the Vercel account; usage beyond the free allowance is billed."),
        def("amd-tokenlab", "AMD Token Lab", "https://api.tokenlab.amd.com/v1",
            listOf("AMD_TOKENLAB_API_KEYS", "AMD_TOKENLAB_API_KEY", "TOKENLAB_API_KEY"),
            "DeepSeek-V4-Flash", "DeepSeek-V4.1-Flash", null, "DeepSeek-V4.1-Flash",
            docs = "https://api.tokenlab.amd.com",
            note = "AMD Token Lab free token allowance for evaluation; limits and model lineup can change, and access may end when the allowance is used up."),
        def("fireworks", "Fireworks AI", "https://api.fireworks.ai/inference/v1",
            listOf("FIREWORKS_API_KEYS", "FIREWORKS_API_KEY"),
            "accounts/fireworks/models/nemotron-lightning-3p5-30b-a3b",
            "accounts/fireworks/models/glm-5p3-flash", null,
            "accounts/fireworks/models/gpt-oss-120b",
            docs = "https://fireworks.ai",
            note = "Trial credits only, then per-token billing; there is no permanent free tier. Watch account billing once credits run out."),
        def("baseten", "Baseten", "https://inference.baseten.co/v1",
            listOf("BASETEN_API_KEYS", "BASETEN_API_KEY"),
            "deepseek-ai/DeepSeek-V4.1-Flash", "zai-org/GLM-5.3-Flash", null,
            "zai-org/GLM-5.3-Flash",
            docs = "https://www.baseten.co",
            note = "Trial credits only, then per-token billing; there is no permanent free tier. Watch account billing once credits run out."),
        def("aihorde", "AI Horde (keyless)", "https://oai.aihorde.net/v1",
            listOf("AIHORDE_API_KEYS", "AIHORDE_API_KEY"),
            "koboldcpp/Meta-Llama-3.1-8B-Instruct", "koboldcpp/Meta-Llama-3.1-8B-Instruct",
            null, "koboldcpp/Meta-Llama-3.1-8B-Instruct",
            needsKey = false, docs = "https://aihorde.net",
            note = "Keyless community inference: prompts are served by volunteer workers, so never send personal/confidential data. " +
                "Anonymous use is low-priority and can be slow or unavailable; a registered AI Horde key raises priority (kudos). " +
                "Pooled keyless use is opt-in: set AIHORDE_KEYLESS_ENABLED=true."),
        // DashScope sits late in every chain on purpose: its free quota
        // rolls into pay-as-you-go billing, so it must not silently become
        // a primary route.
        def("dashscope", "Alibaba DashScope (Qwen)", "https://dashscope-intl.aliyuncs.com/compatible-mode/v1",
            listOf("DASHSCOPE_API_KEYS", "DASHSCOPE_API_KEY"),
            "qwen3.8-flash", "qwen3-coder-flash", "qwen3-vl-plus", "qwen3.8-max",
            docs = "https://dashscope.console.aliyun.com",
            note = "Billing warning: free quota/trial on the international endpoint rolls into pay-as-you-go billing once exhausted. " +
                "Set spend limits/alerts on the Alibaba Cloud account before pooling a key."),
        // OpenCode Zen is BYOK-only: no key env vars, so it never joins
        // the pooled pool; it only routes with a user's own connected key
        // (Connect AI). Free-model terms/availability are OpenCode's call.
        def("opencode-zen", "OpenCode Zen (BYOK only)", "https://opencode.ai/zen/v1",
            emptyList(),
            "big-pickle", "north-mini-code-free", null, "nemotron-3-ultra-free",
            docs = "https://opencode.ai/zen",
            note = "BYOK only: connect your own OpenCode Zen API key in Connect AI; this provider is never pooled or shared. " +
                "Free models and their terms are controlled by OpenCode and may be restricted to OpenCode clients."),
        // Premium API-key providers. Official APIs only: a ChatGPT Plus or
        // Claude Pro *subscription* cannot be connected directly (no official
        // OAuth/API for third-party apps) — users connect an OpenAI/Anthropic
        // API key, or OpenRouter (which can route to those models).
        def("openai", "OpenAI", "https://api.openai.com/v1", listOf("OPENAI_API_KEYS", "OPENAI_API_KEY"),
            "gpt-4o-mini", "gpt-4o", "gpt-4o", "o4-mini",
            docs = "https://platform.openai.com/api-keys"),
        def("anthropic", "Anthropic", "https://api.anthropic.com/v1", listOf("ANTHROPIC_API_KEYS", "ANTHROPIC_API_KEY"),
            "claude-3-5-haiku-20241022", "claude-3-5-sonnet-20241022", "claude-3-5-sonnet-20241022",
            "claude-3-7-sonnet-20250219",
            docs = "https://console.anthropic.com/settings/keys"),
        def("deepseek", "DeepSeek", "https://api.deepseek.com/v1", listOf("DEEPSEEK_API_KEYS", "DEEPSEEK_API_KEY"),
            "deepseek-chat", "deepseek-chat", null, "deepseek-reasoner",
            docs = "https://platform.deepseek.com/api_keys"),
        def("xai", "xAI (Grok)", "https://api.x.ai/v1", listOf("XAI_API_KEYS", "XAI_API_KEY"),
            "grok-3-mini", "grok-3", "grok-2-vision-1212", "grok-3",
            docs = "https://console.x.ai"),
        // Packet / Coarena: only present when their key env var is set; the
        // DeepSeek model is the code/fast fallback. Base URL is overridable
        // (PACKET_BASE_URL / COARENA_BASE_URL) if the deployment differs.
        def("packet", "Packet", "https://api.packet.ai/v1", listOf("PACKET_API_KEY", "PACKET_API_KEYS"),
            "deepseek-ai-deepseek-v4-1-flash-1214", "deepseek-ai-deepseek-v4-1-flash-1214", null, "deepseek-ai-deepseek-v4-1-flash-1214"),
        def("coarena", "Coarena", "https://coarena.ai/api/v1", listOf("COARENA_API_KEY", "COARENA_API_KEYS"),
            "gpt-6-luna", "deepseek-v4-1-flash-1017", null, "deepseek-v4-1-flash-1017"),
        // Optional FreeLLMAPI sidecar (github.com/tashfeenahmed/freellmapi),
        // localhost only. Its own README says it is for personal
        // experimentation: it must NOT serve public users without the site
        // owner's explicit approval and a check of every upstream
        // provider's terms. Double-gated below: a key alone never enables
        // it, FREELLMAPI_ENABLED=true is also required, and it is excluded
        // from the Connect AI catalog (operator-only, never BYOK).
        def("freellmapi", "FreeLLMAPI (local sidecar, personal use only)",
            "http://127.0.0.1:3001/v1", listOf("FREELLMAPI_API_KEYS", "FREELLMAPI_API_KEY"),
            "auto", "auto", null, "auto",
            docs = "https://github.com/tashfeenahmed/freellmapi",
            note = "WARNING: personal experimentation only, per the upstream project. " +
                "Do not enable for public users without the site owner's approval and an upstream-terms check. " +
                "Requires FREELLMAPI_ENABLED=true plus FREELLMAPI_API_KEY; runs on 127.0.0.1:3001 only."),
        def("ollama", "Ollama (local)", ollamaBase, listOf("OLLAMA_API_KEY"),
            "llama3.1", "qwen3-coder", "llama3.2-vision", "deepseek-r1",
            needsKey = false, docs = "https://ollama.com"),
    )
}

/** One pooled key with health state. The value itself is never exposed. */
class KeyState(val value: String) {
    @Volatile var cooldownUntilMs: Long = 0
    @Volatile var successes: Long = 0
    @Volatile var failures: Long = 0
    @Volatile var rateLimited: Long = 0
    @Volatile var lastError: String? = null
    @Volatile var lastUsedMs: Long = 0
    fun available(now: Long): Boolean = cooldownUntilMs <= now
}

class ProviderState(val def: ProviderDef, val keys: List<KeyState>, val configured: Boolean) {
    private val cursor = AtomicInteger(0)
    /** Round-robin over keys that are not cooling down; null if all are. */
    fun pickKey(now: Long = System.currentTimeMillis()): KeyState? {
        if (keys.isEmpty()) return null
        repeat(keys.size) {
            val key = keys[Math.floorMod(cursor.getAndIncrement(), keys.size)]
            if (key.available(now)) return key
        }
        return null
    }
    fun healthyKeys(now: Long = System.currentTimeMillis()): Int = keys.count { it.available(now) }
}

data class Candidate(
    val providerId: String,
    val baseUrl: String,
    val model: String,
    /** Pooled key (env) or the user's own connected key. */
    val key: String?,
    val keyState: KeyState? = null,
    val ownKey: Boolean = false,
    /** Pooled local Ollama candidate: goes through the 1-concurrent queue. */
    val local: Boolean = false,
)

class ProviderPool(env: Map<String, String>) {
    init {
        if (env["FREELLMAPI_ENABLED"]?.trim()?.lowercase() in setOf("true", "1", "yes"))
            zenLog.warn(
                "FreeLLMAPI sidecar ENABLED: upstream says personal experimentation only; " +
                    "do not serve public users with it without owner approval + upstream terms check",
            )
    }
    val providers: List<ProviderState> = providerCatalog(env).map { def ->
        val keys = def.keyEnvVars.flatMap { varName ->
            env[varName]?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() } ?: emptyList()
        }.distinct().map { KeyState(it) }
        val keylessEnabled = env["${def.id.uppercase().replace('-', '_')}_KEYLESS_ENABLED"]
            ?.trim()?.lowercase() in setOf("true", "1", "yes")
        val configured = when {
            def.id == "ollama" -> env["OLLAMA_BASE_URL"]?.isNotBlank() == true
            def.id == "cloudflare" -> keys.isNotEmpty() && env["CLOUDFLARE_ACCOUNT_ID"]?.isNotBlank() == true
            // FreeLLMAPI: key + explicit operator opt-in, never key alone.
            def.id == "freellmapi" -> keys.isNotEmpty() &&
                env["FREELLMAPI_ENABLED"]?.trim()?.lowercase() in setOf("true", "1", "yes")
            // Official keyless tiers (Kilo/OVHcloud/AI Horde) join the pool only
            // when the operator opts in or supplies a key: anonymous
            // quotas are per-IP and some routes log prompts, so this is
            // never silently on. No shared/fake keys are ever sent.
            !def.needsKey -> keys.isNotEmpty() || keylessEnabled
            else -> keys.isNotEmpty()
        }
        ProviderState(def, keys, configured)
    }
    private val byId = providers.associateBy { it.def.id }
    fun provider(id: String): ProviderState? = byId[id]
    fun configuredProviders(): List<ProviderState> = providers.filter { it.configured }

    /** Aliases that have at least one configured provider (pool or user keys). */
    fun availableAliases(userProviderIds: Set<String> = emptySet()): List<String> =
        listOf("fast", "code", "vision", "reasoning").filter { short ->
            providers.any { it.configured && it.def.models.containsKey(short) } ||
                ALIAS_PROVIDER_ORDER[short].orEmpty().any { it in userProviderIds && byId[it]?.def?.models?.containsKey(short) == true }
        }

    /**
     * Ordered fallback chain for an alias. [userKeys] maps provider id to
     * (apiKey, baseUrlOverride) for the user's own connected providers; those
     * candidates go first so a connected account is used before the free pool.
     */
    fun candidatesFor(shortAlias: String, userKeys: Map<String, OwnProviderKey>): List<Candidate> {
        val order = ALIAS_PROVIDER_ORDER[shortAlias] ?: return emptyList()
        val own = mutableListOf<Candidate>()
        val pooled = mutableListOf<Candidate>()
        for (providerId in order) {
            val state = byId[providerId] ?: continue
            val model = state.def.models[shortAlias] ?: continue
            val userKey = userKeys[providerId]
            if (userKey != null) {
                own += Candidate(
                    providerId, userKey.baseUrl ?: state.def.defaultBaseUrl,
                    userKey.model?.takeIf { it.isNotBlank() } ?: model, userKey.key, ownKey = true,
                )
            }
            if (state.configured) {
                val keyState = state.pickKey()
                // Keyless providers (Ollama) still get a candidate; pooled
                // providers with every key cooling down are skipped for now.
                if (keyState != null || !state.def.needsKey) {
                    pooled += Candidate(providerId, state.def.defaultBaseUrl, model, keyState?.value, keyState)
                }
            }
        }
        // Custom OpenAI-compatible connection: usable for every alias once
        // the user set a model id on the connection (we cannot guess one).
        userKeys["custom"]?.let { custom ->
            val customModel = custom.model?.takeIf { it.isNotBlank() }
            val customBase = custom.baseUrl?.takeIf { it.isNotBlank() }
            if (customModel != null && customBase != null) {
                own += Candidate("custom", customBase, customModel, custom.key, ownKey = true)
            }
        }
        return own + pooled
    }

    /** Chain for a direct model id: `provider:model`, a known real model, or any model on the first configured provider that lists it. */
    fun candidatesForModel(model: String, userKeys: Map<String, OwnProviderKey>): List<Candidate> {
        val trimmed = model.trim()
        if (":" in trimmed) {
            val (providerId, realModel) = trimmed.split(":", limit = 2)
            val state = byId[providerId.lowercase()]
            if (state != null && realModel.isNotBlank()) {
                val userKey = userKeys[state.def.id]
                val list = mutableListOf<Candidate>()
                if (userKey != null) list += Candidate(state.def.id, userKey.baseUrl ?: state.def.defaultBaseUrl, realModel, userKey.key, ownKey = true)
                if (state.configured) {
                    val ks = state.pickKey()
                    if (ks != null || !state.def.needsKey)
                        list += Candidate(state.def.id, state.def.defaultBaseUrl, realModel, ks?.value, ks)
                }
                return list
            }
        }
        if (":" in trimmed) {
            val (providerId, realModel) = trimmed.split(":", limit = 2)
            if (providerId.lowercase() == "custom" && realModel.isNotBlank()) {
                val custom = userKeys["custom"]
                val base = custom?.baseUrl?.takeIf { it.isNotBlank() }
                if (custom != null && base != null) {
                    return listOf(Candidate("custom", base, realModel, custom.key, ownKey = true))
                }
            }
        }
        // Known real model on some provider -> that provider (+ same alias fallbacks).
        for (state in configuredProviders()) {
            val alias = state.def.models.entries.firstOrNull { it.value == trimmed }?.key ?: continue
            val head = candidatesFor(alias, userKeys).filter { it.providerId == state.def.id }
            val tail = candidatesFor(alias, userKeys).filter { it.providerId != state.def.id }
            return head + tail
        }
        return emptyList()
    }

    fun healthJson(): JsonArray = buildJsonArray {
        for (state in providers) {
            add(buildJsonObject {
                put("id", state.def.id)
                put("name", state.def.name)
                put("configured", state.configured)
                put("needsKey", state.def.needsKey)
                state.def.note?.let { put("note", it) }
                put("keys", state.keys.size)
                put("healthyKeys", state.healthyKeys())
                put("successes", state.keys.sumOf { it.successes })
                put("failures", state.keys.sumOf { it.failures })
                put("rateLimited", state.keys.sumOf { it.rateLimited })
                val cooling = state.keys.map { it.cooldownUntilMs }.filter { it > System.currentTimeMillis() }
                if (cooling.isNotEmpty()) put("cooldownUntilMs", cooling.min())
                state.keys.firstNotNullOfOrNull { it.lastError }?.let { put("lastError", it) }
                putJsonObject("models") { state.def.models.forEach { (a, m) -> put(a, m) } }
            })
        }
    }
}

fun startOfUtcDayMs(now: Long = System.currentTimeMillis()): Long =
    LocalDate.now(ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        .let { if (it <= now) it else it - 24 * 3600 * 1000 }

fun newApiKey(): String {
    val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
    return "edz_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}

fun maskKey(key: String?): String = when {
    key.isNullOrBlank() -> ""
    key.length <= 8 -> "••••"
    else -> key.take(4) + "…" + key.takeLast(4)
}

class ZenDeps(
    val config: AppConfig,
    val db: Db,
    val client: HttpClient,
    val rateLimiter: RateLimiter,
    val pool: ProviderPool,
) {
    val ollamaBase: String = ollamaBaseUrl(config.env)
    val discovery = OllamaDiscovery(client, ollamaBase)
    val localQueue = LocalQueue(
        config.env["LOCAL_QUEUE_MAX"]?.toIntOrNull()?.coerceIn(0, 32) ?: 4
    )
    val demoOffline: Boolean = demoOffline(config.env)
    /** Per-candidate timeout for cloud providers (hop on timeout/429/5xx). */
    val candidateTimeoutMs: Long =
        config.env["ZEN_CANDIDATE_TIMEOUT_MS"]?.toLongOrNull()?.coerceIn(5_000, 300_000) ?: 25_000
    fun localCandidate(model: String?): Candidate? =
        model?.takeIf { it.isNotBlank() }?.let { Candidate("ollama", "$ollamaBase/v1", it, null, local = true) }
}

/** Resolves JWT access token OR personal API key (`edz_…`, Bearer or X-Api-Key). */
internal suspend fun resolveZenUser(call: ApplicationCall, deps: ZenDeps): UserRow? {
    val presented = call.request.header("X-Api-Key")?.trim()?.takeIf { it.isNotEmpty() }
        ?: call.request.header(HttpHeaders.Authorization)
            ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
        ?: return null
    val userId = if (presented.startsWith("edz_")) {
        io { deps.db.apiKeyUser(hashToken(presented)) }
    } else {
        verifyAccessToken(presented, deps.config.jwtSecret)?.subject?.toLongOrNull()
    } ?: return null
    return io { deps.db.userById(userId) }
}

/** User's own connected provider keys, decrypted (first connected row per provider wins). */
internal suspend fun userProviderKeys(deps: ZenDeps, userId: Long): Map<String, OwnProviderKey> =
    io { deps.db.listProviderKeys(userId) }
        .filter { it.status == "connected" }
        .groupBy { it.provider }
        .mapValues { (_, rows) ->
            val row = rows.first()
            OwnProviderKey(
                key = row.keyEncrypted?.let {
                    runCatching { decryptToken(it, deps.config.encryptionKey) }.getOrNull()
                },
                baseUrl = row.baseUrl,
                model = row.model,
            )
        }

internal suspend fun checkZenQuota(call: ApplicationCall, deps: ZenDeps, user: UserRow): Boolean {
    if (!deps.config.zenEnabled) {
        call.respondError(HttpStatusCode.ServiceUnavailable, "zen_disabled", "Zen gateway is disabled (ZEN_ENABLED=false)")
        return false
    }
    if (user.banned) {
        call.respondError(HttpStatusCode.Forbidden, "banned", "account is banned")
        return false
    }
    if (user.premium) return true
    val decision = deps.rateLimiter.tryAcquire("zen:user:${user.id}", deps.config.zenQuotaRequestsPerMinute)
    if (!decision.allowed) {
        val retry = ((decision.retryAfterMs + 999) / 1000).coerceAtLeast(1)
        call.response.header(HttpHeaders.RetryAfter, retry.toString())
        call.respondError(HttpStatusCode.TooManyRequests, "quota_requests", "Zen quota: max ${deps.config.zenQuotaRequestsPerMinute} requests/minute, retry in ${retry}s")
        return false
    }
    val (_, prompt, completion) = io { deps.db.usageSince(user.id, startOfUtcDayMs()) }
    if (prompt + completion >= deps.config.zenQuotaTokensPerDay) {
        call.respondError(HttpStatusCode.TooManyRequests, "quota_tokens", "Zen quota: daily token limit (${deps.config.zenQuotaTokensPerDay}) reached, resets at UTC midnight")
        return false
    }
    return true
}

private fun estimateTokens(text: String): Long = (text.length / 4).toLong().coerceAtLeast(1)

private fun parseUsage(json: JsonObject?): Pair<Long, Long>? {
    val usage = json?.get("usage") as? JsonObject ?: return null
    val prompt = (usage["prompt_tokens"] as? JsonPrimitive)?.longOrNull ?: 0
    val completion = (usage["completion_tokens"] as? JsonPrimitive)?.longOrNull ?: 0
    return prompt to completion
}

private fun markCandidateResult(candidate: Candidate, status: Int, retryAfterSec: Long?) {
    val ks = candidate.keyState ?: return
    ks.lastUsedMs = System.currentTimeMillis()
    when {
        status in 200..299 -> { ks.successes++; ks.lastError = null }
        status == 429 -> {
            ks.rateLimited++; ks.failures++; ks.lastError = "429 rate limited"
            ks.cooldownUntilMs = System.currentTimeMillis() + (retryAfterSec ?: 60).coerceIn(5, 3600) * 1000
        }
        status == 401 || status == 403 -> {
            ks.failures++; ks.lastError = "$status auth"
            ks.cooldownUntilMs = System.currentTimeMillis() + 10 * 60 * 1000
        }
        status >= 500 -> {
            ks.failures++; ks.lastError = "$status upstream"
            if (ks.failures % 3L == 0L) ks.cooldownUntilMs = System.currentTimeMillis() + 30_000
        }
        else -> { ks.failures++; ks.lastError = "$status" }
    }
}

/**
 * Core chat call with fallback. Returns true if a response was committed.
 * Non-streaming and streaming share the candidate loop; streaming only
 * commits once an upstream returns 2xx, so 429/5xx can still fall back.
 */

/**
 * Native Ollama /api/chat for local text chat: unlike the OpenAI-compatible
 * endpoint it honours options (num_ctx/num_predict) and keep_alive, so the
 * warm resident model is not reloaded at the default 4096 context.
 * Converts the response back to OpenAI shape (JSON or SSE).
 */
private suspend fun zenLocalNative(
    call: ApplicationCall, deps: ZenDeps, user: UserRow, requestedModel: String,
    candidate: Candidate, messages: JsonArray, stream: Boolean,
    tuning: LocalTuning, body: JsonObject, hops: Int,
): Boolean {
    val nativeMessages = buildJsonArray {
        for (m in messages) {
            val obj = m as? JsonObject ?: continue
            val role = (obj["role"] as? JsonPrimitive)?.contentOrNull ?: "user"
            val content = when (val c = obj["content"]) {
                is JsonPrimitive -> c.contentOrNull ?: ""
                is JsonArray -> c.mapNotNull {
                    ((it as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull
                }.joinToString("\n")
                else -> ""
            }
            add(buildJsonObject { put("role", role); put("content", content) })
        }
    }
    val payload = buildJsonObject {
        put("model", candidate.model); put("messages", nativeMessages)
        put("stream", stream); put("keep_alive", tuning.keepAlive)
        putJsonObject("options") {
            put("num_ctx", tuning.numCtx); put("num_predict", tuning.maxTokens)
            (body["temperature"] as? JsonPrimitive)?.let { put("temperature", it) }
        }
    }
    return try {
        deps.client.prepareRequest("${deps.ollamaBase}/api/chat") {
            method = HttpMethod.Post
            timeout { connectTimeoutMillis = 5_000; requestTimeoutMillis = 300_000; socketTimeoutMillis = 300_000 }
            header(HttpHeaders.ContentType, "application/json")
            setBody(payload.toString())
        }.execute { resp ->
            if (resp.status.value !in 200..299) {
                zenLog.info("zen local native failed model={} status={}", candidate.model, resp.status.value)
                return@execute false
            }
            call.response.header("X-Zen-Provider", "ollama")
            call.response.header("X-Zen-Model", candidate.model)
            call.response.header("X-EasyDev-Provider", "ollama")
            call.response.header("X-EasyDev-Model", "local/${candidate.model}")
            call.response.header("X-EasyDev-Hops", hops.toString())
            call.response.header("X-EasyDev-Local", "true")
            if (!stream) {
                val parsed = runCatching { Json.parseToJsonElement(resp.bodyAsText()).jsonObject }.getOrNull()
                val content = ((parsed?.get("message") as? JsonObject)?.get("content") as? JsonPrimitive)?.contentOrNull ?: ""
                val prompt = (parsed?.get("prompt_eval_count") as? JsonPrimitive)?.longOrNull ?: 0
                val completion = (parsed?.get("eval_count") as? JsonPrimitive)?.longOrNull ?: estimateTokens(content)
                io { deps.db.recordUsage(user.id, "chat", requestedModel, "ollama", candidate.model, prompt, completion) }
                call.respondText(buildJsonObject {
                    put("id", "chatcmpl-local"); put("object", "chat.completion"); put("model", requestedModel)
                    putJsonArray("choices") { add(buildJsonObject {
                        put("index", 0)
                        putJsonObject("message") { put("role", "assistant"); put("content", content) }
                        put("finish_reason", "stop")
                    }) }
                    putJsonObject("usage") {
                        put("prompt_tokens", prompt); put("completion_tokens", completion)
                        put("total_tokens", prompt + completion)
                    }
                    putJsonObject("easydev") {
                        put("provider", "ollama"); put("model", "local/${candidate.model}")
                        put("hops", hops); put("local", true)
                    }
                }.toString(), ContentType.Application.Json, HttpStatusCode.OK)
                return@execute true
            }
            call.response.header("X-Accel-Buffering", "no")
            call.response.header(HttpHeaders.CacheControl, "no-cache")
            val upstream = resp.bodyAsChannel()
            var prompt = 0L; var completion = 0L
            call.respond(object : OutgoingContent.WriteChannelContent() {
                override val contentType: ContentType = ContentType.Text.EventStream
                override val status: HttpStatusCode = HttpStatusCode.OK
                override suspend fun writeTo(channel: ByteWriteChannel) {
                    channel.writeFully(": easydev provider=ollama model=${candidate.model} hops=$hops local=true\n\n".toByteArray())
                    channel.flush()
                    while (true) {
                        val line = upstream.readUTF8Line() ?: break
                        if (line.isBlank()) continue
                        val obj = runCatching { Json.parseToJsonElement(line).jsonObject }.getOrNull() ?: continue
                        val delta = ((obj["message"] as? JsonObject)?.get("content") as? JsonPrimitive)?.contentOrNull ?: ""
                        val done = (obj["done"] as? JsonPrimitive)?.booleanOrNull == true
                        if (done) {
                            prompt = (obj["prompt_eval_count"] as? JsonPrimitive)?.longOrNull ?: prompt
                            completion = (obj["eval_count"] as? JsonPrimitive)?.longOrNull ?: completion
                        }
                        if (delta.isNotEmpty() || done) {
                            val chunk = buildJsonObject {
                                put("id", "chatcmpl-local"); put("object", "chat.completion.chunk"); put("model", requestedModel)
                                putJsonArray("choices") { add(buildJsonObject {
                                    put("index", 0)
                                    putJsonObject("delta") { if (delta.isNotEmpty()) put("content", delta) }
                                    if (done) put("finish_reason", "stop")
                                }) }
                                if (done) putJsonObject("usage") {
                                    put("prompt_tokens", prompt); put("completion_tokens", completion)
                                    put("total_tokens", prompt + completion)
                                }
                            }
                            channel.writeFully("data: $chunk\n\n".toByteArray()); channel.flush()
                        }
                        if (done) break
                    }
                    channel.writeFully("data: [DONE]\n\n".toByteArray()); channel.flush()
                }
            })
            runCatching {
                io { deps.db.recordUsage(user.id, "chat", requestedModel, "ollama", candidate.model, prompt, completion) }
            }
            true
        }
    } catch (e: CancellationException) { throw e }
    catch (e: Exception) {
        zenLog.info("zen local native error model={} error={}", candidate.model, e.javaClass.simpleName)
        false
    }
}

internal suspend fun zenChat(call: ApplicationCall, deps: ZenDeps, user: UserRow, body: JsonObject) {
    val requestedModel = (body["model"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: "auto"
    val stream = (body["stream"] as? JsonPrimitive)?.booleanOrNull == true
    val messagesText = body["messages"]?.toString() ?: ""
    // Any image part routes to a vision model, even when the client picked a
    // text alias (fast/code/a local text model): a text model cannot see it.
    val hasImage = messagesHaveImage(body["messages"])
    val hasTools = body["tools"] != null
    val agent = freeAgentFor(requestedModel)
    val short = aliasShort(requestedModel)
    val effectiveShort = when {
        hasImage -> "vision"
        agent?.cloudAlias == "auto" -> if (hasTools) "code" else "fast"
        agent?.cloudAlias != null -> agent.cloudAlias
        short == "auto" -> if (hasTools) "code" else "fast"
        else -> short
    }
    val userKeys = userProviderKeys(deps, user.id)
    // Local Ollama: auto-discovered, always the LAST fallback for cloud
    // aliases (cloud first), the only route for local catalog agents /
    // DEMO_OFFLINE. A catalog target that is not pulled yet falls back to a
    // suitable pulled local model instead of failing (see Catalog.kt).
    val localModels = deps.discovery.models()
    val localAliases = resolveLocalAliases(localModels)
    val localForAlias = when (effectiveShort) {
        "vision" -> localAliases.vision ?: localAliases.general
        "code", "reasoning" -> localAliases.code
        else -> localAliases.general
    }
    fun localCandidates(models: List<String?>): List<Candidate> =
        models.filterNotNull().distinct().mapNotNull { deps.localCandidate(it) }
    // With an image, the local fallback chain is the vision chain
    // (moondream first), whatever text alias the client picked.
    val chainAgent = if (hasImage) freeAgentFor("easydev-free-vision") else agent
    val agentLocalChain = chainAgent?.let { localFallbackChain(it, localModels) } ?: emptyList()
    val requestedLower = requestedModel.trim().lowercase()
    val candidates: List<Candidate> = when {
        requestedLower.startsWith("local/") -> {
            val target = requestedModel.trim().substring(6)
            localCandidates(
                listOf(
                    if (hasImage) localAliases.vision else null,
                    matchLocalModel(target, localModels),
                    // Not pulled: fall back to a pulled local model, if any.
                    if (hasImage) localAliases.general else localForAlias,
                )
            )
        }
        agent != null && agent.isLocal ->
            localCandidates(
                (if (hasImage) listOf(localAliases.vision) else emptyList()) + agentLocalChain
            )
        deps.demoOffline ->
            localCandidates(
                (if (hasImage) listOf(localAliases.vision) else emptyList()) +
                    agentLocalChain.ifEmpty { listOfNotNull(localForAlias) }
            )
        effectiveShort != null ->
            // Drop the static pooled-ollama entry; discovered local goes last.
            deps.pool.candidatesFor(effectiveShort, userKeys)
                .filter { !(it.providerId == "ollama" && !it.ownKey) } +
                localCandidates(agentLocalChain.ifEmpty { listOfNotNull(localForAlias) })
        hasImage ->
            // Direct provider:model with an image: vision chain first.
            deps.pool.candidatesFor("vision", userKeys)
                .filter { !(it.providerId == "ollama" && !it.ownKey) } +
                localCandidates(listOf(localAliases.vision)) +
                deps.pool.candidatesForModel(requestedModel, userKeys)
        else -> deps.pool.candidatesForModel(requestedModel, userKeys)
    }.distinctBy { Triple(it.providerId, it.model, it.local) }
    if (candidates.isEmpty()) {
        val pullHint = agent?.localModel?.takeIf { matchLocalModel(it, localModels) == null }
            ?.let { " Its local target '$it' is not pulled yet (ollama pull $it) and no local fallback model is pulled." }
            ?: ""
        return call.respondError(
            HttpStatusCode.ServiceUnavailable, "no_provider_configured",
            "no configured provider can serve model '$requestedModel'" +
                (if (localModels.isEmpty()) " (local Ollama not reachable at ${deps.ollamaBase} or no models pulled)" else "") +
                "." + pullHint + " Free agents: " + FREE_AGENTS.joinToString(", ") { it.id },
        )
    }
    var lastStatus = 502
    var lastBody = ""
    var hops = 0
    for (candidate in candidates) {
        var queueHeld = false
        if (candidate.local) {
            queueHeld = deps.localQueue.acquire()
            if (!queueHeld) {
                call.response.header(HttpHeaders.RetryAfter, "15")
                return call.respondError(
                    HttpStatusCode.TooManyRequests, "local_busy",
                    "local model is busy (1 concurrent, queue full) - retry in a few seconds",
                )
            }
        }
        try {
        // Easy Dev personality/identity, merged into the client's system
        // message when present. Built per candidate so the model name in
        // the prompt is the resolved target that will actually answer.
        val preparedMessages = (body["messages"] as? JsonArray)?.let { messages ->
            val injected = injectSystemPrompt(
                normalizeImageParts(messages),
                easyDevSystemPrompt(requestedModel, candidate, agent) + customCatalogPrompt(deps, user.id),
            )
            if (candidate.local) trimLocalMessages(injected, hasTools) else injected
        }
        val tuning = if (candidate.local) localTuning(
            deps.config.env, candidate.model,
            (body["max_tokens"] as? JsonPrimitive)?.intOrNull
                ?: (body["max_completion_tokens"] as? JsonPrimitive)?.intOrNull,
            hasTools,
        ) else null
        if (candidate.local && !hasTools && !hasImage && preparedMessages != null && tuning != null) {
            val nativeOk = zenLocalNative(call, deps, user, requestedModel, candidate, preparedMessages, stream, tuning, body, hops)
            if (queueHeld) { deps.localQueue.release(); queueHeld = false }
            if (nativeOk) return
            lastStatus = 502; lastBody = "local native failed"; hops++; continue
        }
        val upstreamBody = buildJsonObject {
            body.forEach { (k, v) ->
                if (k == "model") return@forEach
                if (candidate.local && k in setOf("max_tokens", "max_completion_tokens", "options", "keep_alive")) return@forEach
                if (candidate.local && isVisionModel(candidate.model) && k in setOf("tools", "tool_choice")) return@forEach
                if (k == "messages" && preparedMessages != null) put(k, preparedMessages) else put(k, v)
            }
            if (preparedMessages != null && body["messages"] == null) put("messages", preparedMessages)
            put("model", candidate.model)
            put("stream", stream)
            if (tuning != null) {
                put("max_tokens", tuning.maxTokens)
                put("keep_alive", tuning.keepAlive)
                putJsonObject("options") {
                    put("num_ctx", tuning.numCtx)
                    put("num_predict", tuning.maxTokens)
                }
            }
            if (stream && body["stream_options"] == null &&
                candidate.providerId in setOf("groq", "openrouter", "gemini", "cerebras", "mistral", "github")
            ) putJsonObject("stream_options") { put("include_usage", true) }
        }
        try {
            val committed = deps.client.prepareRequest("${candidate.baseUrl}/chat/completions") {
                method = HttpMethod.Post
                timeout {
                    connectTimeoutMillis = 10_000
                    requestTimeoutMillis = when {
                        stream -> Long.MAX_VALUE
                        candidate.local -> 300_000
                        else -> deps.candidateTimeoutMs
                    }
                    socketTimeoutMillis = if (candidate.local) 300_000 else 45_000
                }
                header(HttpHeaders.ContentType, "application/json")
                header(HttpHeaders.Accept, if (stream) "text/event-stream" else "application/json")
                candidate.key?.takeIf { it.isNotBlank() }?.let { header(HttpHeaders.Authorization, "Bearer $it") }
                if (candidate.providerId == "anthropic") {
                    candidate.key?.takeIf { it.isNotBlank() }?.let { header("x-api-key", it) }
                    header("anthropic-version", "2023-06-01")
                }
                if (candidate.providerId == "openrouter") {
                    header("HTTP-Referer", deps.config.publicBaseUrl ?: "https://easydev.local")
                    header("X-Title", "Easy Dev Zen")
                }
                setBody(upstreamBody.toString())
            }.execute { resp ->
                val status = resp.status.value
                val retryAfter = resp.headers[HttpHeaders.RetryAfter]?.toLongOrNull()
                if (status !in 200..299) {
                    lastStatus = status
                    lastBody = runCatching { resp.bodyAsText().take(2000) }.getOrDefault("")
                    markCandidateResult(candidate, status, retryAfter)
                    zenLog.info("zen candidate failed provider={} model={} status={} ownKey={}", candidate.providerId, candidate.model, status, candidate.ownKey)
                    return@execute false
                }
                markCandidateResult(candidate, status, null)
                call.response.header("X-Zen-Provider", candidate.providerId)
                call.response.header("X-Zen-Model", candidate.model)
                call.response.header("X-EasyDev-Provider", candidate.providerId)
                call.response.header(
                    "X-EasyDev-Model",
                    if (candidate.local) "local/${candidate.model}" else "${candidate.providerId}:${candidate.model}",
                )
                call.response.header("X-EasyDev-Hops", hops.toString())
                if (candidate.local) call.response.header("X-EasyDev-Local", "true")
                if (candidate.ownKey) call.response.header("X-Zen-Own-Key", "true")
                if (stream) {
                    streamZenResponse(call, deps, user, requestedModel, candidate, resp.bodyAsChannel(), messagesText, hops)
                } else {
                    val text = resp.bodyAsText()
                    val parsed = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
                    val usage = parseUsage(parsed)
                    val prompt = usage?.first ?: estimateTokens(messagesText)
                    val completion = usage?.second ?: estimateTokens(text)
                    io { deps.db.recordUsage(user.id, "chat", requestedModel, candidate.providerId, candidate.model, prompt, completion) }
                    // Present the alias the client asked for, keep everything else (incl. tool_calls).
                    val out = if (parsed != null) buildJsonObject {
                        parsed.forEach { (k, v) -> put(k, if (k == "model") JsonPrimitive(requestedModel) else v) }
                        if ("model" !in parsed) put("model", requestedModel)
                        putJsonObject("easydev") {
                            put("provider", candidate.providerId)
                            put("model", if (candidate.local) "local/${candidate.model}" else candidate.model)
                            put("hops", hops)
                            put("local", candidate.local)
                        }
                    }.toString() else text
                    call.respondText(out, ContentType.Application.Json, HttpStatusCode.OK)
                }
                true
            }
            if (committed) return
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            lastStatus = 502
            lastBody = e.javaClass.simpleName
            markCandidateResult(candidate, 502, null)
            zenLog.info("zen candidate error provider={} model={} error={}", candidate.providerId, candidate.model, e.javaClass.simpleName)
        } finally {
            if (queueHeld) deps.localQueue.release()
        }
        hops++
        } catch (e: CancellationException) {
            throw e
        }
    }
    io { deps.db.recordUsage(user.id, "chat", requestedModel, null, null, 0, 0, status = "error") }
    val status = when (lastStatus) {
        429 -> HttpStatusCode.TooManyRequests
        400 -> HttpStatusCode.BadRequest
        else -> HttpStatusCode.BadGateway
    }
    call.respondError(status, "zen_upstream_error", "all Zen providers failed for '$requestedModel' (last upstream $lastStatus): ${lastBody.take(500)}")
}

private suspend fun streamZenResponse(
    call: ApplicationCall, deps: ZenDeps, user: UserRow, requestedModel: String,
    candidate: Candidate, upstream: io.ktor.utils.io.ByteReadChannel, promptText: String, hops: Int = 0,
) {
    call.response.header("X-Accel-Buffering", "no")
    call.response.header(HttpHeaders.CacheControl, "no-cache")
    val done = CompletableDeferred<Unit>()
    var streamedChars = 0L
    var usage: Pair<Long, Long>? = null
    var tail = ""
    call.respond(object : OutgoingContent.WriteChannelContent() {
        override val contentType: ContentType = ContentType.Text.EventStream
        override val status: HttpStatusCode = HttpStatusCode.OK
        override suspend fun writeTo(channel: ByteWriteChannel) {
            try {
                channel.writeFully(
                    ": easydev provider=${candidate.providerId} model=${candidate.model} hops=$hops local=${candidate.local}\n\n"
                        .toByteArray(Charsets.UTF_8)
                )
                channel.flush()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val read = upstream.readAvailable(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    channel.writeFully(buffer, 0, read)
                    channel.flush()
                    streamedChars += read
                    // Best-effort usage extraction from SSE data lines.
                    val chunk = tail + String(buffer, 0, read, Charsets.UTF_8)
                    tail = chunk.takeLast(512)
                    if (chunk.contains("\"usage\"")) {
                        for (line in chunk.lineSequence()) {
                            val data = line.trim().removePrefix("data:").trim()
                            if (data.startsWith("{")) {
                                val parsed = runCatching { Json.parseToJsonElement(data).jsonObject }.getOrNull()
                                parseUsage(parsed)?.let { usage = it }
                            }
                        }
                    }
                }
                runCatching { channel.flush() }
            } catch (e: CancellationException) {
                upstream.cancel(e); throw e
            } catch (e: Exception) {
                upstream.cancel(e)
                zenLog.debug("zen stream ended: {}", e.message)
            } finally {
                done.complete(Unit)
            }
        }
    })
    done.await()
    val prompt = usage?.first ?: estimateTokens(promptText)
    val completion = usage?.second ?: estimateTokens("x".repeat(streamedChars.coerceAtMost(1_000_000).toInt()))
    runCatching {
        io { deps.db.recordUsage(user.id, "chat", requestedModel, candidate.providerId, candidate.model, prompt, completion) }
    }
}

/** Audio transcription: Groq Whisper (pool or own key), Mistral, then local whisper (WHISPER_URL service / WHISPER_CMD / faster-whisper). */
internal suspend fun zenTranscribe(
    call: ApplicationCall, deps: ZenDeps, user: UserRow,
    fileBytes: ByteArray, filename: String, contentType: String?, fields: Map<String, String>,
): Boolean {
    val userKeys = userProviderKeys(deps, user.id)
    data class Target(val provider: String, val baseUrl: String, val key: String?, val model: String, val ks: KeyState?)
    val targets = mutableListOf<Target>()
    userKeys["groq"]?.let { targets += Target("groq", it.baseUrl ?: "https://api.groq.com/openai/v1", it.key, fields["model"]?.takeIf { m -> m.contains("whisper") } ?: "whisper-large-v3-turbo", null) }
    deps.pool.provider("groq")?.takeIf { it.configured }?.let { state ->
        state.pickKey()?.let { ks -> targets += Target("groq", state.def.defaultBaseUrl, ks.value, "whisper-large-v3-turbo", ks) }
    }
    deps.pool.provider("mistral")?.takeIf { it.configured }?.let { state ->
        state.pickKey()?.let { ks -> targets += Target("mistral", state.def.defaultBaseUrl, ks.value, "voxtral-mini-latest", ks) }
    }
    if (targets.isEmpty()) {
        return zenTranscribeLocal(call, deps, user, fileBytes, filename, fields, cloudConfigured = false)
    }
    var lastStatus = 502; var lastBody = ""
    for (target in targets) {
        try {
            val ok = deps.client.prepareRequest("${target.baseUrl}/audio/transcriptions") {
                method = HttpMethod.Post
                timeout { connectTimeoutMillis = 10_000; requestTimeoutMillis = 300_000; socketTimeoutMillis = 120_000 }
                target.key?.takeIf { it.isNotBlank() }?.let { header(HttpHeaders.Authorization, "Bearer $it") }
                setBody(MultiPartFormDataContent(formData {
                    append("file", fileBytes, Headers.build {
                        append(HttpHeaders.ContentType, contentType ?: "application/octet-stream")
                        append(HttpHeaders.ContentDisposition, "filename=\"$filename\"")
                    })
                    append("model", target.model)
                    fields["language"]?.let { append("language", it) }
                    fields["response_format"]?.let { append("response_format", it) }
                    fields["prompt"]?.let { append("prompt", it) }
                }))
            }.execute { resp ->
                val text = resp.bodyAsText()
                if (resp.status.value !in 200..299) {
                    lastStatus = resp.status.value; lastBody = text.take(1000)
                    target.ks?.let { markCandidateResult(Candidate(target.provider, target.baseUrl, target.model, target.key, it), resp.status.value, resp.headers[HttpHeaders.RetryAfter]?.toLongOrNull()) }
                    return@execute false
                }
                target.ks?.let { markCandidateResult(Candidate(target.provider, target.baseUrl, target.model, target.key, it), 200, null) }
                call.response.header("X-Zen-Provider", target.provider)
                call.response.header("X-Zen-Model", target.model)
                io { deps.db.recordUsage(user.id, "transcription", null, target.provider, target.model, 0, estimateTokens(text)) }
                val ct = resp.headers[HttpHeaders.ContentType]?.let { runCatching { ContentType.parse(it) }.getOrNull() }
                    ?: ContentType.Application.Json
                call.respondText(text, ct, HttpStatusCode.OK)
                true
            }
            if (ok) return true
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { lastStatus = 502; lastBody = e.javaClass.simpleName }
    }
    // Cloud providers all failed: local whisper is the last resort.
    if (zenTranscribeLocal(call, deps, user, fileBytes, filename, fields, cloudConfigured = true)) return true
    if (!call.response.isCommitted) {
        call.respondError(HttpStatusCode.BadGateway, "transcription_failed", "transcription failed (upstream $lastStatus): ${lastBody.take(400)}")
    }
    return false
}

/**
 * Local whisper fallback for /v1/audio/transcriptions. Returns true when a
 * transcript was sent. When no cloud provider was configured either, an
 * unavailable local whisper is a 501 naming what to configure; when cloud
 * was configured (and failed), the caller reports the cloud failure instead.
 */
private suspend fun zenTranscribeLocal(
    call: ApplicationCall, deps: ZenDeps, user: UserRow,
    fileBytes: ByteArray, filename: String, fields: Map<String, String>, cloudConfigured: Boolean,
): Boolean {
    val local = transcribeLocally(deps, fileBytes, filename, fields["language"])
    val text = local.text
    if (text == null) {
        zenLog.info("local whisper fallback unavailable: {}", local.error)
        if (!cloudConfigured) {
            call.respondError(
                HttpStatusCode.NotImplemented, "transcription_unavailable",
                "audio transcription needs a Groq key (GROQ_API_KEYS env or Connect AI), a Mistral key, " +
                    "or a local whisper service. " + (local.error ?: ""),
            )
        }
        return false
    }
    call.response.header("X-Zen-Provider", local.provider ?: "whisper-local")
    call.response.header("X-Zen-Model", local.model ?: "whisper")
    call.response.header("X-EasyDev-Provider", local.provider ?: "whisper-local")
    call.response.header("X-EasyDev-Local", "true")
    io {
        deps.db.recordUsage(
            user.id, "transcription", null, local.provider ?: "whisper-local",
            local.model, 0, estimateTokens(text),
        )
    }
    if (fields["response_format"]?.lowercase() == "text") {
        call.respondText(text, ContentType.Text.Plain, HttpStatusCode.OK)
    } else {
        call.respondText(buildJsonObject {
            put("text", text)
            local.language?.let { put("language", it) }
            putJsonObject("easydev") {
                put("provider", local.provider ?: "whisper-local")
                put("model", local.model ?: "whisper")
                put("local", true)
            }
        }.toString(), ContentType.Application.Json, HttpStatusCode.OK)
    }
    return true
}

internal suspend fun readMultipartFile(call: ApplicationCall, maxBytes: Long): Triple<ByteArray, String, Map<String, String>>? {
    val multipart = call.receiveMultipart()
    var fileBytes: ByteArray? = null
    var filename = "upload.bin"
    val fields = mutableMapOf<String, String>()
    while (true) {
        val part = multipart.readPart() ?: break
        try {
            when (part) {
                is PartData.FileItem -> {
                    filename = part.originalFileName?.takeIf { it.isNotBlank() } ?: filename
                    val bytes = part.provider().use { it.readBytes() }
                    if (bytes.size > maxBytes) return null
                    fileBytes = bytes
                }
                is PartData.BinaryChannelItem -> {
                    val bytes = part.provider().readRemainingBytes(maxBytes) ?: return null
                    fileBytes = bytes
                }
                is PartData.FormItem -> fields[part.name ?: ""] = part.value
                else -> Unit
            }
        } finally { part.dispose() }
    }
    val bytes = fileBytes ?: return null
    return Triple(bytes, filename, fields)
}

internal suspend fun io.ktor.utils.io.ByteReadChannel.readRemainingBytes(maxBytes: Long): ByteArray? {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(64 * 1024)
    while (true) {
        val read = readAvailable(buffer)
        if (read < 0) break
        if (read == 0) continue
        out.write(buffer, 0, read)
        if (out.size() > maxBytes) return null
    }
    return out.toByteArray()
}

/** Enabled custom skills/MCP for this user, appended to the system prompt. */
internal fun customCatalogPrompt(deps: ZenDeps, userId: Long): String {
    val skills = runCatching { deps.db.customCatalog(userId, "skill") }.getOrDefault(emptyList())
        .filter { it.enabled && it.mode in setOf("assistant", "both") }
    val mcp = runCatching { deps.db.customCatalog(userId, "mcp") }.getOrDefault(emptyList())
        .filter { it.enabled && it.mode in setOf("assistant", "both") }
    if (skills.isEmpty() && mcp.isEmpty()) return ""
    return buildString {
        if (skills.isNotEmpty()) {
            append("\n\nUser custom skills (follow these instructions when relevant):")
            skills.take(20).forEach { append("\n- ${it.name}: ${it.description} ${it.detail}".take(1200)) }
        }
        if (mcp.isNotEmpty()) {
            append("\n\nUser MCP servers configured (available in coding mode): ")
            append(mcp.take(20).joinToString(", ") { it.name })
        }
    }
}

fun Route.zenRoutes(deps: ZenDeps) {
    val config = deps.config
    val db = deps.db

    get("/config/public") {
        val localModels = deps.discovery.models()
        call.respondText(buildJsonObject {
            put("service", "easydev-companion")
            put("version", VERSION)
            put("zenEnabled", config.zenEnabled)
            put("testMode", config.testMode)
            if (config.googleClientId != null) put("googleClientId", config.googleClientId) else put("googleClientId", JsonPrimitive(null as String?))
            put("googleEnabled", config.googleClientId != null)
            put("googleOAuthEnabled", config.googleClientId != null && config.googleClientSecret != null)
            put("githubOAuthEnabled", config.githubClientId != null && config.githubClientSecret != null)
            put("openRouterOAuthEnabled", true)
            put("imageGenerationEnabled", true)
            put("featuresUrl", "/features")
            // The full free-agent catalog (>= 10) is always listed, even
            // before every local target model has been pulled.
            putJsonArray("zenAliases") { FREE_AGENTS.forEach { add(JsonPrimitive(it.id)) } }
            putJsonArray("freeAgents") { FREE_AGENTS.forEach { add(JsonPrimitive(it.id)) } }
            putJsonArray("zenProviders") {
                (deps.pool.configuredProviders().map { it.def.id } +
                    if (localModels.isNotEmpty()) listOf("ollama") else emptyList())
                    .distinct().forEach { add(JsonPrimitive(it)) }
            }
            put("demoOffline", deps.demoOffline)
            putJsonArray("localModels") { localModels.forEach { add(JsonPrimitive("local/$it")) } }
            put("terminalEnabled", terminalEnabled(config.env))
            put("whisperLocal", whisperUrl(config.env) != null ||
                !config.env["WHISPER_CMD"].isNullOrBlank())
            putJsonObject("quotas") {
                put("requestsPerMinute", config.zenQuotaRequestsPerMinute)
                put("tokensPerDay", config.zenQuotaTokensPerDay)
            }
        }.toString(), ContentType.Application.Json)
    }

    route("/v1") {
        get("/models") {
            val user = resolveZenUser(call, deps)
                ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized: send a JWT access token or personal API key (edz_…)")
            if (user.banned) return@get call.respondError(HttpStatusCode.Forbidden, "banned", "account is banned")
            val userKeys = userProviderKeys(deps, user.id)
            val localModels = deps.discovery.models()
            val nowSec = System.currentTimeMillis() / 1000
            val data = buildJsonArray {
                // Free-agent catalog: ALWAYS listed in full (>= 10 entries),
                // even when a local target is still pull-pending or no cloud
                // key is configured. `available`/`status` say honestly
                // whether it can serve right now (via target or fallback).
                for (agent in FREE_AGENTS) {
                    val localChain = localFallbackChain(agent, localModels)
                    val cloudChain = if (deps.demoOffline) emptyList() else agent.cloudAlias
                        ?.let { deps.pool.candidatesFor(if (it == "auto") "fast" else it, userKeys) }
                        ?.filter { !(it.providerId == "ollama" && !it.ownKey) }
                        ?: emptyList()
                    val pullPending = agent.localModel != null &&
                        matchLocalModel(agent.localModel, localModels) == null
                    val available = cloudChain.isNotEmpty() || localChain.isNotEmpty()
                    val resolvesTo = cloudChain.firstOrNull()
                        ?.let { "${it.providerId}:${it.model}" }
                        ?: localChain.firstOrNull()?.let { "local/$it" }
                    add(buildJsonObject {
                        put("id", agent.id)
                        put("object", "model")
                        put("created", nowSec)
                        put("owned_by", if (agent.isLocal) "ollama" else "easydev-zen")
                        put("name", agent.name)
                        put("description", agent.description)
                        put("free", true)
                        put("local", agent.isLocal)
                        put("available", available)
                        put(
                            "status", when {
                                available -> "available"
                                agent.isLocal || pullPending -> "pull_pending"
                                else -> "not_configured"
                            },
                        )
                        put("pull_pending", pullPending)
                        agent.localModel?.let { put("target_model", it) }
                        localChain.firstOrNull()?.let { put("fallback_model", "local/$it") }
                        resolvesTo?.let { put("resolves_to", it) }
                        putJsonArray("badges") {
                            agent.badges.forEach { add(JsonPrimitive(it)) }
                            if (agent.isLocal) { add(JsonPrimitive("Local")); add(JsonPrimitive("Free")) }
                        }
                        putJsonArray("capabilities") { agent.capabilities.forEach { add(JsonPrimitive(it)) } }
                        putJsonArray("providers") {
                            (cloudChain.map { it.providerId } +
                                if (localChain.isNotEmpty()) listOf("ollama") else emptyList())
                                .distinct().forEach { add(JsonPrimitive(it)) }
                        }
                    })
                }
                // Discovered local models by real name: local/<model>.
                for (real in localModels) {
                    val caps = listOf("chat", "streaming") +
                        (if (isVisionModel(real)) listOf("vision") else emptyList()) +
                        (if (isCodeModel(real)) listOf("code") else emptyList())
                    add(buildJsonObject {
                        put("id", "local/$real")
                        put("object", "model")
                        put("created", nowSec)
                        put("owned_by", "ollama")
                        put("name", "$real (local)")
                        put("description", "Local model on this server ($real), no cloud, no key")
                        put("free", true)
                        put("available", true)
                        put("status", "available")
                        put("pull_pending", false)
                        putJsonArray("badges") {
                            add(JsonPrimitive("Local")); add(JsonPrimitive("Free"))
                            add(JsonPrimitive("local")); add(JsonPrimitive("free"))
                        }
                        putJsonArray("capabilities") { caps.forEach { add(JsonPrimitive(it)) } }
                        putJsonArray("providers") { add(JsonPrimitive("ollama")) }
                        put("resolves_to", "local/$real")
                        put("target_model", real)
                        put("local", true)
                    })
                }
                // Real cloud models behind the aliases, as provider:model.
                for (state in deps.pool.configuredProviders()) {
                    if (state.def.id == "ollama") continue
                    for ((alias, model) in state.def.models) {
                        add(buildJsonObject {
                            put("id", "${state.def.id}:$model")
                            put("object", "model")
                            put("created", nowSec)
                            put("owned_by", state.def.id)
                            put("free", true)
                            put("available", true)
                            put("status", "available")
                            putJsonArray("badges") { add(JsonPrimitive("free")) }
                            putJsonArray("capabilities") {
                                (ALIAS_META[alias]?.third ?: listOf("chat")).forEach { add(JsonPrimitive(it)) }
                            }
                        })
                    }
                }
            }
            call.respondText(
                buildJsonObject { put("object", "list"); put("data", data) }.toString(),
                ContentType.Application.Json,
            )
        }

        post("/chat/completions") {
            val user = resolveZenUser(call, deps)
                ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized: send a JWT access token or personal API key (edz_…)")
            val raw = runCatching { call.receiveText() }.getOrNull()
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON body")
            val body = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected JSON object body")
            if (body["messages"] == null)
                return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "messages is required")
            if (!checkZenQuota(call, deps, user)) return@post
            zenChat(call, deps, user, body)
        }

        post("/audio/transcriptions") {
            val user = resolveZenUser(call, deps)
                ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized: send a JWT access token or personal API key (edz_…)")
            if (!checkZenQuota(call, deps, user)) return@post
            val upload = readMultipartFile(call, config.mediaMaxBytes)
                ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "multipart file field is required (max ${config.mediaMaxBytes} bytes)")
            val (bytes, filename, fields) = upload
            zenTranscribe(call, deps, user, bytes, filename, null, fields)
        }
    }

    // Personal API keys + usage (JWT only: an API key cannot mint more keys).
    authenticate("auth-jwt") {
        post("/me/api-keys") {
            val uid = call.userId() ?: return@post call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val req = runCatching { call.receive<CreateApiKeyRequest>() }.getOrNull() ?: CreateApiKeyRequest()
            val name = req.name.trim().take(60).ifEmpty { "default" }
            val key = newApiKey()
            val row = io { db.createApiKey(uid, name, hashToken(key), key.take(12)) }
            audit(db, uid, "api_key_created", call, config, detail = "${row.id}:$name")
            call.respond(HttpStatusCode.Created, ApiKeyDto(row.id, row.name, row.prefix, row.createdAt, null, false, key = key))
        }
        get("/me/api-keys") {
            val uid = call.userId() ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val keys = io { db.listApiKeys(uid) }
            call.respond(ApiKeyListResponse(keys.map { ApiKeyDto(it.id, it.name, it.prefix, it.createdAt, it.lastUsedAt, it.revoked) }))
        }
        delete("/me/api-keys/{id}") {
            val uid = call.userId() ?: return@delete call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val id = call.parameters["id"]?.toLongOrNull()
                ?: return@delete call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid api key id")
            if (!io { db.revokeApiKey(uid, id) })
                return@delete call.respondError(HttpStatusCode.NotFound, "api_key_not_found", "api key not found or already revoked")
            audit(db, uid, "api_key_revoked", call, config, detail = id.toString())
            call.respond(OkResponse(ok = true))
        }
        get("/me/usage") {
            val uid = call.userId() ?: return@get call.respondError(HttpStatusCode.Unauthorized, "unauthorized", "unauthorized")
            val (requests, prompt, completion) = io { db.usageSince(uid, startOfUtcDayMs()) }
            val recent = io { db.recentUsage(uid, 50) }
            call.respond(UsageResponse(
                requestsToday = requests, promptTokensToday = prompt, completionTokensToday = completion,
                totalTokensToday = prompt + completion,
                quotaRequestsPerMinute = config.zenQuotaRequestsPerMinute,
                quotaTokensPerDay = config.zenQuotaTokensPerDay,
                recent = recent.map {
                    UsageRecordDto(it.id, it.kind, it.alias, it.provider, it.model, it.promptTokens, it.completionTokens, it.totalTokens, it.status, it.createdAt)
                },
            ))
        }

    }

    // ---- admin panel: username/password login (ADMIN_USERNAME +
    // ADMIN_PASSWORD_HASH bcrypt in env) OR a user JWT whose email is in
    // ADMIN_EMAILS. Admin token is a short-lived type=admin JWT. ----
    suspend fun ApplicationCall.requireAdmin(): Boolean {
        val bearer = request.header(HttpHeaders.Authorization)
            ?.takeIf { it.startsWith("Bearer ", ignoreCase = true) }?.substring(7)?.trim()
        if (bearer != null && verifyAdminToken(bearer, config.jwtSecret)) return true
        val uid = bearer?.let { verifyAccessToken(it, config.jwtSecret)?.subject?.toLongOrNull() }
        val user = uid?.let { io { db.userById(it) } }
        if (user != null && user.email.lowercase() in config.adminEmails) return true
        if (user != null) {
            respondError(HttpStatusCode.Forbidden, "admin_forbidden", "admin access required")
        } else {
            respondError(HttpStatusCode.Unauthorized, "admin_unauthorized", "admin login required")
        }
        return false
    }

    post("/admin/login") {
        val hash = config.adminPasswordHash
            ?: return@post call.respondError(HttpStatusCode.NotImplemented, "admin_disabled",
                "admin panel login is not configured (set ADMIN_PASSWORD_HASH)")
        val req = runCatching { call.receive<AdminLoginRequest>() }.getOrNull()
            ?: return@post call.respondError(HttpStatusCode.BadRequest, "bad_request", "expected {username,password}")
        val userOk = req.username.trim() == config.adminUsername
        // Always run bcrypt so timing does not reveal which part failed.
        val passOk = verifyPassword(req.password, hash)
        if (!userOk || !passOk) {
            audit(db, null, "admin_login_failed", call, config, detail = req.username.trim().take(60))
            return@post call.respondError(HttpStatusCode.Unauthorized, "invalid_credentials", "invalid admin username or password")
        }
        audit(db, null, "admin_login", call, config)
        call.respondText(buildJsonObject {
            put("adminToken", issueAdminToken(config.jwtSecret))
            put("tokenType", "Bearer"); put("expiresIn", 12 * 3600)
            put("username", config.adminUsername)
        }.toString(), ContentType.Application.Json)
    }

    get("/admin/overview") {
        if (!call.requireAdmin()) return@get
        val (requests, prompt, completion) = io { db.totalUsageSince(startOfUtcDayMs()) }
        val localModels = deps.discovery.models()
        call.respondText(buildJsonObject {
            put("zenEnabled", config.zenEnabled)
            put("users", io { db.countUsers() })
            putJsonObject("usageToday") {
                put("requests", requests); put("promptTokens", prompt)
                put("completionTokens", completion); put("totalTokens", prompt + completion)
            }
            putJsonObject("quotas") {
                put("requestsPerMinute", config.zenQuotaRequestsPerMinute)
                put("tokensPerDay", config.zenQuotaTokensPerDay)
            }
            put("providers", deps.pool.healthJson())
            put("demoOffline", deps.demoOffline)
            putJsonObject("local") {
                put("baseUrl", deps.ollamaBase)
                put("reachable", localModels.isNotEmpty())
                putJsonArray("models") { localModels.forEach { add(JsonPrimitive(it)) } }
                put("queueWaiting", deps.localQueue.waitingCount())
                put("inFlight", deps.localQueue.inFlight)
            }
        }.toString(), ContentType.Application.Json)
    }

    get("/admin/users") {
        if (!call.requireAdmin()) return@get
        val users = io { db.listUsers(500) }
        val usage = io { db.usageByUserSince(startOfUtcDayMs()) }
        call.respondText(buildJsonObject {
            putJsonArray("users") {
                users.forEach { u ->
                    val (reqToday, tokToday) = usage[u.id] ?: (0L to 0L)
                    add(buildJsonObject {
                        put("id", u.id); put("email", u.email)
                        u.name?.let { put("name", it) }
                        put("banned", u.banned); put("premium", u.premium)
                        put("role", if (u.email.lowercase() in config.adminEmails) "admin" else "user")
                        put("createdAt", u.createdAt)
                        put("requestsToday", reqToday); put("tokensToday", tokToday)
                        put("quotaTokensPerDay", config.zenQuotaTokensPerDay)
                    })
                }
            }
        }.toString(), ContentType.Application.Json)
    }

    post("/admin/users/{id}/ban") {
        if (!call.requireAdmin()) return@post
        val id = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid user id")
        val req = runCatching { call.receive<BanRequest>() }.getOrNull() ?: BanRequest()
        if (!io { db.setBanned(id, req.banned) })
            return@post call.respondError(HttpStatusCode.NotFound, "user_not_found", "user not found")
        if (req.banned) io { db.revokeAllRefreshTokens(id, reason = "banned") }
        audit(db, null, if (req.banned) "admin_ban" else "admin_unban", call, config, detail = id.toString())
        call.respond(OkResponse(ok = true))
    }

    post("/admin/users/{id}/premium") {
        if (!call.requireAdmin()) return@post
        val id = call.parameters["id"]?.toLongOrNull()
            ?: return@post call.respondError(HttpStatusCode.BadRequest, "validation_error", "invalid user id")
        val req = runCatching { call.receive<PremiumRequest>() }.getOrNull() ?: PremiumRequest()
        if (!io { db.setPremium(id, req.premium) })
            return@post call.respondError(HttpStatusCode.NotFound, "user_not_found", "user not found")
        audit(db, null, if (req.premium) "admin_premium_on" else "admin_premium_off", call, config, detail = id.toString())
        call.respondText(buildJsonObject {
            put("ok", true); put("id", id); put("premium", req.premium)
        }.toString(), ContentType.Application.Json)
    }
}
