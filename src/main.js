import './style.css';
import { state, loadState, totals, recordPlay, recordScore, toggleFavorite, saveGame, loadGame, deleteGame, listGames, kvGet, kvSet } from './store.js';
import { catalog, loadCatalog, refreshCatalog, dailyPicks, search, catLabel } from './catalog.js';
import * as cloud from './cloud.js';
import { buildSrcdoc, inspectZip, makeThumb } from './offline.js';

// ───────────── 유틸 ─────────────
const $ = (sel, el = document) => el.querySelector(sel);
const esc = (s = '') => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const num = (n) => Number(n || 0).toLocaleString('ko-KR');
const view = $('#view');
const ICON = {
  play: '<svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>',
  heart: '<svg viewBox="0 0 24 24"><path d="M12 21s-7.5-4.6-10-9.3C.4 8.4 2.3 4 6.4 4c2.3 0 3.7 1.3 4.6 2.6h2C13.9 5.3 15.3 4 17.6 4c4.1 0 6 4.4 4.4 7.7C19.5 16.4 12 21 12 21z"/></svg>',
  chevron: '<svg viewBox="0 0 24 24"><path d="m9 6 6 6-6 6-1.4-1.4 4.6-4.6-4.6-4.6z"/></svg>',
  close: '<svg viewBox="0 0 24 24"><path d="M6.4 5 12 10.6 17.6 5 19 6.4 13.4 12l5.6 5.6-1.4 1.4-5.6-5.6L6.4 19 5 17.6l5.6-5.6L5 6.4z"/></svg>',
  back: '<svg viewBox="0 0 24 24"><path d="M15.4 6 14 4.6 6.6 12l7.4 7.4 1.4-1.4-6-6z"/></svg>',
  full: '<svg viewBox="0 0 24 24"><path d="M4 4h6v2H6v4H4zm10 0h6v6h-2V6h-4zM4 14h2v4h4v2H4zm14 4v-4h2v6h-6v-2z"/></svg>',
  upload: '<svg viewBox="0 0 24 24"><path d="M11 16V7.8l-3.6 3.6L6 10l6-6 6 6-1.4 1.4L13 7.8V16zm-7 4v-4h2v2h12v-2h2v4z"/></svg>',
  download: '<svg viewBox="0 0 24 24"><path d="M13 4v8.2l3.6-3.6L18 10l-6 6-6-6 1.4-1.4 3.6 3.6V4zM4 20v-4h2v2h12v-2h2v4z"/></svg>',
  trophy: '<svg viewBox="0 0 24 24"><path d="M7 3h10v2h4v3a4 4 0 0 1-4 4h-.3A5 5 0 0 1 13 15v3h3v3H8v-3h3v-3a5 5 0 0 1-3.7-3H7a4 4 0 0 1-4-4V5h4zm0 4H5v1a2 2 0 0 0 2 2zm10 0v3a2 2 0 0 0 2-2V7z"/></svg>',
  google: '<svg viewBox="0 0 48 48" width="20" height="20"><path fill="#FFC107" d="M43.6 20.5H42V20H24v8h11.3C33.7 32.7 29.2 36 24 36c-6.6 0-12-5.4-12-12s5.4-12 12-12c3 0 5.8 1.1 7.9 3l5.7-5.7C34 6.1 29.3 4 24 4 12.9 4 4 12.9 4 24s8.9 20 20 20 20-8.9 20-20c0-1.3-.1-2.4-.4-3.5z"/><path fill="#FF3D00" d="m6.3 14.7 6.6 4.8C14.7 15.1 19 12 24 12c3 0 5.8 1.1 7.9 3l5.7-5.7C34 6.1 29.3 4 24 4 16.3 4 9.7 8.3 6.3 14.7z"/><path fill="#4CAF50" d="M24 44c5.2 0 9.9-2 13.4-5.2l-6.2-5.2A11.9 11.9 0 0 1 24 36c-5.2 0-9.6-3.3-11.3-8l-6.5 5C9.5 39.6 16.2 44 24 44z"/><path fill="#1976D2" d="M43.6 20.5H42V20H24v8h11.3a12 12 0 0 1-4.1 5.6l6.2 5.2C37 39.2 44 34 44 24c0-1.3-.1-2.4-.4-3.5z"/></svg>',
};

function toast(msg, ms = 2400) {
  const el = document.createElement('div');
  el.className = 'toast'; el.textContent = msg;
  $('#toast-root').append(el);
  setTimeout(() => { el.classList.add('out'); setTimeout(() => el.remove(), 260); }, ms);
}
function initials(name = '?') { return esc((name.trim()[0] || '?').toUpperCase()); }
function avatarHTML(u, cls = '') {
  if (u?.photo) return `<span class="avatar ${cls}" style="background-image:url('${esc(u.photo)}')"></span>`;
  return `<span class="avatar ${cls}">${initials(u?.name || 'G')}</span>`;
}
const fmtTime = (s) => (s >= 3600 ? `${Math.floor(s / 3600)}시간 ${Math.floor((s % 3600) / 60)}분` : `${Math.floor(s / 60)}분`);

