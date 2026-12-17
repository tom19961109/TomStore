const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('tomStore', {
  load: () => ipcRenderer.invoke('catalog:load'),
  refresh: automatic => ipcRenderer.invoke('catalog:refresh', automatic),
  onOpened: callback => { ipcRenderer.on('catalog:opened', () => callback()); },
  download: id => ipcRenderer.invoke('catalog:download', id),
});
