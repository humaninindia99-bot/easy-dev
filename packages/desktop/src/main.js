'use strict';
/**
 * Easy Dev desktop (Windows). The window loads the hosted web app, which
 * is the single unified chat (assistant + coding + team bots/channels in
 * one composer); this shell only adds what a browser cannot:
 *
 *  - local agent engines (engines.js) reachable from that same chat via
 *    the @ bridge, with a native approval dialog before every run and
 *    IPC restricted to the main window (fromMainWindow),
 *  - the real CLI in Windows Terminal (no fake in-app terminal: the old
 *    spawn-without-PTY window could not run the interactive TUI),
 *  - a global shortcut that brings the window forward,
 *  - file drag-and-drop that cannot navigate the window to file://,
 *  - Windows notifications (bridge + engine-run completion).
 *
 * Design: black-and-white tokens from the web UI (section 6 of the spec):
 * light #FCFCFB/#16181D, dark #101217/#E9EAEE. No accent color, no emoji.
 */
const {
  app, BrowserWindow, Menu, ipcMain, shell, dialog,
  globalShortcut, Notification, nativeTheme,
} = require('electron');
const path = require('path');
const { spawn } = require('child_process');
const os = require('os');
const { createEngineBridge } = require('./engines');

const APP_URL = (process.env.EASYDEV_URL || 'https://easy-dev.aivern.online')
  .replace(/\/+$/, '');
// One chat: team bots/channels live inside it (@bot / #channel), so every
// "open team" entry point lands on the chat route, never a separate page.
const CHAT_URL = APP_URL + '/#/chat';
const GLOBAL_SHORTCUT = 'CommandOrControl+Shift+E';

const engineBridge = createEngineBridge({ userDataDir: app.getPath('userData') });
let mainWindow = null;

if (!app.requestSingleInstanceLock()) app.quit();
app.setAsDefaultProtocolClient('easydev');

function backgroundColor() {
  return nativeTheme.shouldUseDarkColors ? '#101217' : '#FCFCFB';
}

function showMain() {
  if (!mainWindow) {
    createMain();
    return;
  }
  if (mainWindow.isMinimized()) mainWindow.restore();
  mainWindow.show();
  mainWindow.focus();
}

function openChat() {
  if (!mainWindow) {
    createMain(CHAT_URL);
    return;
  }
  showMain();
  const current = mainWindow.webContents.getURL();
  if (!current.startsWith(APP_URL)) {
    mainWindow.loadURL(CHAT_URL).catch(() => loadOffline());
  } else if (!current.includes('#/chat')) {
    mainWindow.loadURL(CHAT_URL).catch(() => {});
  }
}

function loadOffline() {
  if (!mainWindow) return;
  const file = path.join(__dirname, 'offline.html');
  mainWindow.loadFile(file, { query: { url: CHAT_URL } }).catch(() => {});
}

