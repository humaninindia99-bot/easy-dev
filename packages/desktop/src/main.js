const { app, BrowserWindow, Menu, ipcMain, shell, dialog } = require('electron');
const path = require('path');
const { spawn } = require('child_process');
const os = require('os');
const { createEngineBridge } = require('./engines');

const APP_URL = process.env.EASYDEV_URL || 'https://easy-dev.aivern.online';
const TEAM_URL = APP_URL.replace(/\/+$/, '') + '/#/team';
// Local agent-engine bridge for the Team workspace (see engines.js).
// Approval for each run is handled by the Team UI before it calls in.
const engineBridge = createEngineBridge({ userDataDir: app.getPath('userData') });
let mainWindow = null;
let termWindow = null;
let termProc = null;

if (!app.requestSingleInstanceLock()) app.quit();
app.setAsDefaultProtocolClient('easydev');

function createMain(url) {
  mainWindow = new BrowserWindow({
    width: 1280, height: 840, minWidth: 900, minHeight: 600,
    title: 'Easy Dev', backgroundColor: '#141210',
    icon: path.join(__dirname, '..', 'build', 'icon.png'),
    autoHideMenuBar: false,
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, nodeIntegration: false }
  });
  mainWindow.loadURL(url || APP_URL).catch(() => mainWindow.loadFile(path.join(__dirname, 'offline.html')));
  mainWindow.webContents.setWindowOpenHandler(({ url }) => { shell.openExternal(url); return { action: 'deny' }; });
  mainWindow.webContents.on('did-fail-load', () => mainWindow.loadFile(path.join(__dirname, 'offline.html')).catch(() => {}));
}

function createTerminal(runCli) {
  if (termWindow) { termWindow.focus(); if (runCli) startShell('easydev'); return; }
  termWindow = new BrowserWindow({
    width: 1000, height: 640, title: 'Easy Dev Terminal', backgroundColor: '#0d0c0a',
    icon: path.join(__dirname, '..', 'build', 'icon.png'),
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, nodeIntegration: false }
  });
  termWindow.loadFile(path.join(__dirname, 'terminal.html'));
  termWindow.webContents.once('did-finish-load', () => startShell(runCli ? 'easydev' : null));
  termWindow.on('closed', () => { termWindow = null; if (termProc) termProc.kill(); termProc = null; });
}

function startShell(initial) {
  if (termProc) { if (initial) termProc.stdin.write(initial + '\r\n'); return; }
  const shellExe = process.platform === 'win32' ? 'powershell.exe' : (process.env.SHELL || 'bash');
  const args = process.platform === 'win32' ? ['-NoLogo'] : [];
  termProc = spawn(shellExe, args, { cwd: os.homedir(), env: { ...process.env, TERM: 'xterm-256color' } });
  const send = (d) => { if (termWindow) termWindow.webContents.send('term:data', d.toString()); };
  termProc.stdout.on('data', send); termProc.stderr.on('data', send);
  termProc.on('exit', (c) => { send(`\r\n[process exited ${c}]\r\n`); termProc = null; });
  if (initial) setTimeout(() => { if (termProc) termProc.stdin.write(initial + '\r\n'); }, 600);
}

ipcMain.on('term:input', (_e, data) => { if (termProc) termProc.stdin.write(data); });
ipcMain.handle('app:open-terminal', () => createTerminal(false));
ipcMain.handle('app:run-cli', () => createTerminal(true));

function openTeam() {
  if (mainWindow) {
    mainWindow.focus();
    mainWindow.loadURL(TEAM_URL).catch(() => {});
  } else {
    createMain(TEAM_URL);
  }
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
    ? `\u2713 ${e.label} — ${e.command}${e.version ? ' (' + e.version + ')' : ''}`
    : `\u2717 ${e.label} — not found on PATH`);
  dialog.showMessageBox(mainWindow, {
    message: 'Local agent engines',
    detail: lines.join('\n') + '\n\nWorkspace: ' + workspace,
  });
}

// Team engine IPC. Only the main window (the Easy Dev web app) may call
// these; the terminal window and any other sender are refused.
function fromMainWindow(event) {
  return mainWindow && event.sender === mainWindow.webContents;
}
ipcMain.handle('desktop:detect-engines', (event) => {
  if (!fromMainWindow(event)) return { engines: [], error: 'forbidden' };
  return engineBridge.detectEngines(false);
});
ipcMain.handle('desktop:run-engine', (event, payload) => {
  if (!fromMainWindow(event)) return { ok: false, error: 'forbidden' };
  return engineBridge.runEngine(payload || {});
});
ipcMain.handle('desktop:pick-engine-binary', (event) => {
  if (!fromMainWindow(event)) return { ok: false, error: 'forbidden' };
  return pickCustomEngineBinary();
});
ipcMain.handle('desktop:pick-workspace', (event) => {
  if (!fromMainWindow(event)) return { ok: false, error: 'forbidden' };
  return pickEngineWorkspace();
});
ipcMain.handle('desktop:open-team', (event) => {
  if (!fromMainWindow(event)) return { ok: false, error: 'forbidden' };
  openTeam();
  return { ok: true };
});

function buildMenu() {
  Menu.setApplicationMenu(Menu.buildFromTemplate([
    { label: 'Easy Dev', submenu: [
      { label: 'Reload', accelerator: 'CmdOrCtrl+R', click: () => mainWindow && mainWindow.loadURL(APP_URL) },
      { label: 'Open Website', click: () => shell.openExternal(APP_URL) },
      { type: 'separator' }, { role: 'quit' } ] },
    { label: 'Terminal', submenu: [
      { label: 'Open Terminal', accelerator: 'CmdOrCtrl+`', click: () => createTerminal(false) },
      { label: 'Run Easy Dev CLI', accelerator: 'CmdOrCtrl+Shift+C', click: () => createTerminal(true) },
      { label: 'Install CLI…', click: () => dialog.showMessageBox({ message: 'Install Easy Dev CLI', detail: 'In PowerShell run:\nirm https://easy-dev.aivern.online/install.ps1 | iex\nor use the terminal window and type: easydev' }) } ] },
    { label: 'Team', submenu: [
      { label: 'Open Team', accelerator: 'CmdOrCtrl+Shift+T', click: () => openTeam() },
      { type: 'separator' },
      { label: 'Detect Local Engines\u2026', click: () => showDetectedEngines() },
      { label: 'Choose Custom Engine Binary\u2026', click: () => pickCustomEngineBinary() },
      { label: 'Choose Engine Workspace\u2026', click: () => pickEngineWorkspace() } ] },
    { label: 'View', submenu: [{ role: 'togglefullscreen' }, { role: 'zoomIn' }, { role: 'zoomOut' }, { role: 'resetZoom' }] }
  ]));
}

app.whenReady().then(() => { buildMenu(); createMain(); });
app.on('second-instance', (_e, argv) => {
  const link = argv.find((a) => a.startsWith('easydev://'));
  if (link && link.startsWith('easydev://team')) { openTeam(); return; }
  if (mainWindow) { mainWindow.focus(); if (link) mainWindow.loadURL(APP_URL + '/?deeplink=' + encodeURIComponent(link)); }
});
app.on('window-all-closed', () => app.quit());
