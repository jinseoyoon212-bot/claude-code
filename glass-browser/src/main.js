// Glass — Chromium(Electron) 기반 리퀴드 글래스 브라우저: 메인 프로세스
const { app, BrowserWindow, ipcMain, Menu, clipboard, nativeTheme } = require('electron');
const path = require('path');

const isMac = process.platform === 'darwin';
const isWin = process.platform === 'win32';

// 일부 사이트(구글 로그인 등)가 "Electron" UA를 차단하므로 순수 Chrome UA로 정리
app.userAgentFallback = app.userAgentFallback
  .replace(/\sElectron\/\S+/, '')
  .replace(new RegExp(`\\s${app.getName()}\\/\\S+`, 'i'), '');

function createWindow() {
  const win = new BrowserWindow({
    width: 1320,
    height: 860,
    minWidth: 640,
    minHeight: 420,
    frame: false,
    titleBarStyle: isMac ? 'hiddenInset' : 'hidden',
    trafficLightPosition: { x: 18, y: 18 },
    backgroundColor: '#0b0f1e',
    // OS 네이티브 유리 효과(지원되는 플랫폼에서만). CSS 오로라 배경이 기본이라 없어도 동일하게 보임
    vibrancy: isMac ? 'under-window' : undefined,
    backgroundMaterial: isWin ? 'mica' : undefined,
    show: false,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      webviewTag: true,
      spellcheck: false,
    },
  });

  win.loadFile(path.join(__dirname, 'renderer', 'index.html'));
  win.once('ready-to-show', () => win.show());

  const sendState = () => win.webContents.send('win:state', {
    maximized: win.isMaximized(),
    fullscreen: win.isFullScreen(),
  });
  ['maximize', 'unmaximize', 'enter-full-screen', 'leave-full-screen'].forEach((e) => win.on(e, sendState));
  win.on('focus', () => win.webContents.send('win:focus', true));
  win.on('blur', () => win.webContents.send('win:focus', false));

  // 호스트(브라우저 UI) 페이지 자체는 절대 다른 곳으로 이동하지 않도록 고정
  win.webContents.on('will-navigate', (e) => e.preventDefault());
  return win;
}

// ───────────── 단축키: 웹페이지에 포커스가 있어도 동작하도록 before-input-event로 가로챔 ─────────────
function matchShortcut(input) {
  const mod = isMac ? input.meta : input.control;
  const key = (input.key || '').toLowerCase();
  if (key === 'f5') return input.control || input.shift ? 'hardReload' : 'reload';
  if (key === 'f12') return 'devtools';
  if (key === 'f11' && !isMac) return 'fullscreen';
  if (input.alt && !mod && key === 'arrowleft') return 'back';
  if (input.alt && !mod && key === 'arrowright') return 'forward';
  if (isMac && input.meta && key === '[') return 'back';
  if (isMac && input.meta && key === ']') return 'forward';
  if (input.control && key === 'tab') return input.shift ? 'prevTab' : 'nextTab';
  if (!mod) return null;
  if (input.shift && key === 't') return 'reopenTab';
  if (input.shift && key === 'r') return 'hardReload';
  if (input.alt && isMac && key === 'i') return 'devtools';
  if (input.shift && !isMac && key === 'i') return 'devtools';
  switch (key) {
    case 't': return 'newTab';
    case 'w': return 'closeTab';
    case 'l': return 'focusAddress';
    case 'r': return 'reload';
    case 'f': return 'find';
    case '=': case '+': return 'zoomIn';
    case '-': return 'zoomOut';
    case '0': return 'zoomReset';
    case 'n': return 'newWindow';
    case 'q': return isMac ? 'quit' : null;
  }
  if (/^[1-9]$/.test(key)) return `tab:${key}`;
  return null;
}

function hostWindowOf(contents) {
  const host = contents.hostWebContents || contents;
  return BrowserWindow.fromWebContents(host);
}

function runCommand(win, cmd) {
  if (!win) return;
  if (cmd === 'newWindow') return createWindow();
  if (cmd === 'quit') return app.quit();
  if (cmd === 'fullscreen') return win.setFullScreen(!win.isFullScreen());
  win.webContents.send('command', cmd);
}