function createMain(url) {
  mainWindow = new BrowserWindow({
    width: 1280,
    height: 840,
    // 420px floor: the unified chat is a single column and stays usable
    // snapped to half a small screen (was 900).
    minWidth: 420,
    minHeight: 480,
    title: 'Easy Dev',
    backgroundColor: backgroundColor(),
    icon: path.join(__dirname, '..', 'build', 'icon.png'),
    autoHideMenuBar: false,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
    },
  });
  mainWindow.loadURL(url || CHAT_URL).catch(() => loadOffline());
  mainWindow.webContents.setWindowOpenHandler(({ url: target }) => {
    if (/^https?:\/\//i.test(target)) shell.openExternal(target);
    return { action: 'deny' };
  });
  // A dropped file must never navigate the app window to file://; the
  // composer handles the drop itself (preload also preventDefaults it).
  mainWindow.webContents.on('will-navigate', (event, target) => {
    if (/^file:\/\//i.test(target)) event.preventDefault();
  });
  mainWindow.webContents.on('did-fail-load', (_e, code, _desc, validatedURL, isMainFrame) => {
    // -3 = aborted (e.g. a redirect we cancelled); only real main-frame
    // failures of the app URL fall back to the offline page.
    if (isMainFrame && code !== -3 && validatedURL.startsWith(APP_URL)) {
      loadOffline();
    }
  });
  mainWindow.on('closed', () => { mainWindow = null; });
}

/**
 * Open the Easy Dev CLI in a real terminal. On Windows that is Windows
 * Terminal (wt.exe, a true ConPTY host) running PowerShell; if wt.exe is
 * missing we fall back to a plain PowerShell window. There is no in-app
 * terminal anymore.
 */
function openCliInTerminal() {
  const home = os.homedir();
  const launch = (file, args) => {
    const proc = spawn(file, args, {
      cwd: home, detached: true, stdio: 'ignore', shell: false,
    });
    proc.unref();
    return proc;
  };
  if (process.platform === 'win32') {
    const wt = launch('wt.exe', [
      '-d', home, 'powershell.exe', '-NoExit', '-Command', 'easydev',
    ]);
    wt.on('error', () => {
      // No Windows Terminal: a real PowerShell console window instead.
      launch('cmd.exe', [
        '/c', 'start', 'Easy Dev CLI',
        'powershell.exe', '-NoExit', '-Command', 'easydev',
      ]).on('error', () => {});
    });
    return { ok: true, via: 'windows-terminal' };
  }
  if (process.platform === 'darwin') {
    launch('open', ['-a', 'Terminal', home]).on('error', () => {});
    return { ok: true, via: 'terminal.app' };
  }
  const term = launch('x-terminal-emulator', ['-e', 'easydev']);
  term.on('error', () => {
    launch('gnome-terminal', ['--', 'easydev']).on('error', () => {});
  });
  return { ok: true, via: 'x-terminal-emulator' };
}

function notify(title, body) {
  if (!Notification.isSupported()) return { ok: false, error: 'unsupported' };
  const note = new Notification({
    title: String(title || 'Easy Dev').slice(0, 120),
    body: String(body || '').slice(0, 300),
    icon: path.join(__dirname, '..', 'build', 'icon.png'),
  });
  note.on('click', showMain);
  note.show();
  return { ok: true };
}

async function pickCustomEngineBinary() {
  const result = await dialog.showOpenDialog(mainWindow, {
    title: 'Choose custom engine binary',
    properties: ['openFile'],
    filters: process.platform === 'win32'
      ? [{ name: 'Executables', extensions: ['exe', 'cmd', 'bat'] }, { name: 'All files', extensions: ['*'] }]
      : [{ name: 'All files', extensions: ['*'] }],
  });
  if (result.canceled || !result.filePaths[0]) return { ok: false, canceled: true };
  const stored = engineBridge.setCustomBinary(result.filePaths[0]);
  if (!stored.ok) dialog.showMessageBox(mainWindow, { type: 'error', message: stored.error });
  return stored;
}

async function pickEngineWorkspace() {
  const result = await dialog.showOpenDialog(mainWindow, {
    title: 'Choose engine workspace folder',
    properties: ['openDirectory', 'createDirectory'],
  });
  if (result.canceled || !result.filePaths[0]) return { ok: false, canceled: true };
  return engineBridge.setWorkspace(result.filePaths[0]);
}

async function showDetectedEngines() {
  const { engines, workspace } = await engineBridge.detectEngines(true);
  const lines = engines.map((e) => e.available
    ? `Available — ${e.label} (${e.command})${e.version ? ' ' + e.version : ''}`
    : `Not found — ${e.label} (not on PATH)`);
  dialog.showMessageBox(mainWindow, {
    message: 'Local agent engines',
    detail: lines.join('\n') + '\n\nWorkspace: ' + workspace +
      '\n\nUse them from the chat by mentioning the engine with @.',
  });
}

// Engine/notification IPC. Only the main window (the Easy Dev web app)
// may call these; any other sender is refused.
function fromMainWindow(event) {
  return mainWindow && event.sender === mainWindow.webContents;
}

ipcMain.handle('desktop:detect-engines', (event) => {
  if (!fromMainWindow(event)) return { engines: [], error: 'forbidden' };
  return engineBridge.detectEngines(false);
});

ipcMain.handle('desktop:run-engine', async (event, payload) => {
  if (!fromMainWindow(event)) return { ok: false, error: 'forbidden' };
  const engineId = payload && typeof payload.engineId === 'string'
    ? payload.engineId : '';
  const prompt = payload && typeof payload.prompt === 'string'
    ? payload.prompt : '';
  if (!engineId || !prompt.trim()) {
    return { ok: false, error: 'Missing engine or prompt.' };
  }
  // Approval before every local run, enforced in the main process so it
  // holds no matter how the chat UI reached this call (@mention, bot
  // card, ...). The renderer cannot pre-approve its own request.
  const { workspace } = await engineBridge.detectEngines(false);
  const answer = await dialog.showMessageBox(mainWindow, {
    type: 'question',
    buttons: ['Run', 'Cancel'],
    defaultId: 1,
    cancelId: 1,
    title: 'Run local engine',
    message: `Run "${engineId}" on this computer?`,
    detail:
      'Workspace: ' + workspace + '\n\nPrompt:\n' +
      prompt.slice(0, 600) + (prompt.length > 600 ? '\n…' : ''),
  });
  if (answer.response !== 0) {
    return { ok: false, canceled: true, error: 'Cancelled by user.' };
  }
  const result = await engineBridge.runEngine(payload);
  if (mainWindow && !mainWindow.isFocused()) {
    notify(
      result.ok ? 'Local engine finished' : 'Local engine failed',
      `${result.label || engineId}: ${(result.stdout || result.error || '').slice(0, 140)}`,
    );
  }
  return result;
});

ipcMain.handle('desktop:pick-engine-binary', (event) => {
  if (!fromMainWindow(event)) return { ok: false, error: 'forbidden' };
  return pickCustomEngineBinary();
});
ipcMain.handle('desktop:pick-workspace', (event) => {
  if (!fromMainWindow(event)) return { ok: false, error: 'forbidden' };
  return pickEngineWorkspace();
});
ipcMain.handle('desktop:open-chat', (event) => {
  if (!fromMainWindow(event)) return { ok: false, error: 'forbidden' };
  openChat();
  return { ok: true };
});
// Back-compat alias: older web builds call openTeam(); team is inside
// the chat now, so it lands on the same conversation surface.
ipcMain.handle('desktop:open-team', (event) => {
  if (!fromMainWindow(event)) return { ok: false, error: 'forbidden' };
  openChat();
  return { ok: true };
});
ipcMain.handle('desktop:open-cli', (event) => {
  if (!fromMainWindow(event)) return { ok: false, error: 'forbidden' };
  return openCliInTerminal();
});
ipcMain.handle('desktop:notify', (event, payload) => {
  if (!fromMainWindow(event)) return { ok: false, error: 'forbidden' };
  return notify(payload && payload.title, payload && payload.body);
});

function buildMenu() {
  Menu.setApplicationMenu(Menu.buildFromTemplate([
    {
      label: 'Easy Dev',
      submenu: [
        { label: 'Open Chat', accelerator: 'CmdOrCtrl+Shift+T', click: openChat },
        { label: 'Reload', accelerator: 'CmdOrCtrl+R', click: () => mainWindow && mainWindow.loadURL(CHAT_URL).catch(() => loadOffline()) },
        { label: 'Open Website', click: () => shell.openExternal(APP_URL) },
        { type: 'separator' },
        { role: 'quit' },
      ],
    },
    { role: 'editMenu' },
    {
      label: 'Terminal',
      submenu: [
        {
          label: process.platform === 'win32'
            ? 'Run Easy Dev CLI in Windows Terminal'
            : 'Run Easy Dev CLI in Terminal',
          accelerator: 'CmdOrCtrl+`',
          click: () => openCliInTerminal(),
        },
        {
          label: 'Install CLI…',
          click: () => dialog.showMessageBox(mainWindow, {
            message: 'Install Easy Dev CLI',
            detail: 'In PowerShell run:\nirm https://easy-dev.aivern.online/install.ps1 | iex\nthen run: easydev',
          }),
        },
      ],
    },
    {
      label: 'Engines',
      submenu: [
        { label: 'Detect Local Engines…', click: () => showDetectedEngines() },
        { label: 'Choose Custom Engine Binary…', click: () => pickCustomEngineBinary() },
        { label: 'Choose Engine Workspace…', click: () => pickEngineWorkspace() },
      ],
    },
    {
      label: 'View',
      submenu: [
        { role: 'togglefullscreen' },
        { role: 'zoomIn' },
        { role: 'zoomOut' },
        { role: 'resetZoom' },
      ],
    },
  ]));
}

app.whenReady().then(() => {
  buildMenu();
  createMain();
  // Bring Easy Dev forward from anywhere. Registration can fail when
  // another app owns the chord; the app still works without it.
  const registered = globalShortcut.register(GLOBAL_SHORTCUT, showMain);
  if (!registered) {
    console.warn(`Global shortcut ${GLOBAL_SHORTCUT} unavailable (already in use).`);
  }
  nativeTheme.on('updated', () => {
    if (mainWindow) mainWindow.setBackgroundColor(backgroundColor());
  });
});
app.on('second-instance', (_e, argv) => {
  const link = argv.find((a) => a.startsWith('easydev://'));
  // easydev://team (and any other deep link) opens the one chat; the
  // chat itself resolves bots/channels from the conversation.
  if (link) {
    openChat();
    if (!link.startsWith('easydev://team') && mainWindow) {
      mainWindow.loadURL(APP_URL + '/?deeplink=' + encodeURIComponent(link))
        .catch(() => {});
    }
    return;
  }
  showMain();
});
app.on('will-quit', () => globalShortcut.unregisterAll());
app.on('window-all-closed', () => app.quit());
