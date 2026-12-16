// Glass 브라우저 UI 로직 (탭 · 주소창 · 내비게이션 · 애니메이션)
'use strict';

const $ = (s) => document.querySelector(s);
const api = window.glass;
const NEWTAB = new URL('newtab.html', location.href).href;
const ZOOMS = [0.33, 0.5, 0.67, 0.75, 0.8, 0.9, 1, 1.1, 1.25, 1.5, 1.75, 2, 2.5, 3];

document.body.classList.add(api.platform);

const els = {
  tabs: $('#tabs'), indicator: $('#tab-indicator'), pages: $('#pages'),
  back: $('#back'), forward: $('#forward'), reload: $('#reload'),
  omnibox: $('#omnibox'), address: $('#address'), progress: $('#progress'), zoomChip: $('#zoom-chip'),
  menu: $('#menu'), menuBtn: $('#menu-btn'), zoomVal: $('#zoom-val'),
  findbar: $('#findbar'), findInput: $('#find-input'), findCount: $('#find-count'),
  tpl: $('#tab-tpl'),
};

/** @type {Map<number, any>} */
const tabs = new Map();
let order = [];          // 탭 표시 순서 (id 배열)
let activeId = null;
let seq = 0;
let editing = false;     // 사용자가 주소창을 편집 중인지
const closed = [];       // 닫은 탭 URL 스택

