'use strict';
const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('bwDownloads', {
  list: () => ipcRenderer.invoke('bw:downloads-list'),
  act: (id, action) => ipcRenderer.invoke('bw:downloads-act', id, action),
  onChanged: (fn) => ipcRenderer.on('bw:downloads-changed', () => fn()),
});
