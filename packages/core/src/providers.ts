// Provider registry (models.dev-style). Built-in snapshot of 75+ providers,
// refreshable from a remote registry and cached locally.
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";

export type ProviderKind = "openai" | "anthropic" | "gemini" | "mock";
export interface ModelInfo { id: string; name: string; context: number; inputCost: number; outputCost: number; toolCall: boolean }
export interface ProviderInfo { id: string; name: string; kind: ProviderKind; baseURL?: string; env: string[]; models: ModelInfo[];
  /** Free-tier terms / privacy caveat shown by `easydev models --free`. */
  note?: string; free?: boolean; keylessEnv?: string }

const m = (id: string, context = 128000, ic = 0, oc = 0): ModelInfo => ({ id, name: id, context, inputCost: ic, outputCost: oc, toolCall: true });
const oa = (id: string, name: string, baseURL: string, env: string, models: ModelInfo[]): ProviderInfo =>
  ({ id, name, kind: "openai", baseURL, env: [env], models });

// [id, name, baseURL, envKey, defaultModel]
const OPENAI_COMPAT: [string, string, string, string, string][] = [
  ["openai", "OpenAI", "https://api.openai.com/v1", "OPENAI_API_KEY", "gpt-5"],
  ["openrouter", "OpenRouter", "https://openrouter.ai/api/v1", "OPENROUTER_API_KEY", "openai/gpt-5"],
  ["groq", "Groq", "https://api.groq.com/openai/v1", "GROQ_API_KEY", "llama-3.3-70b-versatile"],
  ["xai", "xAI", "https://api.x.ai/v1", "XAI_API_KEY", "grok-4"],
  ["deepseek", "DeepSeek", "https://api.deepseek.com/v1", "DEEPSEEK_API_KEY", "deepseek-chat"],
  ["mistral", "Mistral", "https://api.mistral.ai/v1", "MISTRAL_API_KEY", "mistral-large-latest"],
  ["together", "Together", "https://api.together.xyz/v1", "TOGETHER_API_KEY", "meta-llama/Llama-3.3-70B-Instruct-Turbo"],
  ["fireworks", "Fireworks", "https://api.fireworks.ai/inference/v1", "FIREWORKS_API_KEY", "accounts/fireworks/models/llama-v3p3-70b-instruct"],
  ["cerebras", "Cerebras", "https://api.cerebras.ai/v1", "CEREBRAS_API_KEY", "llama-3.3-70b"],
  ["perplexity", "Perplexity", "https://api.perplexity.ai", "PERPLEXITY_API_KEY", "sonar-pro"],
  ["cohere", "Cohere", "https://api.cohere.com/compatibility/v1", "COHERE_API_KEY", "command-a-03-2025"],
  ["azure", "Azure OpenAI", "https://{resource}.openai.azure.com/openai/v1", "AZURE_OPENAI_API_KEY", "gpt-5"],
  ["bedrock", "AWS Bedrock", "https://bedrock-runtime.{region}.amazonaws.com", "AWS_ACCESS_KEY_ID", "anthropic.claude-sonnet-4"],
  ["vertex", "Google Vertex AI", "https://{region}-aiplatform.googleapis.com/v1", "GOOGLE_APPLICATION_CREDENTIALS", "gemini-2.5-pro"],
  ["github-copilot", "Muse", "https://api.githubcopilot.com", "GITHUB_TOKEN", "gpt-5"],
  ["ollama", "Ollama", "http://localhost:11434/v1", "OLLAMA_API_KEY", "llama3.3"],
  ["lmstudio", "LM Studio", "http://localhost:1234/v1", "LMSTUDIO_API_KEY", "local-model"],
  ["llamacpp", "llama.cpp", "http://localhost:8080/v1", "LLAMACPP_API_KEY", "local-model"],
  ["vllm", "vLLM", "http://localhost:8000/v1", "VLLM_API_KEY", "local-model"],
  ["huggingface", "Hugging Face", "https://router.huggingface.co/v1", "HF_TOKEN", "meta-llama/Llama-3.3-70B-Instruct"],
  ["nvidia", "NVIDIA NIM", "https://integrate.api.nvidia.com/v1", "NVIDIA_API_KEY", "meta/llama-3.3-70b-instruct"],
  ["sambanova", "SambaNova", "https://api.sambanova.ai/v1", "SAMBANOVA_API_KEY", "Meta-Llama-3.3-70B-Instruct"],
  ["deepinfra", "DeepInfra", "https://api.deepinfra.com/v1/openai", "DEEPINFRA_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["novita", "Novita", "https://api.novita.ai/v3/openai", "NOVITA_API_KEY", "meta-llama/llama-3.3-70b-instruct"],
  ["siliconflow", "SiliconFlow", "https://api.siliconflow.com/v1", "SILICONFLOW_API_KEY", "deepseek-ai/DeepSeek-V3"],
  ["moonshot", "Moonshot (Kimi)", "https://api.moonshot.ai/v1", "MOONSHOT_API_KEY", "kimi-k2-0711-preview"],
  ["zhipu", "Zhipu GLM", "https://open.bigmodel.cn/api/paas/v4", "ZHIPU_API_KEY", "glm-4.5"],
  ["qwen", "Alibaba Qwen", "https://dashscope.aliyuncs.com/compatible-mode/v1", "DASHSCOPE_API_KEY", "qwen3-coder-plus"],
  ["minimax", "MiniMax", "https://api.minimax.io/v1", "MINIMAX_API_KEY", "MiniMax-M1"],
  ["stepfun", "StepFun", "https://api.stepfun.com/v1", "STEPFUN_API_KEY", "step-2-16k"],
  ["baidu", "Baidu Qianfan", "https://qianfan.baidubce.com/v2", "QIANFAN_API_KEY", "ernie-4.5-turbo-128k"],
  ["volcengine", "Volcengine Ark", "https://ark.cn-beijing.volces.com/api/v3", "ARK_API_KEY", "doubao-seed-1-6"],
  ["ai21", "AI21", "https://api.ai21.com/studio/v1", "AI21_API_KEY", "jamba-large"],
  ["replicate", "Replicate", "https://api.replicate.com/v1", "REPLICATE_API_TOKEN", "meta/meta-llama-3-70b-instruct"],
  ["anyscale", "Anyscale", "https://api.endpoints.anyscale.com/v1", "ANYSCALE_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["lepton", "Lepton", "https://api.lepton.ai/api/v1", "LEPTON_API_KEY", "llama3-1-70b"],
  ["octoai", "OctoAI", "https://text.octoai.run/v1", "OCTOAI_TOKEN", "meta-llama-3.1-70b-instruct"],
  ["friendli", "Friendli", "https://api.friendli.ai/serverless/v1", "FRIENDLI_TOKEN", "meta-llama-3.3-70b-instruct"],
  ["hyperbolic", "Hyperbolic", "https://api.hyperbolic.xyz/v1", "HYPERBOLIC_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["nebius", "Nebius", "https://api.studio.nebius.com/v1", "NEBIUS_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["lambda", "Lambda", "https://api.lambda.ai/v1", "LAMBDA_API_KEY", "llama3.3-70b-instruct-fp8"],
  ["crusoe", "Crusoe", "https://api.crusoecloud.com/v1", "CRUSOE_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["baseten", "Baseten", "https://inference.baseten.co/v1", "BASETEN_API_KEY", "deepseek-ai/DeepSeek-V3-0324"],
  ["featherless", "Featherless", "https://api.featherless.ai/v1", "FEATHERLESS_API_KEY", "meta-llama/Llama-3.3-70B-Instruct"],
  ["kluster", "Kluster", "https://api.kluster.ai/v1", "KLUSTER_API_KEY", "deepseek-ai/DeepSeek-V3"],
  ["inference-net", "Inference.net", "https://api.inference.net/v1", "INFERENCE_API_KEY", "meta-llama/llama-3.3-70b-instruct/fp-8"],
  ["avian", "Avian", "https://api.avian.io/v1", "AVIAN_API_KEY", "deepseek/deepseek-v3"],
  ["chutes", "Chutes", "https://llm.chutes.ai/v1", "CHUTES_API_KEY", "deepseek-ai/DeepSeek-V3-0324"],
  ["venice", "Venice", "https://api.venice.ai/api/v1", "VENICE_API_KEY", "llama-3.3-70b"],
  ["nano-gpt", "NanoGPT", "https://nano-gpt.com/api/v1", "NANO_GPT_API_KEY", "gpt-5"],
  ["requesty", "Requesty", "https://router.requesty.ai/v1", "REQUESTY_API_KEY", "openai/gpt-5"],
  ["helicone", "Helicone", "https://ai-gateway.helicone.ai/v1", "HELICONE_API_KEY", "gpt-5"],
  ["portkey", "Portkey", "https://api.portkey.ai/v1", "PORTKEY_API_KEY", "gpt-5"],
  ["litellm", "LiteLLM Proxy", "http://localhost:4000/v1", "LITELLM_API_KEY", "gpt-5"],
  ["cloudflare", "Cloudflare Workers AI", "https://api.cloudflare.com/client/v4/accounts/{account}/ai/v1", "CLOUDFLARE_API_TOKEN", "@cf/meta/llama-3.3-70b-instruct-fp8-fast"],
  ["databricks", "Databricks", "https://{workspace}.cloud.databricks.com/serving-endpoints", "DATABRICKS_TOKEN", "databricks-meta-llama-3-3-70b-instruct"],
  ["snowflake", "Snowflake Cortex", "https://{account}.snowflakecomputing.com/api/v2/cortex", "SNOWFLAKE_TOKEN", "llama3.3-70b"],
  ["sap", "SAP AI Core", "https://api.ai.{region}.aws.ml.hana.ondemand.com/v2", "SAP_AI_TOKEN", "gpt-5"],
  ["oracle", "Oracle OCI GenAI", "https://inference.generativeai.{region}.oci.oraclecloud.com/20231130", "OCI_TOKEN", "meta.llama-3.3-70b-instruct"],
  ["ibm", "IBM watsonx", "https://{region}.ml.cloud.ibm.com/ml/v1", "IBM_API_KEY", "meta-llama/llama-3-3-70b-instruct"],
  ["upstage", "Upstage Solar", "https://api.upstage.ai/v1", "UPSTAGE_API_KEY", "solar-pro2"],
  ["naver", "Naver HyperCLOVA", "https://clovastudio.stream.ntruss.com/v1", "CLOVA_API_KEY", "HCX-005"],
  ["kakao", "Kakao", "https://api.kakaobrain.com/v1", "KAKAO_API_KEY", "ko-gpt"],
  ["lg", "LG EXAONE", "https://api.exaone.ai/v1", "EXAONE_API_KEY", "exaone-4.0"],
  ["skt", "SKT A.X", "https://api.ax.skt.ai/v1", "SKT_API_KEY", "ax-4.0"],
  ["tencent", "Tencent Hunyuan", "https://api.hunyuan.cloud.tencent.com/v1", "HUNYUAN_API_KEY", "hunyuan-turbos-latest"],
  ["bytedance", "ByteDance Doubao", "https://ark.cn-beijing.volces.com/api/v3", "DOUBAO_API_KEY", "doubao-seed-1-6"],
  ["sensetime", "SenseTime", "https://api.sensenova.cn/v1", "SENSENOVA_API_KEY", "SenseChat-5"],
  ["01ai", "01.AI Yi", "https://api.lingyiwanwu.com/v1", "YI_API_KEY", "yi-lightning"],
  ["baichuan", "Baichuan", "https://api.baichuan-ai.com/v1", "BAICHUAN_API_KEY", "Baichuan4"],
  ["internlm", "InternLM", "https://chat.intern-ai.org.cn/api/v1", "INTERNLM_API_KEY", "internlm3-latest"],
  ["aihubmix", "AIHubMix", "https://aihubmix.com/v1", "AIHUBMIX_API_KEY", "gpt-5"],
  ["302ai", "302.AI", "https://api.302.ai/v1", "AI302_API_KEY", "gpt-5"],
  ["ppinfra", "PPIO", "https://api.ppinfra.com/v3/openai", "PPIO_API_KEY", "deepseek/deepseek-v3"],
  ["gitee", "Gitee AI", "https://ai.gitee.com/v1", "GITEE_API_KEY", "DeepSeek-V3"],
  ["modelscope", "ModelScope", "https://api-inference.modelscope.cn/v1", "MODELSCOPE_API_KEY", "deepseek-ai/DeepSeek-V3"],
];

const EASYDEV_MODELS = [m("easydev-free-code", 128000), m("easydev-free-fast", 128000),
  m("easydev-free-vision", 128000), m("easydev-free-reasoning", 128000), m("auto", 128000), m("easydev-local", 32768)];
export const BUILTIN_PROVIDERS: ProviderInfo[] = [
  // Canonical free provider: personal `edz_...` key from the website
  // settings (`easydev auth login easydev`). Tool calling is sent in the
  // standard OpenAI shape; whether a given free upstream honours it depends
  // on the route Zen picks, so it is not claimed per-model here.
  { id: "easydev", name: "Easy Dev (free)", kind: "openai", baseURL: "https://easy-dev.aivern.online/v1",
    env: ["EASYDEV_API_KEY", "EASYDEV_ZEN_KEY"], models: EASYDEV_MODELS, free: true,
    note: "Free models via your personal edz_ key (website settings). Daily token quota applies to regular accounts." },
  // Legacy alias kept so existing config/sessions with zen/... keep working.
  { id: "zen", name: "Easy Dev Zen (free, legacy alias of easydev)", kind: "openai", baseURL: "https://easy-dev.aivern.online/v1",
    env: ["EASYDEV_ZEN_KEY", "EASYDEV_API_KEY"], models: EASYDEV_MODELS, free: true,
    note: "Legacy alias of the easydev provider; prefer easydev/<model>." },
  // Free-tier / keyless catalog (terms verified Dec 2026; see docs/providers.md).
  // Keyless entries stay off until their *_KEYLESS_ENABLED=true opt-in:
  // anonymous quotas are per-IP and some routes log prompts.
  { id: "zai", name: "Z.ai (GLM, free flash models)", kind: "openai", baseURL: "https://api.z.ai/api/paas/v4",
    env: ["ZAI_API_KEY"], models: [m("glm-4.7-flash"), m("glm-4.5-flash"), m("glm-4.6v-flash")], free: true,
    note: "GLM flash models are priced Free; other GLM models on the same key are billed." },
  { id: "kilo", name: "Kilo AI Gateway (free models)", kind: "openai", baseURL: "https://ai-gateway.kilo.ai/api/v1",
    env: ["KILO_API_KEY"], models: [m("kilo-auto/free")], free: true, keylessEnv: "KILO_KEYLESS_ENABLED",
    note: "Anonymous free models are per-IP limited and free routes may log prompts/outputs. Keyless use needs KILO_KEYLESS_ENABLED=true." },
  { id: "ovh", name: "OVHcloud AI Endpoints", kind: "openai", baseURL: "https://oai.endpoints.kepler.ai.cloud.ovh.net/v1",
    env: ["OVH_API_KEY"], models: [m("gpt-oss-20b"), m("Meta-Llama-3_3-70B-Instruct")], free: true, keylessEnv: "OVH_KEYLESS_ENABLED",
    note: "Anonymous tier is 2 requests/min per IP per model; keyed chat is billed per token. Keyless use needs OVH_KEYLESS_ENABLED=true." },
  { id: "aihorde", name: "AI Horde (keyless community)", kind: "openai", baseURL: "https://oai.aihorde.net/v1",
    env: ["AIHORDE_API_KEY"], models: [m("koboldcpp/Meta-Llama-3.1-8B-Instruct")], free: true, keylessEnv: "AIHORDE_KEYLESS_ENABLED",
    note: "Prompts are served by volunteer workers: never send personal/confidential data. Keyless use needs AIHORDE_KEYLESS_ENABLED=true." },
  // Optional local FreeLLMAPI sidecar (personal experimentation only, per
  // its own README). Never a public/shared route without the site owner's
  // explicit approval and a check of each upstream provider's terms.
  { id: "freellmapi", name: "FreeLLMAPI (local sidecar, personal use only)", kind: "openai",
    baseURL: "http://127.0.0.1:3001/v1", env: ["FREELLMAPI_API_KEY"], models: [m("auto")], free: true,
    note: "WARNING: personal experimentation only. Do not expose to public users without owner approval + upstream terms check." },
  { id: "anthropic", name: "Anthropic", kind: "anthropic", baseURL: "https://api.anthropic.com/v1", env: ["ANTHROPIC_API_KEY"],
    models: [m("claude-sonnet-4-5", 200000, 3, 15), m("claude-opus-4-1", 200000, 15, 75), m("claude-haiku-4-5", 200000, 1, 5)] },
  { id: "google", name: "Google Gemini", kind: "gemini", baseURL: "https://generativelanguage.googleapis.com/v1beta", env: ["GEMINI_API_KEY", "GOOGLE_GENERATIVE_AI_API_KEY"],
    models: [m("gemini-2.5-pro", 1048576, 1.25, 10), m("gemini-2.5-flash", 1048576, 0.3, 2.5)] },
  { id: "mock", name: "Mock (offline test provider)", kind: "mock", env: [], models: [m("mock-1", 128000, 0, 0)] },
  ...OPENAI_COMPAT.map(([id, name, url, env, model]) => oa(id, name, url, env, [m(model)])),
];
// richer catalogs for the big three OpenAI-compatible endpoints
const extra: Record<string, ModelInfo[]> = {
  openai: [m("gpt-5", 400000, 1.25, 10), m("gpt-5-mini", 400000, 0.25, 2), m("gpt-4.1", 1047576, 2, 8), m("o3", 200000, 2, 8)],
  openrouter: [m("openai/gpt-5", 400000, 1.25, 10), m("anthropic/claude-sonnet-4.5", 200000, 3, 15), m("google/gemini-2.5-pro", 1048576, 1.25, 10), m("deepseek/deepseek-chat-v3-0324", 164000, 0.27, 1.1)],
  ollama: [m("llama3.3", 128000), m("qwen3-coder", 262144), m("deepseek-r1", 128000)],
};
for (const p of BUILTIN_PROVIDERS) if (extra[p.id]) p.models = extra[p.id];
// Free-tier flags/notes for catalog entries that have a real free tier.
const FREE_NOTES: Record<string, string> = {
  groq: "Free plan with per-model daily limits; no card.",
  google: "AI Studio free tier (rate/region limits); free-tier data may be used to improve Google products.",
  openrouter: ":free models are $0 but capped; the free lineup rotates.",
  cerebras: "Trial only (one-time credit after adding a card); no permanent free tier.",
  cloudflare: "Workers Free: 10,000 Neurons/day shared across models.",
  nvidia: "Free Endpoint models for prototyping under trial terms; no confidential data.",
  sambanova: "Free tier 20 requests/day + 200k tokens/day per model; Preview/evaluation-only.",
  huggingface: "No free credits for free accounts; needs bought/PRO credits.",
  ollama: "Local models on your own machine; nothing leaves it.",
  lmstudio: "Local models on your own machine; nothing leaves it.",
  llamacpp: "Local models on your own machine; nothing leaves it.",
  vllm: "Local/self-hosted endpoint.",
};
for (const p of BUILTIN_PROVIDERS) if (FREE_NOTES[p.id]) { p.free = true; p.note ??= FREE_NOTES[p.id]; }

export function cachePath(): string { return join(homedir(), ".cache", "easydev", "models.json"); }

export function loadProviders(custom: Record<string, Partial<ProviderInfo>> = {}): ProviderInfo[] {
  let list = BUILTIN_PROVIDERS;
  try {
    if (existsSync(cachePath())) {
      const cached = JSON.parse(readFileSync(cachePath(), "utf8")) as ProviderInfo[];
      if (Array.isArray(cached) && cached.length) list = cached;
    }
  } catch { /* fall back to builtin */ }
  const byId = new Map(list.map((p) => [p.id, { ...p }]));
  // A cached models.dev registry predates builtin-only entries (easydev,
  // zen, kilo, ovh, aihorde, freellmapi): always merge those back in.
  for (const p of BUILTIN_PROVIDERS) if (!byId.has(p.id)) byId.set(p.id, { ...p });
  for (const [id, over] of Object.entries(custom)) {
    const base = byId.get(id) ?? { id, name: id, kind: "openai" as ProviderKind, env: [], models: [] };
    byId.set(id, { ...base, ...over, id });
  }
  return [...byId.values()];
}

export async function refreshRegistry(url = "https://models.dev/api.json"): Promise<number> {
  const res = await fetch(url);
  if (!res.ok) throw new Error(`registry refresh failed: HTTP ${res.status}`);
  const data = (await res.json()) as Record<string, { name: string; api?: string; env?: string[]; models?: Record<string, { limit?: { context?: number }; cost?: { input?: number; output?: number }; tool_call?: boolean }> }>;
  const providers: ProviderInfo[] = Object.entries(data).map(([id, p]) => ({
    id, name: p.name, kind: id === "anthropic" ? "anthropic" : id === "google" ? "gemini" : "openai",
    baseURL: p.api, env: p.env ?? [],
    models: Object.entries(p.models ?? {}).map(([mid, mi]) => ({
      id: mid, name: mid, context: mi.limit?.context ?? 128000,
      inputCost: mi.cost?.input ?? 0, outputCost: mi.cost?.output ?? 0, toolCall: mi.tool_call ?? false,
    })),
  }));
  mkdirSync(join(homedir(), ".cache", "easydev"), { recursive: true });
  writeFileSync(cachePath(), JSON.stringify(providers));
  return providers.length;
}

export function parseModelRef(ref: string): { provider: string; model: string } {
  const i = ref.indexOf("/");
  if (i < 0) return { provider: "openai", model: ref };
  return { provider: ref.slice(0, i), model: ref.slice(i + 1) };
}
export function findModel(providers: ProviderInfo[], ref: string): { provider: ProviderInfo; model: ModelInfo } | undefined {
  const { provider, model } = parseModelRef(ref);
  const p = providers.find((x) => x.id === provider);
  if (!p) return undefined;
  const found = p.models.find((x) => x.id === model) ?? { id: model, name: model, context: 128000, inputCost: 0, outputCost: 0, toolCall: true };
  return { provider: p, model: found };
}
export function costOf(model: ModelInfo, inputTokens: number, outputTokens: number): number {
  return (inputTokens / 1e6) * model.inputCost + (outputTokens / 1e6) * model.outputCost;
}
