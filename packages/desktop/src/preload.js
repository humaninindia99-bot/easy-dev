const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('easydev', {
  termInput: (d) => ipcRenderer.send('term:input', d),
  onTermData: (cb) => ipcRenderer.on('term:data', (_e, d) => cb(d)),
  openTerminal: () => ipcRenderer.invoke('app:open-terminal'),
  runCli: () => ipcRenderer.invoke('app:run-cli')
});
