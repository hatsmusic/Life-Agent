// Zip the electron-packager output folder (dist/Bot Work-win32-x64)
// into BotWork-1.0.0-win32-x64.zip next to it. Pure Node, no deps.
const fs = require('fs');
const path = require('path');
const { execFileSync } = require('child_process');
const root = path.join(__dirname, '..');
const src = path.join(root, 'dist', 'Bot Work-win32-x64');
const out = path.join(root, 'BotWork-1.0.0-win32-x64.zip');
if (!fs.existsSync(src)) { console.error('missing packager output:', src); process.exit(1); }
if (fs.existsSync(out)) fs.unlinkSync(out);
execFileSync('zip', ['-qr', out, 'Bot Work-win32-x64'], { cwd: path.join(root, 'dist') });
console.log('wrote', out, fs.statSync(out).size, 'bytes');
