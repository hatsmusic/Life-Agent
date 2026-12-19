// Bot Work — Windows desktop wrapper (Electron)
// Opens the configured home URL (default https://botswork.me/) in a
// Chromium window. Login, chat, store
// all run through the website; this shell only adds a desktop window,
// persistent login (cookies), native camera / mic / screen sharing and
// correct handling of external links.
// Version 1.1.0 — win32 x64. PC sync with the 2026-12-13 evening
// mobile/web batch: workspace external-app icons (mlfspace://) open
// inside the app's own space window instead of dying as an unknown
// scheme, same-window external links open in an internal window
// (system browser stays an explicit choice), a real download manager
// (progress / pause / resume / open / retry) backs the "+" panel 下载
// row, and an update check reads desktop-version.json. Desktop layout
// is the website's own >=901px rail layout — unchanged by this shell.
'use strict';

const { app, BrowserWindow, Menu, session, shell, ipcMain, dialog, net } = require('electron');
const path = require('path');
const fs = require('fs');
const { resolveSpaceUrl, looksLikeDownload, compareVersions } = require('./space-apps');

// Configurable endpoints: set BOTWORK_HOME_URL to point the shell at
// another deployment (self-hosted or staging); the update manifest
// defaults to /desktop-version.json on the same origin and can be
// overridden with BOTWORK_UPDATE_URL.
const HOME_URL = process.env.BOTWORK_HOME_URL || 'https://botswork.me/';
const UPDATE_URL = process.env.BOTWORK_UPDATE_URL
  || new URL('/desktop-version.json', HOME_URL).toString();
const HOME_HOST = new URL(HOME_URL).hostname;
const APP_ID = 'me.botswork.app';

// Hosts that must stay INSIDE the main window (site + OAuth sign-in
// providers). Other http(s) same-window navigations open in an
// internal window; only explicit new-window (_blank) links and the
// context-menu choice go to the system browser.
const IN_APP_HOSTS = [
  HOME_HOST,
  'github.com', 'api.github.com',
  'accounts.google.com', 'oauth2.googleapis.com', 'accounts.youtube.com',
  'oauth.telegram.org', 'telegram.org', 't.me',
  'challenges.cloudflare.com',
];

// External-app web hosts allowed camera/mic in the space window
// (WhatsApp/Telegram web calls). Everywhere else third-party media
// is denied rather than silently granted.
const SPACE_MEDIA_HOSTS = ['web.whatsapp.com', 'web.telegram.org'];

function hostMatches(host, list) {
  if (!host) return false;
  return list.some((h) => host === h || host.endsWith('.' + h));
}
function isInAppHost(host) { return hostMatches(host, IN_APP_HOSTS); }

let mainWindow = null;
let downloadsWindow = null;
const spaceWindows = new Map(); // app id / url -> BrowserWindow

/* ---------------- downloads ---------------- */
const downloads = new Map(); // id -> {item, filename, url, savePath, state, received, total}
let downloadSeq = 0;

