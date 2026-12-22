const { app, BrowserWindow, Menu, ipcMain, shell, dialog } = require('electron');
const path = require('path');
const { spawn } = require('child_process');
const os = require('os');

const APP_URL = process.env.EASYDEV_URL || 'https://easy-dev.aivern.online';
let mainWindow = null;
let termWindow = null;
let termProc = null;

if (!app.requestSingleInstanceLock()) app.quit();
app.setAsDefaultProtocolClient('easydev');

function createMain() {
  mainWindow = new BrowserWindow({
    width: 1280, height: 840, minWidth: 900, minHeight: 600,
    title: 'Easy Dev', backgroundColor: '#141210',
    icon: path.join(__dirname, '..', 'build', 'icon.png'),
    autoHideMenuBar: false,
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, nodeIntegration: false }
  });
  mainWindow.loadURL(APP_URL).catch(() => mainWindow.loadFile(path.join(__dirname, 'offline.html')));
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
    { label: 'View', submenu: [{ role: 'togglefullscreen' }, { role: 'zoomIn' }, { role: 'zoomOut' }, { role: 'resetZoom' }] }
  ]));
}

app.whenReady().then(() => { buildMenu(); createMain(); });
app.on('second-instance', (_e, argv) => {
  const link = argv.find((a) => a.startsWith('easydev://'));
  if (mainWindow) { mainWindow.focus(); if (link) mainWindow.loadURL(APP_URL + '/?deeplink=' + encodeURIComponent(link)); }
});
app.on('window-all-closed', () => app.quit());
