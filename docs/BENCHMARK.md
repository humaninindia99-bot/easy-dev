# Local model benchmark — 2026-12-21, VPS (8 vCPU AMD EPYC, CPU-only, Ollama `--cpus=6 --memory=10g`)

Method: fixed prompt (592 chars, 147 prompt tokens for Qwen / 127 for moondream —
"explain how a hash map works…" ×4), `temperature=0`, `num_predict=128`, streamed
`/api/chat` after a 1-token warm-up load. TTFT = time to first content token.
`OLLAMA_MAX_LOADED_MODELS=1`, so switching models reloads (see warm-up column).

| Model | Size | Warm-up load | TTFT | Generation | Total (128 tok) |
|---|---|---|---|---|---|
| `qwen2.5:3b` (easydev-local) | 1.9 GB Q4_K_M | 5.5 s | 3.3 s | **12.0 tok/s** | 14.0 s |
| `qwen2.5-coder:7b` (easydev-local-code) | 4.7 GB Q4_K_M | 11.5 s | 7.1 s | **6.8 tok/s** | 25.9 s |
| `moondream:latest` (easydev-local-vision) | 1.7 GB Q4_0 | 3.1 s | 1.5 s | **20.9 tok/s** | 7.7 s |

All three are ≥ 4 tok/s, so all are kept. Notes:

- TTFT is dominated by CPU prompt processing of the ~150-token prompt;
  short prompts answer much faster, and streaming shows tokens as they come.
- Keep-warm timer holds `qwen2.5:3b` loaded; code/vision requests pay the
  model-swap load once, then `OLLAMA_KEEP_ALIVE=24h` keeps the last one resident.
- 1 concurrent generation (`OLLAMA_NUM_PARALLEL=1` + Zen local queue);
  extra requests queue (bounded) instead of slowing everyone down.
