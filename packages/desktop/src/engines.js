'use strict';
/**
 * Local agent-engine bridge for the desktop app (unified chat).
 *
 * The web UI (https://easy-dev.aivern.online/#/chat) can ask the desktop
 * shell, by @mention in the one chat, to run a *locally installed*
 * coding-agent CLI — Claude Code, Codex,
 * Grok, OpenCode, Easy Dev — or one custom binary the user picked through a
 * native file dialog. Safety rules:
 *
 *  - Allowlist only: known engine ids, or the single user-picked custom
 *    binary stored in userData. The renderer can never supply a path.
 *  - No shell: spawn() with an argv array, shell:false everywhere. The one
 *    exception is Windows .cmd/.bat shims, which cannot be spawned directly;
 *    those go through a fixed `cmd.exe /d /s /c` wrapper with every argument
 *    double-quoted and prompts containing `"` `%` CR LF rejected outright.
 *  - Approval is enforced by the main process (native Run/Cancel dialog
 *    in main.js) before runEngine is reached, so a renderer can never
 *    execute a local engine without the user confirming that exact run.
 *    This module only executes what it is handed, after validating
 *    shape and limits.
 *  - Bounded: prompt length cap, timeout (default 180s, max 600s), stdout /
 *    stderr caps, max 2 concurrent runs, process-tree kill on timeout.
 *  - cwd is the user-picked workspace folder, else userData/workspace.
 *    A renderer-supplied cwd is ignored.
 */
const { spawn } = require('child_process');
const fs = require('fs');
const path = require('path');

const MAX_PROMPT_CHARS = 20000;
const MAX_OUTPUT_BYTES = 256 * 1024;
const DEFAULT_TIMEOUT_MS = 180000;
const MIN_TIMEOUT_MS = 5000;
const MAX_TIMEOUT_MS = 600000;
const VERSION_TIMEOUT_MS = 5000;
const MAX_CONCURRENT = 2;
const MODEL_RE = /^[A-Za-z0-9][A-Za-z0-9._\-/:]{0,119}$/;

/**
 * Known engines. `names` are looked up on PATH (where/which, no shell).
 * `args(prompt, model)` builds the headless/print-mode argv; the prompt is
 * always exactly one argv element.
 */
const KNOWN_ENGINES = {
  claude: {
    label: 'Claude Code',
    names: ['claude'],
    args: (prompt, model) => [...(model ? ['--model', model] : []), '-p', prompt],
  },
  codex: {
    label: 'Codex',
    names: ['codex'],
    args: (prompt, model) => ['exec', ...(model ? ['--model', model] : []), prompt],
  },
  grok: {
    label: 'Grok',
    names: ['grok'],
    // Grok CLI headless prompt flag; no documented --model in print mode,
    // so a requested model is intentionally not forwarded.
    args: (prompt) => ['-p', prompt],
  },
  opencode: {
    label: 'OpenCode',
    names: ['opencode'],
    args: (prompt, model) => ['run', ...(model ? ['--model', model] : []), prompt],
  },
  easydev: {
    label: 'Easy Dev',
    names: ['easydev', 'ed'],
    args: (prompt, model) => ['run', ...(model ? ['--model', model] : []), prompt],
  },
};

function isWindowsBatch(file) {
  return process.platform === 'win32' && /\.(cmd|bat)$/i.test(file);
}

/** Quote one argv element for the cmd.exe wrapper. Caller rejects `"`/`%`. */
function quoteCmdArg(arg) {
  return '"' + String(arg).replace(/(\\+)$/, '$1$1') + '"';
}

/**
 * Spawn spec for `file args...` without a shell. Windows .cmd/.bat shims
 * (npm-installed CLIs) cannot be exec'd directly, so they run via a fixed
 * cmd.exe wrapper with verbatim, fully-quoted arguments.
 * Returns { error } when an argument is unsafe for that wrapper.
 */