function downloadSnapshot() {
  return [...downloads.entries()].reverse().map(([id, d]) => ({
    id, filename: d.filename, state: d.state,
    received: d.received, total: d.total,
  }));
}
function activeDownloadCount() {
  let n = 0;
  for (const d of downloads.values()) if (d.state === 'progressing' || d.state === 'paused') n++;
  return n;
}
function notifyDownloads() {
  if (downloadsWindow && !downloadsWindow.isDestroyed()) {
    downloadsWindow.webContents.send('bw:downloads-changed');
  }
}
function uniqueSavePath(dir, filename) {
  const ext = path.extname(filename);
  const base = path.basename(filename, ext) || 'download';
  let candidate = path.join(dir, filename);
  for (let i = 1; fs.existsSync(candidate); i++) {
    candidate = path.join(dir, `${base} (${i})${ext}`);
  }
  return candidate;
}
function hookDownloads(ses) {
  ses.on('will-download', (event, item) => {
    const dir = path.join(app.getPath('downloads'), 'BotWork');
    try { fs.mkdirSync(dir, { recursive: true }); } catch (e) { /* fall back below */ }
    const savePath = uniqueSavePath(fs.existsSync(dir) ? dir : app.getPath('downloads'), item.getFilename());
    item.setSavePath(savePath);
    const id = ++downloadSeq;
    const rec = {
      item, filename: path.basename(savePath), url: item.getURL(),
      savePath, state: 'progressing', received: 0, total: item.getTotalBytes(),
    };
    downloads.set(id, rec);
    item.on('updated', (e, state) => {
      rec.received = item.getReceivedBytes();
      rec.total = item.getTotalBytes();
      rec.state = state === 'interrupted' ? 'interrupted'
        : item.isPaused() ? 'paused' : 'progressing';
      notifyDownloads();
    });
    item.once('done', (e, state) => {
      rec.received = item.getReceivedBytes();
      rec.state = state; // completed | cancelled | interrupted
      notifyDownloads();
    });
    openDownloadsWindow();
    notifyDownloads();
  });
}
function openDownloadsWindow() {
  if (downloadsWindow && !downloadsWindow.isDestroyed()) {
    downloadsWindow.show(); downloadsWindow.focus(); return;
  }
  downloadsWindow = new BrowserWindow({
    width: 560, height: 640, minWidth: 420, minHeight: 400,
    title: '下载管理 — Bot Work',
    icon: path.join(__dirname, 'icon.svg'),
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload-downloads.js'),
      nodeIntegration: false, contextIsolation: true, sandbox: true,
    },
  });
  downloadsWindow.loadFile(path.join(__dirname, 'downloads.html'));
  downloadsWindow.on('closed', () => { downloadsWindow = null; });
}

/* ---------------- sessions / permissions ---------------- */
function setupSession(partition, kind) {
  const ses = session.fromPartition(partition, { cache: true });
  ses.setPermissionRequestHandler((webContents, permission, callback, details) => {
    const url = (details && details.requestingUrl) || webContents.getURL();
    let host = '';
    try { host = new URL(url).hostname; } catch (e) { /* deny below */ }
    const media = ['media', 'camera', 'microphone', 'audioCapture', 'videoCapture'];
    if (media.includes(permission)) {
      // Main window: only the site + OAuth hosts. Space window: only
      // the known web-call hosts. Never silently grant third parties.
      const ok = kind === 'space'
        ? hostMatches(host, SPACE_MEDIA_HOSTS)
        : isInAppHost(host);
      callback(ok);
      return;
    }
    callback(['notifications', 'fullscreen', 'clipboard-read', 'clipboard-sanitized-write'].includes(permission));
  });
  if (kind === 'main' && typeof ses.setDisplayMediaRequestHandler === 'function') {
    ses.setDisplayMediaRequestHandler((request, callback) => {
      callback({ video: request.video, audio: request.audio });
    });
  }
  hookDownloads(ses);
  return ses;
}

/* ---------------- internal space / link windows ---------------- */
function openInternalWindow(url, title, key) {
  const mapKey = key || url;
  const existing = spaceWindows.get(mapKey);
  if (existing && !existing.isDestroyed()) {
    existing.show(); existing.focus();
    if (existing.webContents.getURL() !== url) existing.loadURL(url);
    return existing;
  }
  const win = new BrowserWindow({
    width: 1100, height: 780, minWidth: 720, minHeight: 520,
    title: title ? `${title} — Bot Work` : 'Bot Work',
    icon: path.join(__dirname, 'icon.svg'),
    backgroundColor: '#1C1C1C',
    autoHideMenuBar: true,
    webPreferences: {
      partition: 'persist:botwork-space',
      nodeIntegration: false, contextIsolation: true, sandbox: true,
      webSecurity: true, allowRunningInsecureContent: false,
    },
  });
  stripElectronUA(win);
  wireNavigation(win, 'space');
  win.loadURL(url);
  spaceWindows.set(mapKey, win);
  win.on('closed', () => spaceWindows.delete(mapKey));
  return win;
}

function stripElectronUA(win) {
  const ua = win.webContents.getUserAgent().replace(/Electron\/[\d.]+ ?/, '');
  win.webContents.setUserAgent(ua);
}

