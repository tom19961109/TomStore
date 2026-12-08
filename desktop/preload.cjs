const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('tomStore', {
  refresh: () => ipcRenderer.invoke('catalog:refresh'),
  download: id => ipcRenderer.invoke('catalog:download', id),
});
