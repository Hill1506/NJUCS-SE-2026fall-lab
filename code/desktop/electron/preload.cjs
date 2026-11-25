const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('hotel', {
  request: (input) => ipcRenderer.invoke('hotel:request', input),
  health: () => ipcRenderer.invoke('hotel:health'),
});