function spawnSpec(file, args) {
  if (!isWindowsBatch(file)) return { file, args, options: {} };
  for (const arg of [file, ...args]) {
    if (/["%\r\n]/.test(String(arg))) {
      return {
        error:
          'This engine is a Windows .cmd shim and the prompt contains a ' +
          'character (" % or newline) that cannot be passed safely. ' +
          'Remove it or install the native .exe build of the CLI.',
      };
    }
  }
  const inner = [file, ...args].map(quoteCmdArg).join(' ');
  return {
    file: process.env.ComSpec || 'cmd.exe',
    args: ['/d', '/s', '/c', '"' + inner + '"'],
    options: { windowsVerbatimArguments: true },
  };
}

function killTree(proc) {
  if (!proc || proc.exitCode !== null || !proc.pid) return;
  if (process.platform === 'win32') {
    try {
      spawn('taskkill.exe', ['/pid', String(proc.pid), '/T', '/F'], {
        shell: false,
        windowsHide: true,
        stdio: 'ignore',
      });
    } catch (_) {
      try { proc.kill(); } catch (_) { /* already gone */ }
    }
    return;
  }
  try { process.kill(-proc.pid, 'SIGTERM'); } catch (_) {
    try { proc.kill('SIGTERM'); } catch (_) { /* already gone */ }
  }
  setTimeout(() => {
    try { process.kill(-proc.pid, 'SIGKILL'); } catch (_) { /* gone */ }
  }, 3000).unref();
}

/** Run a short command, collecting capped output. Never uses a shell. */
function runCapped(file, args, { cwd, timeoutMs, capBytes }) {
  return new Promise((resolve) => {
    const spec = spawnSpec(file, args);
    if (spec.error) {
      resolve({ ok: false, error: spec.error, stdout: '', stderr: '', exitCode: null });
      return;
    }
    let proc;
    try {
      proc = spawn(spec.file, spec.args, {
        shell: false,
        cwd,
        windowsHide: true,
        detached: process.platform !== 'win32',
        stdio: ['ignore', 'pipe', 'pipe'],
        env: { ...process.env, NO_COLOR: '1', TERM: 'dumb' },
        ...spec.options,
      });
    } catch (e) {
      resolve({ ok: false, error: String(e && e.message || e), stdout: '', stderr: '', exitCode: null });
      return;
    }
    const started = Date.now();
    let stdout = Buffer.alloc(0);
    let stderr = Buffer.alloc(0);
    let truncated = false;
    let timedOut = false;
    let settled = false;
    const timer = setTimeout(() => {
      timedOut = true;
      killTree(proc);
    }, timeoutMs);
    const onData = (which) => (chunk) => {
      if (which === 'out') stdout = Buffer.concat([stdout, chunk]);
      else stderr = Buffer.concat([stderr, chunk]);
      if (stdout.length > capBytes || stderr.length > capBytes) {
        truncated = true;
        stdout = stdout.subarray(0, capBytes);
        stderr = stderr.subarray(0, capBytes);
        killTree(proc);
      }
    };
    proc.stdout.on('data', onData('out'));
    proc.stderr.on('data', onData('err'));
    proc.on('error', (e) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      resolve({
        ok: false,
        error: String(e && e.message || e),
        stdout: stdout.toString('utf8'),
        stderr: stderr.toString('utf8'),
        exitCode: null,
        truncated,
        timedOut,
        durationMs: Date.now() - started,
      });
    });
    proc.on('close', (code, signal) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      resolve({
        ok: code === 0 && !timedOut,
        exitCode: code,
        signal: signal || null,
        stdout: stdout.toString('utf8'),
        stderr: stderr.toString('utf8'),
        truncated,
        timedOut,
        durationMs: Date.now() - started,
      });
    });
  });
}

