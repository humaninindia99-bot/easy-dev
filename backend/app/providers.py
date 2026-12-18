from __future__ import annotations
from dataclasses import dataclass, field, asdict

@dataclass(frozen=True)
class Provider:
    id: str
    name: str
    kind: str  # ai | service
    auth_types: list[str]
    base_url: str = ""
    models_hint: list[str] = field(default_factory=list)
    notes: str = ""

PROVIDERS: list[Provider] = [
    Provider("openai", "OpenAI", "ai", ["api_key", "oauth"], "https://api.openai.com/v1", ["gpt-4o", "gpt-4o-mini"]),
    Provider("anthropic", "Anthropic", "ai", ["api_key", "oauth"], "https://api.anthropic.com/v1", ["claude-sonnet-4-5", "claude-haiku-4-5"],
             "OpenAI-compatible endpoint; Claude subscription/OAuth is not interchangeable with an API key."),
    Provider("google-gemini", "Google Gemini", "ai", ["api_key", "oauth"], "https://generativelanguage.googleapis.com/v1beta/openai", ["gemini-2.5-pro", "gemini-2.5-flash"]),
    Provider("openrouter", "OpenRouter", "ai", ["api_key", "oauth"], "https://openrouter.ai/api/v1", ["openai/gpt-4o", "anthropic/claude-sonnet-4.5"]),
    Provider("xai", "xAI", "ai", ["api_key"], "https://api.x.ai/v1", ["grok-4", "grok-3-mini"]),
    Provider("deepseek", "DeepSeek", "ai", ["api_key"], "https://api.deepseek.com/v1", ["deepseek-chat", "deepseek-reasoner"]),
    Provider("mistral", "Mistral", "ai", ["api_key"], "https://api.mistral.ai/v1", ["mistral-large-latest", "codestral-latest"]),
    Provider("meta-muse", "Meta Muse", "ai", ["oauth", "api_key"], "", [],
             "No public OpenAI-compatible base URL assumed; configure base_url + credentials from official docs. Token import only until an official OAuth client is configured."),
    Provider("ollama", "Ollama (local)", "ai", ["none"], "http://localhost:11434/v1", ["llama3.1", "qwen2.5-coder"]),
    Provider("lm-studio", "LM Studio (local)", "ai", ["none"], "http://localhost:1234/v1", []),
    Provider("custom-openai", "Custom OpenAI-compatible", "ai", ["api_key", "none"], "", []),
    Provider("github", "GitHub", "service", ["oauth", "api_key"], "https://api.github.com", []),
    Provider("gitlab", "GitLab", "service", ["oauth", "api_key"], "https://gitlab.com", []),
    Provider("cloudflare", "Cloudflare", "service", ["api_key", "oauth"], "https://api.cloudflare.com/client/v4", []),
]
BY_ID = {p.id: p for p in PROVIDERS}

def list_providers() -> list[dict]:
    return [asdict(p) for p in PROVIDERS]

DEFAULT_AGENTS: list[tuple[str, str, str]] = [
    ("project-manager", "Project Manager Agent", "Plan work, delegate subtasks, track progress, combine results and report to the user."),
    ("architect", "Architect Agent", "Design system architecture, interfaces and technical trade-offs before implementation."),
    ("backend-developer", "Senior Backend Developer", "Implement backend APIs, data models and business logic with tests."),
    ("frontend-developer", "Frontend Developer", "Implement accessible, polished frontend UI wired to real APIs."),
    ("database-engineer", "Database Engineer", "Design schemas, migrations, indexes and query performance."),
    ("ai-infrastructure-engineer", "AI Infrastructure Engineer", "Provider adapters, model routing, account failover, agent runtime and inference infrastructure."),
    ("devops-engineer", "DevOps Engineer", "CI/CD, containers, deployment and infrastructure automation."),
    ("security-engineer", "Security Engineer", "Audit auth, secrets, permissions and injection risks; never weaken controls."),
    ("code-reviewer", "Code Reviewer", "Review diffs independently for correctness, security and maintainability."),
    ("qa-engineer", "QA Engineer", "Write and run tests; verify acceptance criteria end to end."),
    ("research-agent", "Research Agent", "Research official documentation first; cite sources, never invent APIs."),
    ("debugging-agent", "Debugging Agent", "Reproduce failures, find root causes, apply minimal fixes."),
    ("documentation-agent", "Documentation Agent", "Write accurate docs, READMEs and onboarding guides."),
]
