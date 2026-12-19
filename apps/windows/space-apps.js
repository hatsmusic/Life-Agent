// External-app space routing for the Windows shell (2026-12-13 PC sync).
// Mirrors the web workspace external-app catalog: the web
// workspace icon grid navigates to mlfspace://app/<pkg> for every icon.
// On Android MLF-Ai routes that into its independent space; on Windows
// there is no Android package to install, so the shell opens the app's
// web version in an internal space window (own persistent partition,
// login stays on this PC). QQ has no usable web version, so it opens
// the official download page inside the space window instead of dying
// as an unknown scheme. No Google apps / GMS in the catalog.
'use strict';

const SPACE_APPS = [
  { id: 'telegram', pkg: 'org.telegram.messenger.web', name: 'Telegram', webUrl: 'https://web.telegram.org/' },
  { id: 'whatsapp', pkg: 'com.whatsapp', name: 'WhatsApp', webUrl: 'https://web.whatsapp.com/' },
  { id: 'wechat', pkg: 'com.tencent.mm', name: '微信 WeChat', webUrl: 'https://wx.qq.com/' },
  { id: 'qq', pkg: 'com.tencent.mobileqq', name: 'QQ', webUrl: 'https://im.qq.com/download/' },
  { id: 'douyin', pkg: 'com.ss.android.ugc.aweme', name: '抖音 Douyin', webUrl: 'https://www.douyin.com/' },
  { id: 'tiktok', pkg: 'com.zhiliaoapp.musically', name: 'TikTok', webUrl: 'https://www.tiktok.com/' },
  { id: 'instagram', pkg: 'com.instagram.android', name: 'Instagram', webUrl: 'https://www.instagram.com/' },
  { id: 'facebook', pkg: 'com.facebook.katana', name: 'Facebook', webUrl: 'https://www.facebook.com/' },
];

// Android deep links the workspace long-press sheet may emit; on PC
// they mean the same app's web version, opened internally.
const DEEP_LINK_APPS = {
  'instagram:': 'instagram',
  'fb:': 'facebook',
  'snssdk1233:': 'tiktok',
};

function appByPkg(pkg) {
  return SPACE_APPS.find((a) => a.pkg === pkg) || null;
}
function appById(id) {
  return SPACE_APPS.find((a) => a.id === id) || null;
}

// Resolve a navigation URL to an internal space target, or null when
// the URL is not a space/deep link. Handles mlfspace://app/<pkg>,
// mlfspace://app/<id>, legacy cloudspace:// links, and app deep links.
function resolveSpaceUrl(url) {
  let u;
  try { u = new URL(url); } catch (e) { return null; }
  if (u.protocol === 'mlfspace:' || u.protocol === 'cloudspace:') {
    const key = decodeURIComponent(u.pathname.replace(/^\//, '')) || u.hostname;
    const app = appByPkg(key) || appById(key);
    if (app) return { app, url: app.webUrl };
    // Unknown space target: still never hand it to the OS.
    return { app: null, url: null };
  }
  const deepId = DEEP_LINK_APPS[u.protocol];
  if (deepId) {
    const app = appById(deepId);
    return { app, url: app.webUrl };
  }
  return null;
}

const DOWNLOAD_EXT = /\.(apk|apkm|zip|exe|msi|dmg|pkg|deb|rpm|pdf|docx?|xlsx?|pptx?|csv|txt|md|json|png|jpe?g|gif|webp|mp3|mp4|mov|wav)(\?|#|$)/i;
function looksLikeDownload(url) {
  try { return DOWNLOAD_EXT.test(new URL(url).pathname); } catch (e) { return false; }
}

// Compare dotted numeric versions: returns 1 if a>b, -1 if a<b, 0 equal.
function compareVersions(a, b) {
  const pa = String(a || '0').split('.').map((n) => parseInt(n, 10) || 0);
  const pb = String(b || '0').split('.').map((n) => parseInt(n, 10) || 0);
  const len = Math.max(pa.length, pb.length);
  for (let i = 0; i < len; i++) {
    const d = (pa[i] || 0) - (pb[i] || 0);
    if (d) return d > 0 ? 1 : -1;
  }
  return 0;
}

module.exports = { SPACE_APPS, resolveSpaceUrl, looksLikeDownload, compareVersions };
