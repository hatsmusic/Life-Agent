// Preload bridge for the Bot Work Windows shell (1.1.0 PC sync).
// Exposes only what the desktop shell really implements, using the
// same MLFProxy shape the website already gates on:
//  - openDownloads / getActiveDownloadCount -> the "+" panel 下载 row
//    appears on PC exactly like MLF-Ai, opening the native manager.
//  - getAppVersion -> real installed version (app.getVersion()).
// Deliberately NOT exposed: openProxySettings (no built-in proxy on
// PC, so no 代理 row / dead button) and checkForUpdate (the settings
// row is labelled "MLF-Ai 应用" in the web frontend; PC update check
// lives in the app menu until that label is made platform-neutral).
'use strict';

const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('MLFProxy', {
  openDownloads: () => ipcRenderer.send('bw:open-downloads'),
  getActiveDownloadCount: () => ipcRenderer.sendSync('bw:active-download-count'),
  getAppVersion: () => ipcRenderer.sendSync('bw:app-version'),
});

contextBridge.exposeInMainWorld('BotWorkDesktop', {
  platform: 'windows',
  version: ipcRenderer.sendSync('bw:app-version'),
});
