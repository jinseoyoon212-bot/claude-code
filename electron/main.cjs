// Astra Games Windows 앱 (Electron)
// 앱 화면을 http://localhost:<고정포트> 로 띄웁니다: Firebase 로그인은 localhost 를 기본 허용 도메인으로 인정하고,
// 포트가 고정이어야 저장된 기록(IndexedDB)이 실행할 때마다 유지됩니다.
const { app, BrowserWindow, shell, Menu, ipcMain, net, session } = require('electron');
const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');

const { isAdHost } = require('./adblock.cjs');
const official = require('./official.cjs');
const PORTS = [41730, 41731, 41732];
const ROOT = path.join(__dirname, '..', 'dist');
const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript', '.css': 'text/css', '.json': 'application/json', '.svg': 'image/svg+xml', '.png': 'image/png', '.ico': 'image/x-icon', '.woff2': 'font/woff2' };

// ───── 게임(특히 Unity WebGL) 실행을 위한 GPU 설정 ─────
// 1) 그래픽 드라이버가 Chromium 차단 목록에 있어도 GPU 가속을 씀
// 2) GPU를 아예 못 쓰는 PC(원격 데스크톱, 가상 머신, 오래된 드라이버)에서는 소프트웨어 WebGL(SwiftShader)로 대신 실행
//    → 최신 Chromium은 이 대체 실행을 기본으로 꺼 두어서 "Your browser does not support WebGL" 이 뜸
// 3) 노트북에서는 내장 그래픽 대신 고성능(외장) GPU를 사용
for (const sw of ['ignore-gpu-blocklist', 'enable-gpu-rasterization', 'enable-zero-copy', 'enable-unsafe-swiftshader', 'force_high_performance_gpu']) app.commandLine.appendSwitch(sw);
app.commandLine.appendSwitch('autoplay-policy', 'no-user-gesture-required'); // 게임 사운드·광고 영상 자동 재생
app.commandLine.appendSwitch('js-flags', '--max-old-space-size=4096'); // 큰 Unity 게임용 메모리
app.commandLine.appendSwitch('disk-cache-size', String(2 * 1024 * 1024 * 1024)); // 게임 파일 캐시 2GB → 두 번째 실행부터 거의 바로 뜸
// 창이 가려지거나 포커스를 잃어도 게임 프레임·타이머를 느리게 만들지 않음
for (const sw of ['disable-renderer-backgrounding', 'disable-background-timer-throttling', 'disable-backgrounding-occluded-windows']) app.commandLine.appendSwitch(sw);
app.commandLine.appendSwitch('enable-features', 'CanvasOopRasterization,EnableDrDc');

// 구글 로그인 창이 "안전하지 않은 브라우저"로 막히지 않게 일반 Chrome 으로 보이게 함
app.userAgentFallback = app.userAgentFallback.replace(/\s(Electron|playnest)\/\S+/gi, '');

function serve() {
  const server = http.createServer((req, res) => {
    const url = decodeURIComponent(new URL(req.url, 'http://x').pathname);
    let file = path.normalize(path.join(ROOT, url === '/' ? 'index.html' : url));
    if (!file.startsWith(ROOT)) { res.writeHead(403).end(); return; }
    fs.readFile(file, (err, data) => {
      if (err) { res.writeHead(404).end('not found'); return; }
      res.writeHead(200, { 'Content-Type': TYPES[path.extname(file)] || 'application/octet-stream' });
      res.end(data);
    });
  });
  return new Promise((resolve, reject) => {
    const tryPort = (i) => {
      if (i >= PORTS.length) return reject(new Error('사용 가능한 포트가 없습니다'));
      server.once('error', () => tryPort(i + 1));
      server.listen(PORTS[i], '127.0.0.1', () => resolve(PORTS[i]));
    };
    tryPort(0);
  });
}

