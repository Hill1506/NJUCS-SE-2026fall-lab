const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('hotel', {
  health: () => ipcRenderer.invoke('hotel:health'),
});
