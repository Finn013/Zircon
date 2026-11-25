const { app, BrowserWindow, shell, Menu, dialog, net } = require('electron');
const path = require('path'), fs = require('fs'), os = require('os'), { spawn } = require('child_process');
// Portable: keep data next to the exe
if (process.env.PORTABLE_EXECUTABLE_DIR) {
  app.setPath('userData', path.join(process.env.PORTABLE_EXECUTABLE_DIR, 'ZirconData'));
}
if (!app.requestSingleInstanceLock()) { app.quit(); }
let win;
function create() {
  win = new BrowserWindow({
    width: 1200, height: 860, minWidth: 360, minHeight: 500,
    title: 'Zircon', icon: path.join(__dirname, 'icon.png'),
    autoHideMenuBar: true,
    webPreferences: { contextIsolation: true, nodeIntegration: false, spellcheck: false }
  });
  Menu.setApplicationMenu(null);
  win.loadFile(path.join(__dirname, 'index.html'));
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https?:/.test(url)) { shell.openExternal(url); return { action: 'deny' }; }
    // окошко ссылки «⧉ в отдельном окне» — обычное окно, можно вынести за край программы
    if (url === 'about:blank' || url === '') return { action: 'allow', overrideBrowserWindowOptions: { width: 640, height: 520, autoHideMenuBar: true, icon: path.join(__dirname, 'icon.png'), webPreferences: { contextIsolation: true, nodeIntegration: false, javascript: false } } };
    return { action: 'deny' };
  });
  win.webContents.on('will-navigate', (e, url) => {
    if (/^https?:/.test(url)) { e.preventDefault(); shell.openExternal(url); }
  });
  win.webContents.session.setPermissionRequestHandler((wc, perm, cb) => cb(['clipboard-read','clipboard-sanitized-write','notifications'].includes(perm)));
  setTimeout(() => checkUpdate().catch(() => {}), 6000);
}

/* ===== Автообновление (Windows Setup / Portable, Linux tar.gz) ===== */
const VER_URL = 'https://finn013.github.io/Zircon/version.json';
const DL = 'https://github.com/Finn013/Zircon/releases/latest/download/';
const cfgFile = () => path.join(app.getPath('userData'), 'zircon-update.json');
const readCfg = () => { try { return JSON.parse(fs.readFileSync(cfgFile(), 'utf8')); } catch (_) { return {}; } };
const writeCfg = c => { try { fs.writeFileSync(cfgFile(), JSON.stringify(c)); } catch (_) {} };
function localVer() {
  try { const m = fs.readFileSync(path.join(__dirname, 'index.html'), 'utf8').match(/APP_VER:\s*'([\d.]+)'/); return m ? m[1] : '0'; } catch (_) { return '0'; }
}
function cmp(a, b) { const p = s => String(s).split('.').map(x => parseInt(x, 10) || 0), x = p(a), y = p(b); for (let i = 0; i < Math.max(x.length, y.length); i++) { const d = (x[i] || 0) - (y[i] || 0); if (d) return d < 0 ? -1 : 1; } return 0; }
function get(url, asBuffer, onProgress) {
  return new Promise((res, rej) => {
    const rq = net.request({ url, redirect: 'follow' });
    rq.on('response', r => {
      if (r.statusCode !== 200) { rej(new Error('HTTP ' + r.statusCode)); return; }
      const total = +r.headers['content-length'] || 0, parts = []; let got = 0;
      r.on('data', d => { parts.push(d); got += d.length; if (onProgress && total) onProgress(got / total); });
      r.on('end', () => { const b = Buffer.concat(parts); res(asBuffer ? b : b.toString('utf8')); });
      r.on('error', rej);
    });
    rq.on('error', rej); rq.end();
  });
}
async function checkUpdate() {
  const info = JSON.parse(await get(VER_URL + '?t=' + Date.now()));
  const cur = localVer(), cfg = readCfg();
  if (!info.version || cmp(info.version, cur) <= 0 || cfg.skip === info.version) return;
  const r = await dialog.showMessageBox(win, {
    type: 'info', title: 'Обновление Zircon', noLink: true, cancelId: 1, defaultId: 0,
    message: 'Доступна Zircon ' + info.version + ' (у вас ' + cur + ')',
    detail: (info.notes || '') + '\n\nДанные не затрагиваются. Перед обновлением сохраните изменения.',
    buttons: ['Обновить', 'Позже', 'Пропустить эту версию']
  });
  if (r.response === 2) { cfg.skip = info.version; writeCfg(cfg); return; }
  if (r.response !== 0) return;
  try { await install(); } catch (e) {
    const b = await dialog.showMessageBox(win, { type: 'error', title: 'Обновление', message: 'Не удалось обновить автоматически', detail: String(e.message || e), buttons: ['Открыть страницу загрузки', 'Закрыть'] });
    if (b.response === 0) shell.openExternal('https://github.com/Finn013/Zircon/releases/latest');
  }
}
async function install() {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'zircon-upd-'));
  const prog = p => { try { win.setProgressBar(p); } catch (_) {} };
  if (process.platform === 'win32') {
    const portable = process.env.PORTABLE_EXECUTABLE_FILE;
    const name = portable ? 'Zircon-Portable.exe' : 'Zircon-Setup.exe';
    const file = path.join(tmp, name);
    fs.writeFileSync(file, await get(DL + name, true, prog)); prog(-1);
    if (portable) {
      // ждём закрытия программы, заменяем exe, запускаем снова
      const bat = path.join(tmp, 'upd.cmd');
      fs.writeFileSync(bat, `@echo off\r\nchcp 65001>nul\r\n:w\r\ntimeout /t 1 /nobreak >nul\r\ncopy /y "${file}" "${portable}" >nul || goto w\r\nstart "" "${portable}"\r\n`, 'utf8');
      spawn('cmd.exe', ['/c', bat], { detached: true, stdio: 'ignore', windowsHide: true }).unref();
    } else {
      spawn(file, [], { detached: true, stdio: 'ignore' }).unref();
    }
    app.quit();
  } else if (process.platform === 'linux') {
    const dir = path.dirname(process.execPath);
    fs.accessSync(dir, fs.constants.W_OK);
    const file = path.join(tmp, 'Zircon-Linux.tar.gz');
    fs.writeFileSync(file, await get(DL + 'Zircon-Linux.tar.gz', true, prog)); prog(-1);
    const sh = path.join(tmp, 'upd.sh');
    fs.writeFileSync(sh, `#!/bin/sh\nwhile kill -0 ${process.pid} 2>/dev/null; do sleep 1; done\ntar xzf "${file}" -C "${dir}" --strip-components=1 && chmod +x "${process.execPath}" "${dir}/chrome_crashpad_handler" "${dir}/chrome-sandbox" 2>/dev/null\n"${process.execPath}" >/dev/null 2>&1 &\n`);
    fs.chmodSync(sh, 0o755);
    spawn('/bin/sh', [sh], { detached: true, stdio: 'ignore' }).unref();
    app.quit();
  } else {
    shell.openExternal('https://github.com/Finn013/Zircon/releases/latest');
  }
}

app.on('second-instance', () => { if (win) { if (win.isMinimized()) win.restore(); win.focus(); } });
app.whenReady().then(create);
app.on('window-all-closed', () => app.quit());
