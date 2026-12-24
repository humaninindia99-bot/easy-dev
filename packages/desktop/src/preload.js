const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('easydev', {
  termInput: (d) => ipcRenderer.send('term:input', d),
  onTermData: (cb) => ipcRenderer.on('term:data', (_e, d) => cb(d)),
  openTerminal: () => ipcRenderer.invoke('app:open-terminal'),
  runCli: () => ipcRenderer.invoke('app:run-cli')
});

// Team workspace desktop bridge. The web UI checks for window.easyDevDesktop
// to offer local engines (Claude Code / Codex / Grok / OpenCode / Easy Dev /
// a user-picked custom binary). Approval for a run is the UI's job: show the
// allow/deny card first, then call runEngine({ engineId, prompt, model? }).
contextBridge.exposeInMainWorld('easyDevDesktop', {
  isDesktop: true,
  platform: process.platform,
  detectEngines: () => ipcRenderer.invoke('desktop:detect-engines'),
  runEngine: (options) => ipcRenderer.invoke('desktop:run-engine', options || {}),
  pickEngineBinary: () => ipcRenderer.invoke('desktop:pick-engine-binary'),
  pickWorkspace: () => ipcRenderer.invoke('desktop:pick-workspace'),
  openTeam: () => ipcRenderer.invoke('desktop:open-team')
});