// ───────────── 게임 조회 ─────────────
const thumbCache = new Map();
const communityCache = new Map();
function offlineToGame(m) {
  if (!thumbCache.has(m.key)) thumbCache.set(m.key, m.thumb ? URL.createObjectURL(m.thumb) : '');
  return { ...m, thumb: thumbCache.get(m.key), online: false, offline: true, tags: m.source === 'community' ? '커뮤니티' : '업로드' };
}
function getGame(key) {
  if (catalog.byKey.has(key)) return catalog.byKey.get(key);
  const off = state.offline.find((g) => g.key === key);
  if (off) return offlineToGame(off);
  return communityCache.get(key) || null;
}

function cardHTML(g, variant = 'wide', i = 0) {
  if (!g) return '';
  const fav = state.favorites.includes(g.key);
  const img = g.thumb ? `<img src="${esc(g.thumb)}" alt="" loading="lazy" decoding="async" referrerpolicy="no-referrer" />` : `<div class="placeholder-thumb">${initials(g.title)}</div>`;
  return `<a class="card ${variant} press" data-game="${esc(g.key)}" style="--i:${Math.min(i, 14)}">
    <div class="thumb">${g.offline ? '<span class="badge offline">오프라인</span>' : ''}${fav ? `<span class="badge fav">♥</span>` : ''}${img}</div>
    <div class="name">${esc(g.title)}</div></a>`;
}
function rowHTML(title, games, { href, sub, variant = 'wide' } = {}) {
  if (!games.length) return '';
  return `<section class="section">
    <div class="section-head"><h2>${esc(title)}</h2>${href ? `<a class="more press" href="${href}" aria-label="더 보기">${ICON.chevron}</a>` : ''}</div>
    ${sub ? `<p class="sub">${esc(sub)}</p>` : ''}
    <div class="row">${games.map((g, i) => cardHTML(g, variant, i)).join('')}</div></section>`;
}

// 무한 스크롤 그리드
function infiniteGrid(container, list, emptyHTML) {
  container.innerHTML = '';
  if (!list.length) { container.innerHTML = emptyHTML || '<div class="empty"><b>결과가 없어요</b>다른 검색어를 입력해 보세요.</div>'; return; }
  const grid = document.createElement('div'); grid.className = 'grid';
  const sentinel = document.createElement('div'); sentinel.className = 'sentinel';
  container.append(grid, sentinel);
  let n = 0;
  const more = () => {
    const chunk = list.slice(n, n + 48);
    grid.insertAdjacentHTML('beforeend', chunk.map((g, i) => cardHTML(g, 'grid-card', i)).join(''));
    n += chunk.length;
    sentinel.textContent = n < list.length ? '불러오는 중…' : `총 ${num(list.length)}개`;
    if (n >= list.length) io.disconnect();
  };
  const io = new IntersectionObserver((es) => es[0].isIntersecting && more(), { rootMargin: '800px' });
  more(); io.observe(sentinel);
  container._io?.disconnect(); container._io = io;
}

// ───────────── 오버레이 (뒤로가기로 닫기 지원) ─────────────
const overlays = [];
function pushOverlay(close) { overlays.push(close); history.pushState({ overlay: overlays.length }, ''); }
function popOverlay() { const close = overlays.pop(); close?.(); }
addEventListener('popstate', () => { if (overlays.length) popOverlay(); });
function closeTop() { if (overlays.length) history.back(); }

function openSheet(html, onMount) {
  const root = $('#sheet-root');
  const scrim = document.createElement('div'); scrim.className = 'scrim';
  const sheet = document.createElement('div'); sheet.className = 'sheet';
  sheet.innerHTML = `<div class="grab"></div>${html}`;
  root.append(scrim, sheet);
  const close = () => { scrim.classList.add('out'); sheet.classList.add('out'); setTimeout(() => { scrim.remove(); sheet.remove(); }, 280); };
  scrim.onclick = closeTop;
  // 아래로 끌어서 닫기
  let y0 = null, dy = 0;
  sheet.addEventListener('touchstart', (e) => { if (sheet.scrollTop <= 0) y0 = e.touches[0].clientY; }, { passive: true });
  sheet.addEventListener('touchmove', (e) => { if (y0 == null) return; dy = Math.max(0, e.touches[0].clientY - y0); sheet.style.transform = `translate(-50%, ${dy}px)`; sheet.style.animation = 'none'; }, { passive: true });
  sheet.addEventListener('touchend', () => {
    if (y0 == null) return; y0 = null;
    if (dy > 110) closeTop(); else { sheet.style.transition = 'transform .6s var(--spring)'; sheet.style.transform = 'translate(-50%, 0)'; }
    dy = 0;
  });
  pushOverlay(close);
  onMount?.(sheet);
  return sheet;
}

