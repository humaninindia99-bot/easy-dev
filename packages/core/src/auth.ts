import { chmodSync, existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { dataDir } from "./config.ts";
import type { ProviderInfo } from "./providers.ts";

export interface Credential { type: "api" | "oauth"; key?: string; access?: string; refresh?: string; expires?: number }
export function authPath(): string { return join(dataDir(), "auth.json"); }
export function loadAuth(): Record<string, Credential> {
  try { return existsSync(authPath()) ? JSON.parse(readFileSync(authPath(), "utf8")) : {}; } catch { return {}; }
}
export function saveAuth(auth: Record<string, Credential>): void {
  mkdirSync(dataDir(), { recursive: true });
  writeFileSync(authPath(), JSON.stringify(auth, null, 2));
  chmodSync(authPath(), 0o600);
}
export function setCredential(provider: string, cred: Credential): void { const a = loadAuth(); a[provider] = cred; saveAuth(a); }
export function removeCredential(provider: string): boolean { const a = loadAuth(); if (!a[provider]) return false; delete a[provider]; saveAuth(a); return true; }
/** Resolve API key: config override > auth.json > env vars. Local providers need none. */
export function resolveKey(provider: ProviderInfo, configKey?: string): string | undefined {
  if (configKey) return configKey;
  const cred = loadAuth()[provider.id];
  if (cred?.key) return cred.key;
  if (cred?.access && (!cred.expires || cred.expires > Date.now())) return cred.access;
  for (const env of provider.env) if (process.env[env]) return process.env[env];
  // Keyless anonymous tiers are opt-in only (per-IP quota, some routes log
  // prompts): without *_KEYLESS_ENABLED=true there is no credential.
  if (provider.keylessEnv && ["true", "1", "yes"].includes((process.env[provider.keylessEnv] ?? "").trim().toLowerCase()))
    return "keyless";
  if (["ollama", "lmstudio", "llamacpp", "vllm", "mock"].includes(provider.id)) return "local";
  return undefined;
}
export function redact(text: string): string {
  return text
    .replace(/(edz_[A-Za-z0-9_-]{8,})/g, "edz_***")
    .replace(/(sk-[A-Za-z0-9_-]{8,})/g, "sk-***")
    .replace(/(Bearer\s+)[A-Za-z0-9._-]+/gi, "$1***")
    .replace(/((?:api[_-]?key|token|secret|password)["']?\s*[:=]\s*["'])[^"']+/gi, "$1***");
}