app.on('web-contents-created', (_e, contents) => {
  contents.on('before-input-event', (event, input) => {
    if (input.type !== 'keyDown') return;
    const cmd = matchShortcut(input);
    if (!cmd) return;
    event.preventDefault();
    runCommand(hostWindowOf(contents), cmd);
  });

  if (contents.getType() !== 'webview') return;

  // window.open / target=_blank → 새 탭으로 열기
  contents.setWindowOpenHandler(({ url, disposition }) => {
    const win = hostWindowOf(contents);
    win?.webContents.send('open-tab', { url, background: disposition === 'background-tab' });
    return { action: 'deny' };
  });

  // 우클릭 컨텍스트 메뉴
  contents.on('context-menu', (_ev, p) => {
    const win = hostWindowOf(contents);
    const send = (url, background = false) => win?.webContents.send('open-tab', { url, background });
    const tpl = [];
    if (p.linkURL) {
      tpl.push(
        { label: '새 탭에서 링크 열기', click: () => send(p.linkURL, true) },
        { label: '링크 주소 복사', click: () => clipboard.writeText(p.linkURL) },
        { type: 'separator' },
      );
    }
    if (p.mediaType === 'image' && p.srcURL) {
      tpl.push(
        { label: '새 탭에서 이미지 열기', click: () => send(p.srcURL, true) },
        { label: '이미지 주소 복사', click: () => clipboard.writeText(p.srcURL) },
        { type: 'separator' },
      );
    }
    if (p.isEditable) {
      tpl.push({ role: 'undo', label: '실행 취소' }, { role: 'redo', label: '다시 실행' }, { type: 'separator' },
        { role: 'cut', label: '잘라내기' }, { role: 'copy', label: '복사' }, { role: 'paste', label: '붙여넣기' },
        { role: 'selectAll', label: '모두 선택' }, { type: 'separator' });
    } else if (p.selectionText) {
      const q = p.selectionText.trim().slice(0, 80);
      tpl.push({ role: 'copy', label: '복사' },
        { label: `Google에서 “${q.length > 24 ? q.slice(0, 24) + '…' : q}” 검색`,
          click: () => send(`https://www.google.com/search?q=${encodeURIComponent(q)}`) },
        { type: 'separator' });
    }
    tpl.push(
      { label: '뒤로', enabled: contents.navigationHistory.canGoBack(), click: () => contents.navigationHistory.goBack() },
      { label: '앞으로', enabled: contents.navigationHistory.canGoForward(), click: () => contents.navigationHistory.goForward() },
      { label: '새로고침', click: () => contents.reload() },
      { type: 'separator' },
      { label: '검사', click: () => contents.inspectElement(p.x, p.y) },
    );
    Menu.buildFromTemplate(tpl).popup({ window: win });
  });
});

// ───────────── 렌더러 → 메인 IPC ─────────────
ipcMain.on('win', (e, action) => {
  const win = BrowserWindow.fromWebContents(e.sender);
  if (!win) return;
  if (action === 'minimize') win.minimize();
  if (action === 'maximize') win.isMaximized() ? win.unmaximize() : win.maximize();
  if (action === 'close') win.close();
  if (action === 'new') createWindow();
});
ipcMain.on('theme', (_e, theme) => {
  if (['system', 'light', 'dark'].includes(theme)) nativeTheme.themeSource = theme;
});

// macOS 메뉴바 (복사/붙여넣기 등 기본 편집 단축키가 동작하려면 필요)
function buildAppMenu() {
  if (!isMac) return Menu.setApplicationMenu(null);
  Menu.setApplicationMenu(Menu.buildFromTemplate([
    { role: 'appMenu' },
    { role: 'editMenu' },
    { role: 'windowMenu' },
  ]));
}

app.whenReady().then(() => {
  buildAppMenu();
  createWindow();
  app.on('activate', () => BrowserWindow.getAllWindows().length === 0 && createWindow());
});
app.on('window-all-closed', () => { if (!isMac) app.quit(); });