// Navigation policy, same on main and space windows:
//  - mlfspace:// / cloudspace:// / app deep links -> internal space
//    window with the app's web version (never the OS scheme handler).
//  - in-app hosts -> stay in this window.
//  - other http(s) same-window -> internal window (built-in browser
//    first, matching MLF-Ai); downloads stay downloads.
//  - explicit _blank / window.open to other hosts -> system browser
//    (that is the workspace sheet's "external browser" choice).
//  - non-http schemes (tel:, mailto:, ...) -> system handler.
function wireNavigation(win, kind) {
  win.webContents.on('will-navigate', (event, url) => {
    const space = resolveSpaceUrl(url);
    if (space) {
      event.preventDefault();
      if (space.url) openInternalWindow(space.url, space.app && space.app.name, space.app && space.app.id);
      return;
    }
    let parsed;
    try { parsed = new URL(url); } catch (e) { event.preventDefault(); return; }
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      event.preventDefault();
      shell.openExternal(url).catch(() => {});
      return;
    }
    if (isInAppHost(parsed.hostname) || kind === 'space') return; // stay
    if (looksLikeDownload(url)) return; // will-download handles it
    event.preventDefault();
    openInternalWindow(url, parsed.hostname, url);
  });

  win.webContents.setWindowOpenHandler(({ url }) => {
    const space = resolveSpaceUrl(url);
    if (space) {
      if (space.url) openInternalWindow(space.url, space.app && space.app.name, space.app && space.app.id);
      return { action: 'deny' };
    }
    let parsed;
    try { parsed = new URL(url); } catch (e) { return { action: 'deny' }; }
    if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
      shell.openExternal(url).catch(() => {});
      return { action: 'deny' };
    }
    if (isInAppHost(parsed.hostname)) {
      // OAuth popups share the main session so login cookies carry.
      return {
        action: 'allow',
        overrideBrowserWindowOptions: {
          width: 1000, height: 700, title: 'Bot Work', autoHideMenuBar: true,
          webPreferences: {
            partition: kind === 'space' ? 'persist:botwork-space' : 'persist:botwork',
            nodeIntegration: false, contextIsolation: true, sandbox: true,
          },
        },
      };
    }
    // Explicit new-window to another site = external choice.
    shell.openExternal(url).catch(() => {});
    return { action: 'deny' };
  });

  // Right-click: the external-browser escape hatch + basics.
  win.webContents.on('context-menu', (event, params) => {
    const items = [];
    if (params.linkURL) {
      items.push(
        { label: '在内部窗口打开链接', click: () => {
            const space = resolveSpaceUrl(params.linkURL);
            if (space && space.url) openInternalWindow(space.url, space.app && space.app.name, space.app && space.app.id);
            else if (/^https?:/.test(params.linkURL)) openInternalWindow(params.linkURL, null, params.linkURL);
          } },
        { label: '在系统浏览器打开链接', click: () => shell.openExternal(params.linkURL).catch(() => {}) },
        { label: '复制链接', click: () => win.webContents.copy() },
        { type: 'separator' },
      );
    }
    items.push(
      { label: '后退', enabled: win.webContents.canGoBack(), click: () => win.webContents.goBack() },
      { label: '前进', enabled: win.webContents.canGoForward(), click: () => win.webContents.goForward() },
      { label: '刷新', click: () => win.webContents.reload() },
    );
    Menu.buildFromTemplate(items).popup({ window: win });
  });
}

/* ---------------- update check ---------------- */
function checkForUpdate(interactive) {
  const req = net.request(UPDATE_URL);
  let body = '';
  req.on('response', (res) => {
    res.on('data', (chunk) => { body += chunk; });
    res.on('end', () => {
      let info = null;
      try { info = JSON.parse(body); } catch (e) { /* not deployed yet */ }
      const current = app.getVersion();
      if (info && info.version && compareVersions(info.version, current) > 0) {
        dialog.showMessageBox(mainWindow, {
          type: 'info', title: 'Bot Work 更新',
          message: `有新版本 ${info.version}（当前 ${current}）`,
          detail: info.notes || '下载新版 ZIP，解压后替换旧文件夹即可，登录状态会保留。',
          buttons: ['下载更新', '稍后'], defaultId: 0, cancelId: 1,
        }).then(({ response }) => {
          if (response === 0 && info.downloadUrl) shell.openExternal(info.downloadUrl).catch(() => {});
        });
      } else if (interactive) {
        dialog.showMessageBox(mainWindow, {
          type: 'info', title: 'Bot Work 更新',
          message: info && info.version
            ? `已是最新版本（${current}）`
            : `当前版本 ${current}，暂时无法获取更新信息，请稍后再试。`,
          buttons: ['好'],
        });
      }
    });
  });
  req.on('error', () => {
    if (interactive) {
      dialog.showMessageBox(mainWindow, {
        type: 'warning', title: 'Bot Work 更新',
        message: `当前版本 ${app.getVersion()}，检查更新失败，请检查网络后再试。`,
        buttons: ['好'],
      });
    }
  });
  req.end();
}