const isWeb = (u) => /^https?:\/\//i.test(u);
// 업로드 화면에서 웹 주소를 넣으면 제목·썸네일을 읽어 오기 위한 요청 (5MB, 15초 제한)
ipcMain.handle('pn:fetch-text', async (_e, url) => {
  if (!isWeb(url)) throw new Error('http(s) 주소만 열 수 있어요');
  const ctrl = new AbortController(); const t = setTimeout(() => ctrl.abort(), 15000);
  try {
    const res = await net.fetch(url, { signal: ctrl.signal, headers: { Accept: 'text/html,*/*' } });
    const text = await res.text();
    return text.slice(0, 5 * 1024 * 1024);
  } finally { clearTimeout(t); }
});
// 광고 차단 (설정에서 켜고 끔, 기본 켜짐)
let adBlock = true;
let appPort = 0;
ipcMain.handle('pn:set-adblock', (_e, on) => { adBlock = Boolean(on); });
const isGameAdSdk = (u) => (u.hostname === 'gamemonetize.com' || u.hostname.endsWith('.gamemonetize.com')) && u.pathname === '/sdk.js';
function blockAds() {
  session.defaultSession.webRequest.onBeforeRequest({ urls: ['http://*/*', 'https://*/*'] }, (d, cb) => {
    if (!adBlock) return cb({});
    let u; try { u = new URL(d.url); } catch { return cb({}); }
    // 게임 광고 SDK → 앱에 들어 있는 대체 SDK (광고·'광고 끝날 때까지 기다리기' 화면 없이 바로 게임 시작)
    if (appPort && isGameAdSdk(u)) return cb({ redirectURL: `http://localhost:${appPort}/gm-sdk-stub.js` });
    cb({ cancel: isAdHost(u.hostname) });
  });
}
// 게임 서버에 미리 연결해 두기 (게임 화면을 열 때) → '플레이'를 누르면 연결 시간 없이 바로 받기 시작
ipcMain.handle('pn:preconnect', (_e, url) => {
  try { const u = new URL(String(url)); if (/^https?:$/.test(u.protocol)) session.defaultSession.preconnect({ url: u.origin, numSockets: 4 }); } catch {}
});
// 공식 PC 게임: 설치 여부 / 공식 런처로 실행 / 공식 클라우드 게임 창
ipcMain.handle('pn:official-status', () => official.status());
ipcMain.handle('pn:official-launch', (_e, id) => official.launch(String(id), (url) => shell.openExternal(url)));
ipcMain.handle('pn:official-cloud', (_e, id) => {
  const url = official.CLOUD[String(id)]; if (!url) return false;
  const w = new BrowserWindow({ width: 1366, height: 820, backgroundColor: '#000', autoHideMenuBar: true, title: 'Astra Games · 클라우드 게임',
    webPreferences: { contextIsolation: true, sandbox: true, partition: 'persist:cloud' } });
  w.webContents.setWindowOpenHandler(({ url: u }) => ({ action: /^https:\/\//.test(u) ? 'allow' : 'deny' }));
  w.webContents.on('before-input-event', (e, input) => { if (input.type === 'keyDown' && input.key === 'F11') w.setFullScreen(!w.isFullScreen()); });
  w.loadURL(url);
  return true;
});
ipcMain.handle('pn:open-external', (_e, url) => { if (isWeb(url)) shell.openExternal(url); });

// 사용자가 추가한 게임 사이트가 "다른 사이트 안에 넣기 금지"(X-Frame-Options / CSP frame-ancestors)로
// 막혀 있어도 런처 플레이어(iframe) 안에서 열리게 함. 페이지 전체가 아니라 iframe 응답에만 적용.
function allowFraming() {
  session.defaultSession.webRequest.onHeadersReceived({ urls: ['http://*/*', 'https://*/*'] }, (d, cb) => {
    if (d.resourceType !== 'subFrame') return cb({});
    const h = {};
    for (const [k, v] of Object.entries(d.responseHeaders || {})) {
      const key = k.toLowerCase();
      if (key === 'x-frame-options') continue;
      if (key === 'content-security-policy') { h[k] = v.map((x) => x.replace(/frame-ancestors[^;]*;?/gi, '')); continue; }
      h[k] = v;
    }
    cb({ responseHeaders: h });
  });
}

async function createWindow() {
  allowFraming(); blockAds();
  const port = await serve();
  appPort = port;
  const win = new BrowserWindow({
    width: 1280, height: 820, minWidth: 380, minHeight: 600,
    backgroundColor: '#111213', title: 'Astra Games', autoHideMenuBar: true,
    icon: path.join(__dirname, 'icon.png'),
    webPreferences: { contextIsolation: true, sandbox: true, preload: path.join(__dirname, 'preload.cjs'), autoplayPolicy: 'no-user-gesture-required' },
  });
  Menu.setApplicationMenu(null);
  win.webContents.setWindowOpenHandler(({ url }) => {
    // Firebase / 구글 로그인 팝업만 앱 안에서 열고, 나머지(광고 등)는 기본 브라우저로
    if (/\/__\/auth\/(handler|iframe)|accounts\.google\.com/.test(url)) {
      return { action: 'allow', overrideBrowserWindowOptions: { width: 500, height: 700, autoHideMenuBar: true } };
    }
    if (/^https?:/.test(url)) shell.openExternal(url);
    return { action: 'deny' };
  });
  win.webContents.on('before-input-event', (e, input) => {
    if (input.type === 'keyDown' && input.key === 'F11') win.setFullScreen(!win.isFullScreen());
  });
  win.loadURL(`http://localhost:${port}/`);
}

if (!app.requestSingleInstanceLock()) app.quit();
else {
  app.on('second-instance', () => { const w = BrowserWindow.getAllWindows()[0]; if (w) { if (w.isMinimized()) w.restore(); w.focus(); } });
  app.whenReady().then(createWindow);
  app.on('window-all-closed', () => app.quit());
}