/** Resolve a command name on PATH via where.exe / which — no shell. */
async function resolveOnPath(name) {
  const finder = process.platform === 'win32' ? 'where.exe' : 'which';
  const res = await runCapped(finder, [name], {
    cwd: undefined,
    timeoutMs: VERSION_TIMEOUT_MS,
    capBytes: 8192,
  });
  if (!res.stdout) return null;
  const lines = res.stdout.split(/\r?\n/).map((l) => l.trim()).filter(Boolean);
  // Prefer a real executable over an extensionless shim on Windows.
  const ranked = lines.slice().sort((a, b) => score(b) - score(a));
  for (const candidate of ranked) {
    try {
      if (fs.statSync(candidate).isFile()) return candidate;
    } catch (_) { /* keep looking */ }
  }
  return null;
  function score(p) {
    if (/\.exe$/i.test(p)) return 3;
    if (/\.(cmd|bat)$/i.test(p)) return 2;
    return 1;
  }
}

function createEngineBridge({ userDataDir }) {
  const settingsFile = path.join(userDataDir, 'easydev-desktop.json');
  const defaultWorkspace = path.join(userDataDir, 'workspace');
  let running = 0;
  let detectCache = null; // { at, engines }

  function readSettings() {
    try {
      const parsed = JSON.parse(fs.readFileSync(settingsFile, 'utf8'));
      return parsed && typeof parsed === 'object' ? parsed : {};
    } catch (_) {
      return {};
    }
  }

  function writeSettings(patch) {
    const next = { ...readSettings(), ...patch };
    fs.mkdirSync(userDataDir, { recursive: true });
    fs.writeFileSync(settingsFile, JSON.stringify(next, null, 2));
    detectCache = null;
    return next;
  }

  function workspaceDir() {
    const chosen = readSettings().workspace;
    if (typeof chosen === 'string' && chosen) {
      try {
        if (fs.statSync(chosen).isDirectory()) return chosen;
      } catch (_) { /* fall through to default */ }
    }
    fs.mkdirSync(defaultWorkspace, { recursive: true });
    return defaultWorkspace;
  }

  async function detectOne(id, def) {
    for (const name of def.names) {
      const resolved = await resolveOnPath(name);
      if (!resolved) continue;
      const version = await runCapped(resolved, ['--version'], {
        cwd: undefined,
        timeoutMs: VERSION_TIMEOUT_MS,
        capBytes: 4096,
      });
      const versionText = (version.stdout || version.stderr || '')
        .split(/\r?\n/)[0].trim().slice(0, 120);
      return {
        id,
        label: def.label,
        available: true,
        command: name,
        path: resolved,
        version: versionText,
      };
    }
    return { id, label: def.label, available: false, command: def.names[0], path: null, version: '' };
  }

  async function detectEngines(force) {
    if (!force && detectCache && Date.now() - detectCache.at < 30000) {
      return detectCache.result;
    }
    const engines = [];
    for (const [id, def] of Object.entries(KNOWN_ENGINES)) {
      engines.push(await detectOne(id, def));
    }
    const custom = readSettings().customEngine;
    if (custom && typeof custom.path === 'string' && custom.path) {
      let available = false;
      try { available = fs.statSync(custom.path).isFile(); } catch (_) { /* missing */ }
      engines.push({
        id: 'custom',
        label: custom.name || path.basename(custom.path),
        available,
        command: path.basename(custom.path),
        path: custom.path,
        version: '',
        custom: true,
      });
    }
    const result = {
      engines,
      workspace: workspaceDir(),
      platform: process.platform,
    };
    detectCache = { at: Date.now(), result };
    return result;
  }

  /**
   * Run one prompt on an allowlisted engine. The caller (main.js) has
   * already shown the native approval dialog for this exact run.
   * payload: { engineId, prompt, model?, timeoutMs? }
   */
  async function runEngine(payload) {
    const engineId = payload && typeof payload.engineId === 'string' ? payload.engineId : '';
    const prompt = payload && typeof payload.prompt === 'string' ? payload.prompt : '';
    const model = payload && typeof payload.model === 'string' && payload.model
      ? payload.model : null;
    if (!prompt.trim()) return { ok: false, error: 'Empty prompt.' };
    if (prompt.length > MAX_PROMPT_CHARS) {
      return { ok: false, error: `Prompt too long (max ${MAX_PROMPT_CHARS} characters).` };
    }
    if (model && !MODEL_RE.test(model)) return { ok: false, error: 'Invalid model name.' };
    let timeoutMs = Number(payload && payload.timeoutMs) || DEFAULT_TIMEOUT_MS;
    timeoutMs = Math.min(MAX_TIMEOUT_MS, Math.max(MIN_TIMEOUT_MS, timeoutMs));
    if (running >= MAX_CONCURRENT) {
      return { ok: false, error: 'Another local engine run is already in progress.' };
    }

    let file;
    let args;
    let label;
    if (engineId === 'custom') {
      const custom = readSettings().customEngine;
      if (!custom || typeof custom.path !== 'string' || !custom.path) {
        return { ok: false, error: 'No custom engine binary chosen yet (Engines menu → Choose Custom Engine Binary).' };
      }
      try {
        if (!fs.statSync(custom.path).isFile()) throw new Error('not a file');
      } catch (_) {
        return { ok: false, error: 'Custom engine binary no longer exists: ' + custom.path };
      }
      file = custom.path;
      label = custom.name || path.basename(custom.path);
      // Custom binaries get the prompt as their single argument — the
      // renderer cannot add flags.
      args = [prompt];
    } else if (Object.prototype.hasOwnProperty.call(KNOWN_ENGINES, engineId)) {
      const def = KNOWN_ENGINES[engineId];
      label = def.label;
      file = null;
      for (const name of def.names) {
        file = await resolveOnPath(name);
        if (file) break;
      }
      if (!file) {
        return { ok: false, error: `${def.label} is not installed or not on PATH.` };
      }
      args = def.args(prompt, model);
    } else {
      return { ok: false, error: 'Unknown engine: ' + engineId };
    }

    const cwd = workspaceDir();
    running += 1;
    try {
      const res = await runCapped(file, args, {
        cwd,
        timeoutMs,
        capBytes: MAX_OUTPUT_BYTES,
      });
      return {
        ...res,
        engineId,
        label,
        command: path.basename(file),
        cwd,
        error: res.error || (res.timedOut
          ? `Timed out after ${Math.round(timeoutMs / 1000)}s.`
          : undefined),
      };
    } finally {
      running -= 1;
    }
  }

  /** Store a user-picked custom binary (from the native dialog in main). */
  function setCustomBinary(filePath) {
    if (!filePath || typeof filePath !== 'string') return { ok: false, error: 'No file chosen.' };
    try {
      if (!fs.statSync(filePath).isFile()) return { ok: false, error: 'Not a file: ' + filePath };
    } catch (_) {
      return { ok: false, error: 'File does not exist: ' + filePath };
    }
    writeSettings({
      customEngine: { name: path.basename(filePath), path: filePath },
    });
    return { ok: true, customEngine: readSettings().customEngine };
  }

  /** Store a user-picked workspace folder (from the native dialog in main). */
  function setWorkspace(dir) {
    if (!dir || typeof dir !== 'string') return { ok: false, error: 'No folder chosen.' };
    try {
      if (!fs.statSync(dir).isDirectory()) return { ok: false, error: 'Not a folder: ' + dir };
    } catch (_) {
      return { ok: false, error: 'Folder does not exist: ' + dir };
    }
    writeSettings({ workspace: dir });
    return { ok: true, workspace: dir };
  }

  return { detectEngines, runEngine, setCustomBinary, setWorkspace, workspaceDir };
}

module.exports = {
  createEngineBridge,
  KNOWN_ENGINES,
  // Exposed for unit tests (test/engines.test.js); not used by the app.
  _internals: { spawnSpec, quoteCmdArg, isWindowsBatch },
};