// ───────────── 게임 상세 시트 ─────────────
async function openGame(key) {
  const g = getGame(key);
  if (!g) return toast('게임을 찾을 수 없어요.');
  const st = state.stats[key];
  const fav = state.favorites.includes(key);
  const hero = g.thumb ? `<img src="${esc(g.thumb)}" alt="" referrerpolicy="no-referrer" />` : `<div class="placeholder-thumb">${initials(g.title)}</div>`;
  openSheet(`
    <div class="hero">${hero}</div>
    <h2>${esc(g.title)}</h2>
    <div class="meta"><span>${esc(catLabel(g.category))}</span>${g.offline ? '<span style="background:var(--good);color:#052e1f">오프라인 플레이 가능</span>' : '<span>온라인 게임</span>'}
      ${st ? `<span>${num(st.plays)}회 플레이</span><span>${fmtTime(st.seconds)}</span>` : ''}${st?.best != null ? `<span>최고 ${num(st.best)}점</span>` : ''}
      ${g.ownerName ? `<span>by ${esc(g.ownerName)}</span>` : ''}</div>
    ${g.desc ? `<p class="desc">${esc(g.desc)}${g.desc.length >= 140 ? '…' : ''}</p>` : ''}
    ${g.tags && !g.offline ? `<p class="note">#${esc(g.tags.split(',').map((t) => t.trim()).filter(Boolean).join(' #'))}</p>` : ''}
    <div class="actions">
      <button class="btn press" id="g-play">${g.community && !g.offline ? ICON.download + ' 저장하고 플레이' : ICON.play + ' 플레이'}</button>
      <button class="round press ${fav ? 'on' : ''}" id="g-fav" aria-label="즐겨찾기">${ICON.heart}</button>
      <button class="round press" id="g-rank" aria-label="랭킹">${ICON.trophy}</button>
    </div>
    ${g.offline ? '<button class="btn danger block press" id="g-del" style="margin-top:12px">기기에서 삭제</button>' : ''}
    <div id="g-board"></div>`, (sheet) => {
    $('#g-play', sheet).onclick = async () => {
      if (g.community && !g.offline) { await downloadCommunity(g); return; }
      closeTop(); setTimeout(() => play(key), 180);
    };
    $('#g-fav', sheet).onclick = async (e) => {
      const on = await toggleFavorite(key);
      e.currentTarget.classList.toggle('on', on);
      toast(on ? '즐겨찾기에 추가했어요 ♥' : '즐겨찾기에서 뺐어요');
      refreshCurrent();
    };
    $('#g-rank', sheet).onclick = async () => {
      const box = $('#g-board', sheet);
      box.innerHTML = '<div class="card-box"><h3>이 게임 랭킹</h3><p class="note">불러오는 중…</p></div>';
      try {
        const list = await cloud.topScores(key);
        box.innerHTML = `<div class="card-box"><h3>이 게임 랭킹</h3>${list.length ? boardHTML(list, '점') : '<p class="note">아직 기록이 없어요. 점수를 지원하는 게임은 플레이 후 자동으로 기록돼요. (게임 제작자는 README의 "점수 연동" 참고)</p>'}</div>`;
        box.scrollIntoView({ behavior: 'smooth' });
      } catch (err) { box.innerHTML = `<p class="note">${esc(err.message)}</p>`; }
    };
    const del = $('#g-del', sheet);
    if (del) del.onclick = async () => {
      if (!confirm(`'${g.title}'을(를) 이 기기에서 삭제할까요?`)) return;
      await deleteGame(key);
      state.offline = state.offline.filter((x) => x.key !== key);
      closeTop(); toast('삭제했어요'); refreshCurrent();
    };
  });
}

async function downloadCommunity(g) {
  if (!navigator.onLine) return toast('인터넷 연결이 필요해요.');
  toast('다운로드 중…');
  try {
    const data = await (await fetch(g.fileUrl)).blob();
    const thumb = g.thumbUrl ? await (await fetch(g.thumbUrl)).blob().catch(() => null) : await makeThumb(g.title);
    const key = 'cm:' + g.id;
    const rec = { key, title: g.title, category: g.category, desc: g.desc, kind: g.kind, data, thumb, size: data.size, addedAt: Date.now(), source: 'community', ownerName: g.ownerName };
    await saveGame(rec);
    const { data: _d, ...meta } = rec; state.offline.unshift(meta);
    closeTop(); toast('저장 완료! 이제 오프라인에서도 플레이할 수 있어요');
    setTimeout(() => play(key), 200);
  } catch (e) { toast('다운로드 실패: ' + e.message); }
}

// ───────────── 플레이어 ─────────────
async function play(key) {
  const g = getGame(key);
  if (!g) return;
  if (g.online && !navigator.onLine) return toast('오프라인 상태예요. 오프라인 게임(업로드/다운로드한 게임)만 실행할 수 있어요.', 3200);
  const root = $('#player-root');
  const el = document.createElement('div');
  el.className = 'player';
  el.innerHTML = `<div class="player-bar">
      <button class="icon-btn press" id="p-close" aria-label="닫기">${ICON.back}</button>
      <div class="title">${esc(g.title)}</div><span class="timer" id="p-time">0:00</span>
      <button class="icon-btn press" id="p-full" aria-label="전체 화면">${ICON.full}</button></div>
    <div class="loading"><div class="spinner"></div></div>`;
  const frame = document.createElement('iframe');
  frame.allow = 'autoplay; fullscreen; gamepad; accelerometer; gyroscope; clipboard-write';
  frame.setAttribute('allowfullscreen', '');
  if (g.online) {
    frame.src = g.url;
  } else {
    // 업로드 게임은 런처와 분리된 sandbox 에서 실행 (allow-same-origin 없음)
    frame.sandbox = 'allow-scripts allow-pointer-lock allow-popups allow-forms allow-modals allow-orientation-lock';
    try { const rec = await loadGame(key); frame.srcdoc = await buildSrcdoc(rec); } catch (e) { return toast('게임을 열 수 없어요: ' + e.message); }
  }
  frame.onload = () => $('.loading', el)?.remove();
  el.append(frame); root.append(el);
  const started = Date.now();
  const tick = setInterval(() => { const s = Math.floor((Date.now() - started) / 1000); $('#p-time', el).textContent = `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`; }, 1000);

  const onMsg = async (e) => {
    if (e.source !== frame.contentWindow || e.data?.type !== 'playnest:score') return;
    const score = Number(e.data.score);
    if (!Number.isFinite(score)) return;
    if (await recordScore(key, score)) toast(`🏆 최고 기록 ${num(score)}점!`);
    cloud.pushScore(key, score).catch(() => {});
  };
  addEventListener('message', onMsg);

  $('#p-close', el).onclick = closeTop;
  $('#p-full', el).onclick = () => (document.fullscreenElement ? document.exitFullscreen() : el.requestFullscreen?.().catch(() => {}));
  pushOverlay(async () => {
    clearInterval(tick); removeEventListener('message', onMsg);
    if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
    el.classList.add('out'); setTimeout(() => el.remove(), 250);
    const secs = (Date.now() - started) / 1000;
    if (secs >= 10) {
      const before = totals();
      await recordPlay(key, secs);
      const after = totals();
      toast(after.level > before.level ? `🎉 레벨 업! Lv.${after.level}` : `+${after.xp - before.xp} XP`);
      cloud.pushXP(after.xp).catch(() => {});
      refreshCurrent();
    }
  });
}

// ───────────── 화면들 ─────────────
function renderHome() {
  const recent = state.recent.map((r) => getGame(r.key)).filter(Boolean).slice(0, 20);
  const favs = state.favorites.map(getGame).filter(Boolean).slice(0, 20);
  const offline = state.offline.map(offlineToGame).slice(0, 20);
  let html = '';
  html += rowHTML('계속 플레이하기', recent, { href: '#/library?tab=recent', variant: 'square' });
  if (!state.bannerClosed) html += `<div class="banner"><div class="blob"></div>
      <button class="close press" id="banner-close" aria-label="닫기">${ICON.close}</button>
      <h3>인터넷 없이도 플레이하세요</h3><p>직접 만든 HTML5 게임을 업로드하거나 커뮤니티 게임을 저장하면 오프라인에서도 바로 실행돼요.</p>
      <a class="btn press" href="#/library?tab=offline">${ICON.download} 오프라인 게임</a></div>`;
  html += rowHTML('오늘의 추천', dailyPicks(16), { sub: `${num(catalog.games.length)}개의 게임 중에서 매일 새로 골라드려요` });
  html += rowHTML('새로 나온 게임', catalog.games.slice(0, 16), { href: '#/search?sort=new' });
  html += rowHTML('즐겨찾기', favs, { href: '#/library?tab=fav' });
  html += rowHTML('오프라인 게임', offline, { href: '#/library?tab=offline' });
  html += `<section class="section"><div class="section-head"><h2>카테고리</h2></div><div class="chips">${catalog.cats.map((c) => `<a class="chip press" href="#/search?cat=${encodeURIComponent(c)}">${esc(catLabel(c))} <small style="opacity:.6">${num(catalog.byCat.get(c).length)}</small></a>`).join('')}</div></section>`;
  for (const c of catalog.cats.slice(0, 10)) html += rowHTML(`${catLabel(c)} 게임`, catalog.byCat.get(c).slice(0, 16), { href: `#/search?cat=${encodeURIComponent(c)}` });
  view.innerHTML = html;
  $('#banner-close')?.addEventListener('click', async (e) => {
    const b = e.currentTarget.closest('.banner');
    b.style.transition = 'transform .35s ease-in, opacity .35s'; b.style.transform = 'scale(.9)'; b.style.opacity = '0';
    setTimeout(() => b.remove(), 330);
    state.bannerClosed = true; await kvSet('bannerClosed', true);
  });
}

function renderSearch(params) {
  let cat = params.get('cat') || '';
  const q0 = params.get('q') || '';
  view.innerHTML = `<div class="searchbar"><label>
      <svg viewBox="0 0 24 24" style="opacity:.6"><path d="M10.5 3a7.5 7.5 0 0 1 5.96 12.05l4.25 4.24-1.42 1.42-4.24-4.25A7.5 7.5 0 1 1 10.5 3Zm0 2a5.5 5.5 0 1 0 0 11 5.5 5.5 0 0 0 0-11Z"/></svg>
      <input id="q" type="search" placeholder="${num(catalog.games.length)}개 게임 검색" value="${esc(q0)}" autocomplete="off" /></label></div>
    <div class="chips" id="cats"><button class="chip press ${cat ? '' : 'on'}" data-cat="">전체</button>${catalog.cats.map((c) => `<button class="chip press ${c === cat ? 'on' : ''}" data-cat="${esc(c)}">${esc(catLabel(c))}</button>`).join('')}</div>
    <div id="results"></div>`;
  const input = $('#q'), results = $('#results');
  const run = () => infiniteGrid(results, search(input.value, cat));
  let t; input.oninput = () => { clearTimeout(t); t = setTimeout(run, 140); };
  $('#cats').onclick = (e) => {
    const b = e.target.closest('[data-cat]'); if (!b) return;
    cat = b.dataset.cat;
    $('#cats').querySelectorAll('.chip').forEach((x) => x.classList.toggle('on', x === b));
    history.replaceState(null, '', `#/search${cat ? '?cat=' + encodeURIComponent(cat) : ''}`);
    run();
  };
  run();
  $('#cats .chip.on')?.scrollIntoView({ inline: 'center', block: 'nearest' });
  if (!cat && !q0 && matchMedia('(pointer:fine)').matches) input.focus();
}

function segHTML(tabs, cur) {
  return `<div class="seg" id="seg">${tabs.map(([id, label]) => `<button data-tab="${id}" class="${id === cur ? 'on' : ''}">${label}</button>`).join('')}<i class="pill"></i></div>`;
}
function placePill(seg) {
  const on = seg.querySelector('button.on'), pill = seg.querySelector('.pill');
  if (on) { pill.style.left = on.offsetLeft + 'px'; pill.style.width = on.offsetWidth + 'px'; }
}

async function renderLibrary(params) {
  const tab = params.get('tab') || 'recent';
  const tabs = [['recent', '최근'], ['fav', '즐겨찾기'], ['offline', '오프라인'], ['community', '커뮤니티']];
  view.innerHTML = `${segHTML(tabs, tab)}
    <div style="padding:6px 20px 0;display:flex;gap:10px;flex-wrap:wrap"><button class="btn press" id="up-btn">${ICON.upload} 게임 업로드</button></div>
    <div id="lib"></div>`;
  const seg = $('#seg'); requestAnimationFrame(() => placePill(seg));
  seg.onclick = (e) => { const b = e.target.closest('button[data-tab]'); if (b) location.hash = `#/library?tab=${b.dataset.tab}`; };
  $('#up-btn').onclick = openUpload;
  const lib = $('#lib');
  if (tab === 'recent') infiniteGrid(lib, state.recent.map((r) => getGame(r.key)).filter(Boolean), '<div class="empty"><b>아직 플레이한 게임이 없어요</b>홈에서 마음에 드는 게임을 골라 보세요.<br><a class="btn press" href="#/home">게임 둘러보기</a></div>');
  if (tab === 'fav') infiniteGrid(lib, state.favorites.map(getGame).filter(Boolean), '<div class="empty"><b>즐겨찾기가 비어 있어요</b>게임 화면의 ♥ 버튼을 눌러 추가하세요.</div>');
  if (tab === 'offline') {
    const size = state.offline.reduce((a, g) => a + (g.size || 0), 0);
    infiniteGrid(lib, state.offline.map(offlineToGame), `<div class="empty"><b>오프라인 게임이 없어요</b>.html 또는 .zip 게임을 업로드하거나, 커뮤니티 게임을 저장하면 인터넷 없이 플레이할 수 있어요.</div>`);
    if (state.offline.length) lib.insertAdjacentHTML('afterbegin', `<p class="sub" style="margin:10px 0">${state.offline.length}개 · ${(size / 1048576).toFixed(1)}MB 사용 중</p>`);
  }
  if (tab === 'community') {
    if (cloud.mode === 'local') { lib.innerHTML = '<div class="empty"><b>커뮤니티는 클라우드 모드에서 열려요</b>Firebase 설정을 넣으면 다른 사람이 올린 게임을 받아서 플레이하고, 내 게임도 공개할 수 있어요. (README 참고)</div>'; return; }
    lib.innerHTML = '<p class="sub" style="margin:14px 0">불러오는 중…</p>';
    try {
      const list = await cloud.listCommunity();
      const games = list.map((d) => {
        const g = { key: 'cmr:' + d.id, id: d.id, title: d.title, category: d.category, desc: d.desc, thumb: d.thumbUrl, thumbUrl: d.thumbUrl, fileUrl: d.fileUrl, kind: d.kind, ownerName: d.ownerName, community: true, online: true };
        const local = state.offline.find((o) => o.key === 'cm:' + d.id);
        if (local) return offlineToGame(local);
        communityCache.set(g.key, g); return g;
      });
      infiniteGrid(lib, games, '<div class="empty"><b>아직 공개된 게임이 없어요</b>첫 번째로 게임을 업로드해 보세요!</div>');
    } catch (e) { lib.innerHTML = `<div class="empty"><b>불러오지 못했어요</b>${esc(e.message)}</div>`; }
  }
}

function openUpload() {
  const cats = catalog.cats.filter((c) => c !== 'Other');
  openSheet(`<h2>게임 업로드</h2><p class="note" style="margin-top:0">HTML5 게임 한 개(.html) 또는 index.html 이 들어 있는 .zip 을 올리면 기기에 저장되어 오프라인으로 실행돼요.</p>
    <label class="drop press" id="drop"><input type="file" id="u-file" accept=".html,.htm,.zip" hidden />${ICON.upload}<span id="u-fname">파일을 선택하거나 여기로 끌어다 놓으세요</span></label>
    <label class="field"><span>제목</span><input id="u-title" maxlength="60" placeholder="게임 이름" /></label>
    <label class="field"><span>카테고리</span><select id="u-cat">${cats.map((c) => `<option value="${esc(c)}">${esc(catLabel(c))}</option>`).join('')}</select></label>
    <label class="field"><span>설명 (선택)</span><textarea id="u-desc" rows="2" maxlength="300"></textarea></label>
    <label class="field"><span>썸네일 이미지 (선택)</span><input type="file" id="u-thumb" accept="image/*" /></label>
    <label class="check"><input type="checkbox" id="u-pub" ${cloud.mode === 'local' ? 'disabled' : ''} /> 커뮤니티에 공개하기 ${cloud.mode === 'local' ? '(클라우드 모드 필요)' : ''}</label>
    <button class="btn block press" id="u-save" disabled>저장하기</button>
    <p class="note">본인이 만들었거나 배포 권한이 있는 게임만 올려 주세요.</p>`, (sheet) => {
    let file = null;
    const fileInput = $('#u-file', sheet), drop = $('#drop', sheet), save = $('#u-save', sheet);
    const pick = async (f) => {
      if (!f) return;
      if (!/\.(html?|zip)$/i.test(f.name)) return toast('.html 또는 .zip 파일만 올릴 수 있어요.');
      if (f.size > 300 * 1048576) return toast('300MB 이하 파일만 올릴 수 있어요.');
      try { if (/\.zip$/i.test(f.name)) { const info = await inspectZip(f); $('#u-fname', sheet).textContent = `${f.name} · 파일 ${info.count}개 · 시작: ${info.entry}`; } else $('#u-fname', sheet).textContent = f.name; }
      catch (e) { return toast(e.message); }
      file = f; drop.classList.add('has'); save.disabled = false;
      const t = $('#u-title', sheet); if (!t.value) t.value = f.name.replace(/\.(html?|zip)$/i, '').replace(/[-_]+/g, ' ');
    };
    fileInput.onchange = () => pick(fileInput.files[0]);
    drop.ondragover = (e) => { e.preventDefault(); drop.classList.add('has'); };
    drop.ondrop = (e) => { e.preventDefault(); pick(e.dataTransfer.files[0]); };
    save.onclick = async () => {
      const title = $('#u-title', sheet).value.trim() || '이름 없는 게임';
      const meta = { title, category: $('#u-cat', sheet).value, desc: $('#u-desc', sheet).value.trim(), kind: /\.zip$/i.test(file.name) ? 'zip' : 'html' };
      const thumb = $('#u-thumb', sheet).files[0] || (await makeThumb(title));
      save.disabled = true; save.textContent = '저장 중…';
      try {
        const key = 'up:' + crypto.randomUUID();
        const rec = { key, ...meta, data: file, thumb, size: file.size, addedAt: Date.now(), source: 'upload' };
        await saveGame(rec);
        const { data, ...m } = rec; state.offline.unshift(m);
        if ($('#u-pub', sheet).checked) { save.textContent = '커뮤니티에 올리는 중…'; await cloud.publishGame(meta, file, thumb); toast('커뮤니티에 공개했어요!'); }
        else toast('저장했어요! 오프라인에서도 플레이할 수 있어요');
        closeTop(); location.hash = '#/library?tab=offline'; refreshCurrent();
      } catch (e) { toast('실패: ' + e.message); save.disabled = false; save.textContent = '저장하기'; }
    };
  });
}

function boardHTML(list, unit) {
  const me = cloud.user?.uid || 'guest';
  return `<ol class="board">${list.map((e, i) => `<li class="${e.uid === me ? 'me' : ''}" style="--i:${Math.min(i, 15)}"><span class="rk">${i + 1}</span>${avatarHTML(e)}<span class="nm">${esc(e.name || '플레이어')}</span><span class="sc">${num(e.score)} ${unit}</span></li>`).join('')}</ol>`;
}

async function renderRank(params) {
  const tab = params.get('tab') || 'all';
  view.innerHTML = `${segHTML([['all', '전체 랭킹'], ['mine', '내 기록']], tab)}<div class="wrap" id="rk"></div>`;
  const seg = $('#seg'); requestAnimationFrame(() => placePill(seg));
  seg.onclick = (e) => { const b = e.target.closest('button[data-tab]'); if (b) location.hash = `#/rank?tab=${b.dataset.tab}`; };
  const box = $('#rk');
  if (tab === 'mine') {
    const rows = Object.entries(state.stats).map(([k, s]) => ({ g: getGame(k), ...s })).filter((r) => r.g).sort((a, b) => b.seconds - a.seconds);
    box.innerHTML = rows.length ? `<div class="card-box"><h3>많이 플레이한 게임</h3><ol class="board">${rows.slice(0, 50).map((r, i) => `<li style="--i:${Math.min(i, 15)}" data-game="${esc(r.g.key)}" class="press"><span class="rk">${i + 1}</span><span class="avatar" style="border-radius:10px;${r.g.thumb ? `background-image:url('${esc(r.g.thumb)}')` : ''}"></span><span class="nm">${esc(r.g.title)}</span><span class="sc">${fmtTime(r.seconds)}${r.best != null ? ` · ${num(r.best)}점` : ''}</span></li>`).join('')}</ol></div>`
      : '<div class="empty"><b>아직 기록이 없어요</b>게임을 10초 이상 플레이하면 기록돼요.</div>';
    return;
  }
  const t = totals();
  box.innerHTML = `<div class="card-box"><h3>XP 랭킹 ${cloud.mode === 'local' ? '<small class="note">(이 기기)</small>' : ''}</h3><p class="note" style="margin-top:-4px">플레이 1분 = 10XP, 게임 1판 = 5XP · 내 XP ${num(t.xp)}</p><div id="xp-board"><p class="note">불러오는 중…</p></div></div>`;
  try {
    await cloud.pushXP(t.xp).catch(() => {});
    const list = await cloud.topXP();
    $('#xp-board').innerHTML = list.length ? boardHTML(list, 'XP') : '<p class="note">아직 아무도 없어요. 첫 번째가 되어 보세요!</p>';
  } catch (e) { $('#xp-board').innerHTML = `<p class="note">${esc(e.message)}</p>`; }
}

function renderMe() {
  const u = cloud.user;
  const t = totals();
  const stats = `<div class="stats">${[['레벨', 'Lv.' + t.level], ['XP', num(t.xp)], ['플레이', num(t.plays) + '회'], ['플레이 시간', fmtTime(t.seconds)]].map(([k, v], i) => `<div class="stat" style="--i:${i}"><b>${v}</b><span>${k}</span></div>`).join('')}</div>
    <div class="xpbar"><i style="width:${Math.max(3, t.progress * 100)}%"></i></div>`;
  const settings = `<div class="card-box"><h3>설정</h3>
    <button class="list-btn press" id="s-refresh"><span>게임 목록 새로고침</span><small>${num(catalog.games.length)}개</small></button>
    <div class="list-btn"><span>데이터 모드</span><small>${cloud.mode === 'cloud' ? '클라우드 (Firebase)' : '로컬 (이 기기에만 저장)'}</small></div>
    <div class="list-btn"><span>저장 공간</span><small id="s-storage">계산 중…</small></div>
    <button class="list-btn press" id="s-reset"><span style="color:#fda4af">플레이 기록 초기화</span><small></small></button></div>
    <div class="card-box"><h3>정보</h3><p class="note" style="margin:0">PlayNest v1.0.0 · 게임 목록은 GameMonetize 퍼블리셔 피드에서 제공되며 각 게임의 권리는 해당 개발사에 있습니다. 온라인 게임에는 제공사 광고가 나올 수 있어요.</p></div>`;
  if (u) {
    view.innerHTML = `<div class="wrap"><div class="profile">${avatarHTML(u)}<div style="flex:1;min-width:0"><h3>${esc(u.name)}</h3><p>${esc(u.email || '')} · ${u.provider === 'google.com' ? '구글 계정' : u.provider === 'local' ? '로컬 계정' : '이메일 계정'}</p></div>
      <button class="btn ghost press" id="logout">로그아웃</button></div>${stats}${settings}</div>`;
    $('#logout').onclick = async () => { await cloud.signOut(); toast('로그아웃했어요'); };
  } else {
    view.innerHTML = `<div class="wrap"><div class="profile">${avatarHTML({ name: 'G' })}<div><h3>게스트</h3><p>로그인하면 랭킹에 이름이 올라가고 기록이 계정에 저장돼요.</p></div></div>${stats}
      <div class="card-box" id="auth-box">${segHTML([['in', '로그인'], ['up', '회원가입']], 'in')}
        <form id="auth-form"><label class="field" id="f-name" hidden><span>닉네임</span><input name="name" maxlength="20" autocomplete="nickname" /></label>
        <label class="field"><span>이메일</span><input name="email" type="email" required autocomplete="email" /></label>
        <label class="field"><span>비밀번호</span><input name="password" type="password" required minlength="6" autocomplete="current-password" /></label>
        <button class="btn block press" id="auth-submit">로그인</button></form>
        <button class="btn ghost block press" id="forgot" style="margin-top:8px">비밀번호를 잊었어요</button>
        <div class="or">또는</div>
        <button class="btn google block press" id="google">${ICON.google} Google로 계속하기</button>
        ${cloud.mode === 'local' ? '<p class="note">지금은 로컬 모드예요: 이메일 계정은 이 기기에만 저장되고, 구글 로그인은 Firebase 설정 후 사용할 수 있어요.</p>' : ''}
      </div>${settings}</div>`;
    let signup = false;
    const seg = $('#auth-box .seg'); requestAnimationFrame(() => placePill(seg));
    seg.onclick = (e) => {
      const b = e.target.closest('button[data-tab]'); if (!b) return; e.preventDefault();
      signup = b.dataset.tab === 'up';
      seg.querySelectorAll('button').forEach((x) => x.classList.toggle('on', x === b)); placePill(seg);
      $('#f-name').hidden = !signup; $('#auth-submit').textContent = signup ? '가입하기' : '로그인';
    };
    $('#auth-form').onsubmit = async (e) => {
      e.preventDefault();
      const f = new FormData(e.target); const btn = $('#auth-submit'); btn.disabled = true;
      try {
        if (signup) await cloud.signUpEmail(f.get('email'), f.get('password'), f.get('name'));
        else await cloud.signInEmail(f.get('email'), f.get('password'));
        toast(signup ? '가입 완료! 환영해요 🎉' : '로그인했어요');
      } catch (err) { toast(err.message, 3200); btn.disabled = false; }
    };
    $('#forgot').onclick = async () => {
      const email = $('#auth-form').email.value;
      if (!email) return toast('이메일을 먼저 입력해 주세요.');
      try { await cloud.resetPassword(email); toast('비밀번호 재설정 메일을 보냈어요.'); } catch (err) { toast(err.message, 3200); }
    };
    $('#google').onclick = async () => { try { await cloud.signInGoogle(); toast('구글 계정으로 로그인했어요'); } catch (err) { toast(err.message, 3600); } };
  }
  $('#s-refresh').onclick = async () => {
    if (!navigator.onLine) return toast('인터넷 연결이 필요해요.');
    try { const n = await refreshCatalog(); toast(n ? `새 게임 ${n}개를 추가했어요!` : '이미 최신 목록이에요'); renderMe(); } catch (e) { toast('새로고침 실패: ' + e.message); }
  };
  $('#s-reset').onclick = async () => {
    if (!confirm('플레이 기록, 최근 목록, 즐겨찾기를 모두 지울까요? (업로드한 게임은 남아요)')) return;
    Object.assign(state, { recent: [], favorites: [], stats: {} });
    await Promise.all([kvSet('recent', []), kvSet('favorites', []), kvSet('stats', {})]);
    toast('초기화했어요'); renderMe();
  };
  navigator.storage?.estimate?.().then((e) => { const el = $('#s-storage'); if (el) el.textContent = `${(e.usage / 1048576).toFixed(1)}MB 사용`; });
}

// ───────────── 알림 ─────────────
async function openNotes() {
  const notes = await kvGet('notes', []);
  $('#btn-bell .dot').hidden = true; kvSet('notesSeen', Date.now());
  openSheet(`<h2>알림</h2>${notes.length ? `<div>${notes.slice(0, 30).map((n) => `<div class="list-btn"><span>${esc(n.text)}</span><small>${new Date(n.t).toLocaleDateString('ko-KR')}</small></div>`).join('')}</div>` : '<p class="note">새 알림이 없어요.</p>'}`);
}
async function addNote(text) {
  const notes = await kvGet('notes', []);
  await kvSet('notes', [{ text, t: Date.now() }, ...notes].slice(0, 50));
  $('#btn-bell .dot').hidden = false;
}

// ───────────── 라우터 ─────────────
let current = 'home';
function route() {
  const [path, qs] = (location.hash.slice(2) || 'home').split('?');
  const params = new URLSearchParams(qs || '');
  current = path;
  document.querySelectorAll('.tabbar a').forEach((a) => a.classList.toggle('on', a.dataset.tab === path));
  view.classList.remove('view-enter'); void view.offsetWidth; view.classList.add('view-enter');
  scrollTo({ top: 0 });
  ({ home: renderHome, search: renderSearch, library: renderLibrary, rank: renderRank, me: renderMe }[path] || renderHome)(params);
}
function refreshCurrent() {
  const y = scrollY;
  const [path, qs] = (location.hash.slice(2) || 'home').split('?');
  if (path === 'search') return; // 검색 화면은 입력 상태 유지
  ({ home: renderHome, library: renderLibrary, rank: renderRank, me: renderMe }[path] || renderHome)(new URLSearchParams(qs || ''));
  scrollTo({ top: y });
}
addEventListener('hashchange', () => { while (overlays.length) overlays.pop()?.(); route(); });

document.addEventListener('click', (e) => {
  const card = e.target.closest('[data-game]');
  if (card) { e.preventDefault(); openGame(card.dataset.game); }
});
$('#btn-me').onclick = () => (location.hash = '#/me');
$('#btn-bell').onclick = openNotes;
// 데스크톱: 휠로 가로 줄 스크롤
document.addEventListener('wheel', (e) => {
  const row = e.target.closest('.row');
  if (row && Math.abs(e.deltaY) > Math.abs(e.deltaX) && !e.shiftKey) {
    const max = row.scrollWidth - row.clientWidth;
    if ((e.deltaY > 0 && row.scrollLeft < max) || (e.deltaY < 0 && row.scrollLeft > 0)) { e.preventDefault(); row.scrollLeft += e.deltaY; }
  }
}, { passive: false });
addEventListener('offline', () => toast('오프라인이에요. 오프라인 게임은 계속 플레이할 수 있어요.', 3000));
addEventListener('online', () => toast('다시 온라인이에요!'));

// ───────────── 시작 ─────────────
(async function start() {
  view.innerHTML = `<div class="row" style="margin-top:24px">${'<div class="card wide"><div class="thumb skeleton"></div></div>'.repeat(6)}</div>`;
  await loadState();
  await loadCatalog();
  cloud.onUser((u) => {
    $('#top-avatar').outerHTML = avatarHTML(u || { name: 'G' }).replace('class="avatar ', 'id="top-avatar" class="avatar ');
    if (current === 'me' || current === 'rank') refreshCurrent();
  });
  cloud.initAuth().catch((e) => console.warn('auth', e));
  route();
  // 새 게임 확인 (하루 1번)
  const last = await kvGet('lastRefresh', 0);
  if (navigator.onLine && Date.now() - last > 864e5) {
    refreshCatalog().then(async (n) => { await kvSet('lastRefresh', Date.now()); if (n) addNote(`새 게임 ${n}개가 추가됐어요!`); }).catch(() => {});
  }
  const notes = await kvGet('notes', []); const seen = await kvGet('notesSeen', 0);
  if (notes.some((n) => n.t > seen)) $('#btn-bell .dot').hidden = false;
})();