/* ---------------- main window ---------------- */
function createWindow() {
  setupSession('persist:botwork', 'main');
  setupSession('persist:botwork-space', 'space');

  const win = new BrowserWindow({
    width: 1280,
    height: 860,
    minWidth: 800,
    minHeight: 600,
    title: 'Bot Work',
    icon: path.join(__dirname, 'icon.svg'),
    backgroundColor: '#1C1C1C',
    autoHideMenuBar: true,
    webPreferences: {
      partition: 'persist:botwork',
      preload: path.join(__dirname, 'preload.js'),
      nodeIntegration: false,
      contextIsolation: true,
      sandbox: true,
      webSecurity: true,
      allowRunningInsecureContent: false,
    },
  });

  stripElectronUA(win);
  wireNavigation(win, 'main');

  const menu = Menu.buildFromTemplate([
    {
      label: '查看',
      submenu: [
        { role: 'reload', label: '刷新' },
        { role: 'forceReload', label: '强制刷新' },
        { type: 'separator' },
        { role: 'zoomIn', label: '放大' },
        { role: 'zoomOut', label: '缩小' },
        { role: 'resetZoom', label: '实际大小' },
        { type: 'separator' },
        { role: 'toggleDevTools', label: '开发者工具' },
      ],
    },
    {
      label: '窗口',
      submenu: [
        { label: '下载管理', accelerator: 'CmdOrCtrl+J', click: openDownloadsWindow },
        { type: 'separator' },
        { role: 'minimize', label: '最小化' },
        { role: 'close', label: '关闭' },
      ],
    },
    {
      label: '帮助',
      submenu: [
        { label: `检查更新（当前 ${app.getVersion()}）`, click: () => checkForUpdate(true) },
      ],
    },
  ]);
  Menu.setApplicationMenu(menu);

  win.loadURL(HOME_URL);
  win.on('closed', () => { mainWindow = null; });
  return win;
}

/* ---------------- IPC ---------------- */
ipcMain.on('bw:open-downloads', () => openDownloadsWindow());
ipcMain.on('bw:active-download-count', (event) => { event.returnValue = activeDownloadCount(); });
ipcMain.on('bw:app-version', (event) => { event.returnValue = app.getVersion(); });
ipcMain.handle('bw:downloads-list', () => downloadSnapshot());
ipcMain.handle('bw:downloads-act', (event, id, action) => {
  const rec = downloads.get(id);
  if (!rec) return false;
  if (action === 'pause' && rec.item && !rec.item.isPaused()) rec.item.pause();
  else if (action === 'resume' && rec.item && rec.item.canResume()) rec.item.resume();
  else if (action === 'cancel' && rec.item) rec.item.cancel();
  else if (action === 'open') shell.openPath(rec.savePath);
  else if (action === 'show') shell.showItemInFolder(rec.savePath);
  else if (action === 'retry' && mainWindow) mainWindow.webContents.downloadURL(rec.url);
  notifyDownloads();
  return true;
});

app.setAppUserModelId(APP_ID);
app.setName('Bot Work');

const gotLock = app.requestSingleInstanceLock();
if (!gotLock) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (mainWindow) {
      if (mainWindow.isMinimized()) mainWindow.restore();
      mainWindow.focus();
    }
  });

  app.whenReady().then(() => {
    mainWindow = createWindow();
    // Quiet startup update check; only speaks when a newer build exists.
    setTimeout(() => checkForUpdate(false), 4000);
    app.on('activate', () => {
      if (BrowserWindow.getAllWindows().length === 0) {
        mainWindow = createWindow();
      }
    });
  });

  app.on('window-all-closed', () => {
    if (process.platform !== 'darwin') app.quit();
  });
}
