'use strict';
const { contextBridge, ipcRenderer, webUtils } = require('electron');

/**
 * Desktop bridge for the unified chat (the hosted web UI). The chat
 * checks for window.easyDevDesktop to offer local engines by @mention
 * (Claude Code / Codex / Grok / OpenCode / Easy Dev / a user-picked
 * custom binary), Windows notifications and opening the CLI in Windows
 * Terminal. Every runEngine call still gets a native approval dialog in
 * the main process before anything executes.
 */
contextBridge.exposeInMainWorld('easyDevDesktop', {
  isDesktop: true,
  platform: process.platform,
  detectEngines: () => ipcRenderer.invoke('desktop:detect-engines'),
  runEngine: (options) => ipcRenderer.invoke('desktop:run-engine', options || {}),
  pickEngineBinary: () => ipcRenderer.invoke('desktop:pick-engine-binary'),
  pickWorkspace: () => ipcRenderer.invoke('desktop:pick-workspace'),
  openChat: () => ipcRenderer.invoke('desktop:open-chat'),
  // Back-compat: team lives inside the chat now (@bot / #channel).
  openTeam: () => ipcRenderer.invoke('desktop:open-team'),
  openCli: () => ipcRenderer.invoke('desktop:open-cli'),
  notify: (title, body) => ipcRenderer.invoke('desktop:notify', { title, body }),
});

// Drag-and-drop: dropping a file anywhere must not navigate the window
// to file:// (Electron's default). preventDefault in the capture phase
// stops the navigation while the event still reaches the composer's own
// drop handler, which attaches the File objects as usual. We also tell
// the page the real paths (File.path is gone in modern Electron) via a
// CustomEvent the chat can listen to: detail.files = [{name,type,size,path}].
window.addEventListener('dragover', (event) => {
  if (event.dataTransfer && [...event.dataTransfer.types].includes('Files')) {
    event.preventDefault();
  }
}, true);
window.addEventListener('drop', (event) => {
  const files = event.dataTransfer ? [...event.dataTransfer.files] : [];
  if (files.length === 0) return;
  event.preventDefault();
  const detail = {
    files: files.map((file) => {
      let filePath = '';
      try {
        filePath = webUtils && webUtils.getPathForFile
          ? webUtils.getPathForFile(file)
          : '';
      } catch (_) { /* path stays empty; the File itself still attaches */ }
      return { name: file.name, type: file.type, size: file.size, path: filePath };
    }),
  };
  window.dispatchEvent(new CustomEvent('easydev:files-dropped', { detail }));
}, true);