const isNewTab = (url) => !url || url.split(/[?#]/)[0] === NEWTAB;
const active = () => tabs.get(activeId);

function toUrl(input) {
  const s = input.trim();
  if (!s) return null;
  if (/^[a-z][a-z0-9+.-]*:\/\//i.test(s) || /^(about|data|view-source):/i.test(s)) return s;
  if (/^(localhost|\d{1,3}(\.\d{1,3}){3})(:\d+)?([/?#].*)?$/i.test(s)) return 'http://' + s;
  if (!/\s/.test(s) && /^[^\s/?#]+\.[a-z¡-￿]{2,}(:\d+)?([/?#].*)?$/i.test(s)) return 'https://' + s;
  return 'https://www.google.com/search?q=' + encodeURIComponent(s);
}
function displayUrl(url) {
  if (isNewTab(url)) return '';
  try { return decodeURI(url); } catch { return url; }
}

// ═════════════════════════ 탭 ═════════════════════════
function createTab(url = NEWTAB, { background = false, index } = {}) {
  const id = ++seq;
  const el = els.tpl.content.firstElementChild.cloneNode(true);
  const wv = document.createElement('webview');
  wv.setAttribute('partition', 'persist:glass');
  wv.setAttribute('allowpopups', '');
  wv.setAttribute('webpreferences', 'contextIsolation=yes');
  wv.setAttribute('src', url);

  const tab = { id, el, wv, url, title: isNewTab(url) ? '새 탭' : url, favicon: null,
    loading: true, ready: false, zoom: 1, error: null };
  tabs.set(id, tab);

  const at = index ?? order.length;
  order.splice(at, 0, id);
  const before = order[at + 1] ? tabs.get(order[at + 1]).el : null;
  els.tabs.insertBefore(el, before);
  els.pages.appendChild(wv);

  el.addEventListener('mousedown', (e) => {
    if (e.button === 1) { e.preventDefault(); closeTab(id); }          // 휠 클릭 = 닫기
    else if (e.button === 0 && !e.target.closest('.close')) activate(id);
  });
  el.querySelector('.close').addEventListener('click', (e) => { e.stopPropagation(); closeTab(id); });
  el.querySelector('.fav img').addEventListener('error', () => el.classList.remove('has-fav'));
  tabResizeObserver.observe(el);

  bindWebview(tab);
  renderTab(tab);
  requestAnimationFrame(() => requestAnimationFrame(() => el.classList.add('in')));  // 등장 애니메이션
  if (!background || !activeId) activate(id);
  return tab;
}

function bindWebview(tab) {
  const { wv } = tab;
  const isActive = () => tab.id === activeId;

  wv.addEventListener('dom-ready', () => {
    tab.ready = true;
    if (tab.zoom !== 1) wv.setZoomFactor(tab.zoom);
    if (isActive()) syncToolbar();
  });
  wv.addEventListener('did-start-loading', () => {
    tab.loading = true; tab.error = null;
    renderTab(tab);
    if (isActive()) { syncToolbar(); startProgress(); renderError(); }
  });
  wv.addEventListener('did-stop-loading', () => {
    tab.loading = false;
    renderTab(tab);
    if (isActive()) { syncToolbar(); finishProgress(); }
  });
  const onNav = (e) => {
    if (e.isMainFrame === false) return;
    tab.url = e.url;
    if (e.type === 'did-navigate') { tab.favicon = null; tab.el.classList.remove('has-fav'); }
    renderTab(tab);
    if (isActive()) syncToolbar();
  };
  wv.addEventListener('did-navigate', onNav);
  wv.addEventListener('did-navigate-in-page', onNav);
  wv.addEventListener('page-title-updated', (e) => { tab.title = e.title; renderTab(tab); if (isActive()) document.title = e.title; });
  wv.addEventListener('page-favicon-updated', (e) => {
    tab.favicon = e.favicons?.[0] || null;
    renderTab(tab);
  });
  wv.addEventListener('did-fail-load', (e) => {
    if (!e.isMainFrame || e.errorCode === -3) return; // -3 = 사용자가 중단
    tab.error = { code: e.errorCode, desc: e.errorDescription, url: e.validatedURL };
    tab.title = '연결할 수 없음';
    renderTab(tab);
    if (isActive()) renderError();
  });
  wv.addEventListener('found-in-page', (e) => {
    const r = e.result;
    if (!r.finalUpdate || !isActive()) return;
    els.findCount.textContent = `${r.matches ? r.activeMatchOrdinal : 0}/${r.matches}`;
    if (!r.matches && els.findInput.value) shake(els.findbar);
  });
  wv.addEventListener('focus', closeMenu);
  wv.addEventListener('enter-html-full-screen', () => document.body.classList.add('fullscreen'));
  wv.addEventListener('leave-html-full-screen', () => document.body.classList.remove('fullscreen'));
}

function renderTab(tab) {
  const { el } = tab;
  const title = isNewTab(tab.url) && (!tab.title || tab.title === NEWTAB) ? '새 탭' : (tab.title || displayUrl(tab.url));
  el.querySelector('.title').textContent = title;
  el.title = title;
  el.classList.toggle('loading', tab.loading && !isNewTab(tab.url));
  const img = el.querySelector('.fav img');
  if (tab.favicon) {
    if (img.getAttribute('src') !== tab.favicon) img.src = tab.favicon;
    el.classList.add('has-fav');
  }
}

function activate(id) {
  const tab = tabs.get(id);
  if (!tab || tab.closing) return;
  const prev = active();
  if (prev && prev.id !== id) {
    prev.el.classList.remove('active');
    prev.el.setAttribute('aria-selected', 'false');
    prev.wv.classList.remove('active');
  }
  activeId = id;
  tab.el.classList.add('active');
  tab.el.setAttribute('aria-selected', 'true');
  tab.wv.classList.add('active');
  tab.el.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
  closeFind();
  syncToolbar();
  renderError();
  document.title = tab.title || 'Glass';
  tab.loading ? startProgress(true) : resetProgress();
  kickIndicator();

  // 새 탭 페이지면 주소창에 바로 입력할 수 있게
  if (isNewTab(tab.url)) setTimeout(() => focusAddress(), 60);
  else if (document.activeElement === els.address) tab.wv.focus();
}

function closeTab(id) {
  const tab = tabs.get(id);
  if (!tab || tab.closing) return;
  tab.closing = true;
  if (!isNewTab(tab.url)) closed.push(tab.url);

  const idx = order.indexOf(id);
  order.splice(idx, 1);
  if (id === activeId) {
    const nextId = order[idx] ?? order[idx - 1];
    if (nextId) activate(nextId);
    else createTab();                       // 마지막 탭이면 새 탭으로 교체
  }
  tab.el.classList.remove('in', 'active');
  tab.el.classList.add('out');
  tab.wv.classList.remove('active');
  tab.wv.classList.add('leaving');
  setTimeout(() => {
    tabResizeObserver.unobserve(tab.el);
    tab.el.remove();
    tab.wv.remove();
    tabs.delete(id);
    kickIndicator();
  }, 520);
}

function cycleTab(dir) {
  if (order.length < 2) return;
  const i = order.indexOf(activeId);
  activate(order[(i + dir + order.length) % order.length]);
}

// ═══════════ 액티브 탭 인디케이터: 스프링 물리 + 속도에 따른 '물방울' 늘어남 ═══════════
const ind = { x: 0, w: 0, vx: 0, vw: 0, raf: 0, last: 0, init: false };
const STIFF = 420, DAMP = 32;

function indicatorTarget() {
  const t = active();
  if (!t) return null;
  return { x: t.el.offsetLeft, w: t.el.offsetWidth };
}
function kickIndicator() {
  if (!ind.raf) { ind.last = performance.now(); ind.raf = requestAnimationFrame(stepIndicator); }
}
function stepIndicator(now) {
  ind.raf = 0;
  const target = indicatorTarget();
  if (!target) return;
  const dt = Math.min((now - ind.last) / 1000, 1 / 30);
  ind.last = now;
  if (!ind.init) { Object.assign(ind, target, { init: true }); }

  // 반암시적 오일러 적분으로 스프링 시뮬레이션
  ind.vx += (STIFF * (target.x - ind.x) - DAMP * ind.vx) * dt;
  ind.vw += (STIFF * (target.w - ind.w) - DAMP * ind.vw) * dt;
  ind.x += ind.vx * dt;
  ind.w += ind.vw * dt;

  const speed = Math.abs(ind.vx);
  const stretch = Math.min(speed * 0.035, 46);           // 이동 방향으로 늘어남
  const squash = 1 - Math.min(speed / 5200, 0.2);         // 위아래로 납작해짐
  const w = Math.max(ind.w + stretch, 0);
  els.indicator.style.width = `${w}px`;
  els.indicator.style.transform = `translateX(${ind.x - stretch / 2}px) scaleY(${squash})`;

  const settled = Math.abs(target.x - ind.x) < 0.2 && Math.abs(target.w - ind.w) < 0.2 &&
                  speed < 0.5 && Math.abs(ind.vw) < 0.5;
  if (settled) {
    Object.assign(ind, target, { vx: 0, vw: 0 });
    els.indicator.style.width = `${target.w}px`;
    els.indicator.style.transform = `translateX(${target.x}px)`;
  } else {
    ind.raf = requestAnimationFrame(stepIndicator);
  }
}
const tabResizeObserver = new ResizeObserver(kickIndicator);
tabResizeObserver.observe(els.tabs);
window.addEventListener('resize', kickIndicator);

// ═════════════════════════ 툴바 / 주소창 ═════════════════════════
function syncToolbar() {
  const tab = active();
  if (!tab) return;
  const ready = tab.ready;
  els.back.disabled = !(ready && tab.wv.canGoBack());
  els.forward.disabled = !(ready && tab.wv.canGoForward());
  els.reload.classList.toggle('loading', tab.loading && !isNewTab(tab.url));
  els.reload.title = tab.loading ? '중지 (Esc)' : '새로고침 (Ctrl+R)';
  if (!editing) els.address.value = displayUrl(tab.url);
  updateSiteIcon();
  updateZoomUI();
}

function updateSiteIcon() {
  const tab = active();
  const url = tab?.url || '';
  let mode = 'mode-info';
  if (editing || isNewTab(url)) mode = 'mode-search';
  else if (url.startsWith('https://')) mode = 'mode-secure';
  els.omnibox.classList.remove('mode-search', 'mode-secure', 'mode-info');
  els.omnibox.classList.add(mode);
}

function navigate(input) {
  const url = toUrl(input);
  const tab = active();
  if (!url || !tab) return;
  editing = false;
  tab.url = url;
  tab.error = null;
  tab.wv.loadURL(url).catch(() => {});
  tab.wv.focus();
  syncToolbar();
}

function focusAddress() {
  els.address.focus();
  els.address.select();
}

els.omnibox.addEventListener('submit', (e) => { e.preventDefault(); navigate(els.address.value); });
els.address.addEventListener('focus', () => { editing = true; updateSiteIcon(); requestAnimationFrame(() => els.address.select()); });
els.address.addEventListener('blur', () => { editing = false; syncToolbar(); });
els.address.addEventListener('keydown', (e) => {
  if (e.key === 'Escape') { els.address.value = displayUrl(active()?.url); els.address.blur(); active()?.wv.focus(); }
});

els.back.addEventListener('click', () => active()?.wv.goBack());
els.forward.addEventListener('click', () => active()?.wv.goForward());
els.reload.addEventListener('click', () => {
  const t = active();
  if (!t) return;
  t.loading && !isNewTab(t.url) ? t.wv.stop() : t.wv.reload();
});
$('#new-tab').addEventListener('click', () => createTab());
els.tabs.addEventListener('dblclick', (e) => { if (e.target === els.tabs) createTab(); });

// 진행 바
function startProgress(resume = false) {
  const p = els.progress;
  p.classList.remove('done');
  if (!resume || !p.classList.contains('loading')) {
    p.classList.remove('loading'); void p.offsetWidth;   // 애니메이션 재시작
  }
  p.classList.add('loading');
}
function finishProgress() {
  const p = els.progress;
  if (!p.classList.contains('loading')) return;
  const w = getComputedStyle(p.firstElementChild).width;
  p.firstElementChild.style.width = w;
  p.classList.remove('loading');
  void p.offsetWidth;
  p.firstElementChild.style.width = '';
  p.classList.add('done');
}
function resetProgress() { els.progress.classList.remove('loading', 'done'); }

// ═════════════════════════ 오류 카드 ═════════════════════════
function renderError() {
  const t = active();
  const err = t?.error;
  $('#viewport').classList.toggle('has-error', !!err);
  if (!err) return;
  $('#err-url').textContent = displayUrl(err.url);
  $('#err-code').textContent = `${err.desc} (${err.code})`;
}
$('#err-retry').addEventListener('click', () => {
  const t = active();
  if (!t) return;
  t.error = null; renderError();
  t.wv.loadURL(t.url).catch(() => {});
});

// ═════════════════════════ 확대/축소 ═════════════════════════
function setZoom(dir) {
  const tab = active();
  if (!tab) return;
  let i = ZOOMS.findIndex((z) => Math.abs(z - tab.zoom) < 1e-3);
  if (i < 0) i = ZOOMS.indexOf(1);
  tab.zoom = dir === 0 ? 1 : ZOOMS[Math.max(0, Math.min(ZOOMS.length - 1, i + dir))];
  if (tab.ready) tab.wv.setZoomFactor(tab.zoom);
  updateZoomUI(true);
}
function updateZoomUI(pulse) {
  const z = Math.round((active()?.zoom ?? 1) * 100);
  els.zoomVal.textContent = `${z}%`;
  els.zoomChip.textContent = `${z}%`;
  els.zoomChip.classList.toggle('show', z !== 100);
  if (pulse && z !== 100) bounce(els.zoomChip);
}
els.zoomChip.addEventListener('click', () => setZoom(0));

// ═════════════════════════ 찾기 ═════════════════════════
function openFind() {
  els.findbar.classList.add('open');
  els.findInput.focus();
  els.findInput.select();
  if (els.findInput.value) active()?.wv.findInPage(els.findInput.value);
}
function closeFind() {
  if (!els.findbar.classList.contains('open')) return;
  els.findbar.classList.remove('open');
  tabs.forEach((t) => t.ready && t.wv.stopFindInPage('clearSelection'));
  els.findCount.textContent = '0/0';
}
els.findInput.addEventListener('input', () => {
  const t = active();
  if (!t?.ready) return;
  const q = els.findInput.value;
  if (q) t.wv.findInPage(q);
  else { t.wv.stopFindInPage('clearSelection'); els.findCount.textContent = '0/0'; }
});
els.findbar.addEventListener('submit', (e) => e.preventDefault());
els.findInput.addEventListener('keydown', (e) => {
  const q = els.findInput.value;
  if (e.key === 'Enter' && q) active()?.wv.findInPage(q, { forward: !e.shiftKey, findNext: true });
  if (e.key === 'Escape') { closeFind(); active()?.wv.focus(); }
});
$('#find-next').addEventListener('click', () => els.findInput.value && active()?.wv.findInPage(els.findInput.value, { findNext: true }));
$('#find-prev').addEventListener('click', () => els.findInput.value && active()?.wv.findInPage(els.findInput.value, { forward: false, findNext: true }));
$('#find-close').addEventListener('click', closeFind);

// ═════════════════════════ 메뉴 ═════════════════════════
[...els.menu.children].forEach((c, i) => c.style.setProperty('--i', i));
function openMenu() {
  const r = els.menuBtn.getBoundingClientRect();
  els.menu.style.top = `${r.bottom + 10}px`;
  els.menu.style.right = `${Math.max(8, innerWidth - r.right - 4)}px`;
  els.menu.classList.add('open');
  updateZoomUI();
}
function closeMenu() { els.menu.classList.remove('open'); }
els.menuBtn.addEventListener('click', (e) => {
  e.stopPropagation();
  els.menu.classList.contains('open') ? closeMenu() : openMenu();
});
els.menu.addEventListener('click', (e) => {
  const b = e.target.closest('[data-cmd]');
  if (!b) return;
  const cmd = b.dataset.cmd;
  run(cmd);
  if (!cmd.startsWith('zoom') && cmd !== 'toggleCalm') closeMenu();
});
document.addEventListener('pointerdown', (e) => {
  if (!els.menu.contains(e.target) && !els.menuBtn.contains(e.target)) closeMenu();
});
document.addEventListener('keydown', (e) => { if (e.key === 'Escape') closeMenu(); });

function toggleCalm() {
  const calm = document.body.classList.toggle('calm');
  localStorage.setItem('calm', calm ? '1' : '');
  $('#calm-label').textContent = calm ? '배경 애니메이션 재생' : '배경 애니메이션 멈추기';
}
if (localStorage.getItem('calm')) toggleCalm();

// 테마: 시스템 / 라이트 / 다크 (웹페이지의 prefers-color-scheme 까지 함께 바뀜)
function setTheme(theme) {
  localStorage.setItem('theme', theme);
  api.setTheme(theme);
  document.querySelectorAll('#theme-seg button').forEach((b) => b.classList.toggle('on', b.dataset.theme === theme));
}
$('#theme-seg').addEventListener('click', (e) => {
  const b = e.target.closest('[data-theme]');
  if (b) setTheme(b.dataset.theme);
});
setTheme(localStorage.getItem('theme') || 'system');

// ═════════════════════════ 명령 (단축키 · 메뉴 공용) ═════════════════════════
function run(cmd) {
  const t = active();
  switch (cmd) {
    case 'newTab': return createTab();
    case 'newWindow': return api.win('new');
    case 'closeTab': return t && closeTab(t.id);
    case 'reopenTab': return closed.length && createTab(closed.pop());
    case 'nextTab': return cycleTab(1);
    case 'prevTab': return cycleTab(-1);
    case 'focusAddress': return focusAddress();
    case 'reload': return t?.wv.reload();
    case 'hardReload': return t?.wv.reloadIgnoringCache();
    case 'back': return t?.ready && t.wv.canGoBack() && t.wv.goBack();
    case 'forward': return t?.ready && t.wv.canGoForward() && t.wv.goForward();
    case 'find': return openFind();
    case 'zoomIn': return setZoom(1);
    case 'zoomOut': return setZoom(-1);
    case 'zoomReset': return setZoom(0);
    case 'devtools': return t?.wv.isDevToolsOpened() ? t.wv.closeDevTools() : t?.wv.openDevTools();
    case 'toggleCalm': return toggleCalm();
  }
  if (cmd.startsWith('tab:')) {
    const n = Number(cmd.slice(4));
    const id = n === 9 ? order[order.length - 1] : order[n - 1];
    if (id) activate(id);
  }
}

api.on('command', run);
api.on('open-tab', ({ url, background }) => {
  const i = order.indexOf(activeId);
  createTab(url, { background, index: i + 1 });
});
api.on('win:state', ({ maximized, fullscreen }) => {
  document.body.classList.toggle('maximized', maximized);
  document.body.classList.toggle('fullscreen', fullscreen);
  kickIndicator();
});
api.on('win:focus', (focused) => document.body.classList.toggle('blurred', !focused));
window.addEventListener('blur', closeMenu);

document.querySelectorAll('#win-controls .wc').forEach((b) => b.addEventListener('click', () => api.win(b.dataset.act)));

// ═════════════════════════ 마이크로 인터랙션 ═════════════════════════
// 유리 표면 위 스페큘러 하이라이트가 마우스를 따라 이동
document.addEventListener('pointermove', (e) => {
  let el = e.target instanceof Element ? e.target.closest('.glass') : null;
  while (el) {
    const r = el.getBoundingClientRect();
    el.style.setProperty('--mx', `${e.clientX - r.left}px`);
    el.style.setProperty('--my', `${e.clientY - r.top}px`);
    el = el.parentElement?.closest('.glass');
  }
}, { passive: true });

function bounce(el) {
  el.animate([{ transform: 'scale(1)' }, { transform: 'scale(1.18)' }, { transform: 'scale(.96)' }, { transform: 'scale(1)' }],
    { duration: 420, easing: 'cubic-bezier(.22,1,.36,1)' });
}
function shake(el) {
  el.classList.remove('shake'); void el.offsetWidth; el.classList.add('shake');
}

// ═════════════════════════ 시작 ═════════════════════════
createTab();
