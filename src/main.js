import './style.css';
import { state, save, today, loadState, totals, recordPlay, recordScore, toggleFavorite, rate, checkIn, saveGame, loadGame, deleteGame, kvGet, kvSet, kvAll, DEFAULT_SETTINGS } from './store.js';
import { catalog, loadCatalog, refreshCatalog, dailyPicks, search, catLabel } from './catalog.js';
import * as cloud from './cloud.js';
import { packFromZip, packFromFiles, packFromHtml, packFromRecord, packToZip, mountPackage, makeThumb, SHIM_DOC } from './runner.js';
import { isAndroid, isDesktopApp, adBlockSupported, setAdBlock, setImmersive, setOrientation, keepAwake, openExternal, fetchText, webglInfo } from './native.js';
import * as F from './features.js';
import { $, $$, esc, num, fmtTime, icon, ICON, ACCENTS, applyTheme, sfx, haptic, toast, achievementToast, openSheet, pushOverlay, closeTop, dropOverlays, overlayCount, confetti, installInteractions } from './ui.js';

const view = $('#view');
const CAT_ICON = { Puzzle: 'extension', Arcade: 'videogame_asset', Hypercasual: 'toys', Girls: 'checkroom', Racing: 'sports_motorsports', Adventure: 'explore', Shooting: 'target', Action: 'swords', Sports: 'sports_basketball', Clicker: 'touch_app', Boys: 'sports_mma', Multiplayer: 'groups', Stickman: 'accessibility_new', '3D': 'view_in_ar', Cooking: 'skillet', Soccer: 'sports_soccer', 'Baby Hazel': 'child_care', Bejeweled: 'diamond', '2 Player': 'stadia_controller', '.IO': 'language', AI: 'smart_toy', Other: 'casino' };
const catEmoji = (c) => icon(CAT_ICON[c] || 'casino');
const catHue = (c) => [...c].reduce((a, ch) => (a * 31 + ch.charCodeAt(0)) % 360, 7);
const AVATAR_EMOJI = ['😎', '🦊', '🐱', '🐼', '🐸', '🦄', '🐙', '👾', '🤖', '👻', '🐯', '🐧', '🦖', '🍕', '🚀', '⚡'];
const AVATAR_COLORS = [['#16a34a', '#9be15d'], ['#7c5cff', '#ec4899'], ['#f97316', '#facc15'], ['#10b981', '#22d3ee'], ['#3b82f6', '#a855f7'], ['#ef4444', '#f472b6'], ['#0f172a', '#475569']];

// ───────────── 프로필 / 아바타 ─────────────
const displayName = () => state.profile.nickname || cloud.user?.name || '게스트';
function myAvatar() {
  const [a, b] = AVATAR_COLORS[state.profile.color || 0];
  if (state.profile.emoji) return { emoji: state.profile.emoji, bg: a };
  if (cloud.user?.photo) return { photo: cloud.user.photo };
  return { name: displayName(), bg: a };
}
const profileInfo = () => { const a = myAvatar(); return { name: displayName(), photo: a.photo || null, emoji: a.emoji || null, bg: a.bg || null }; };
function avatarHTML(u, cls = '', id = '') {
  const idA = id ? ` id="${id}"` : '';
  if (u?.photo) return `<span${idA} class="avatar ${cls}" style="background-image:url('${esc(u.photo)}')"></span>`;
  if (u?.emoji) return `<span${idA} class="avatar ${cls}" style="background:${u.bg}">${esc(u.emoji)}</span>`;
  return `<span${idA} class="avatar ${cls}"${u?.bg ? ` style="background:${u.bg}"` : ''}>${esc(((u?.name || 'G').trim()[0] || 'G').toUpperCase())}</span>`;
}

// ───────────── 게임 조회 ─────────────
const thumbCache = new Map();
const communityCache = new Map();
function offlineToGame(m) {
  if (!thumbCache.has(m.key)) thumbCache.set(m.key, m.thumbUrl || (m.thumb ? URL.createObjectURL(m.thumb) : ''));
  const base = { ...m, thumb: thumbCache.get(m.key), mine: true, search: m.title.toLowerCase() };
  // 웹 주소로 추가한 게임: 인터넷으로 실행
  if (m.kind === 'url') return { ...base, online: true, offline: false, link: true, tags: '' };
  return { ...base, online: false, offline: true, tags: m.source === 'community' ? '커뮤니티' : '업로드' };
}
function getGame(key) {
  if (catalog.byKey.has(key)) return catalog.byKey.get(key);
  const off = state.offline.find((g) => g.key === key);
  if (off) return offlineToGame(off);
  return communityCache.get(key) || null;
}
const newKeys = new Set(); // 앱 실행 중 새로 추가된 게임

function cardHTML(g, variant = 'wide', i = 0, extra = '') {
  if (!g) return '';
  const fav = state.favorites.includes(g.key);
  const st = state.stats[g.key];
  const img = g.thumb ? `<img src="${esc(g.thumb)}" alt="" loading="lazy" decoding="async" referrerpolicy="no-referrer" />` : `<div class="placeholder-thumb">${esc((g.title[0] || '?').toUpperCase())}</div>`;
  const badges = (g.offline ? '<span class="badge offline">오프라인</span>' : g.link ? '<span class="badge offline">링크</span>' : newKeys.has(g.key) ? '<span class="badge new">NEW</span>' : '')
    + (fav ? `<span class="badge fav">${icon('favorite')}</span>` : '')
    + (st && variant === 'square' ? `<span class="badge played">${fmtTime(st.seconds)}</span>` : '');
  const inner = `<div class="thumb">${badges}${img}<span class="play-hint">${ICON.play}</span></div><div class="name">${esc(g.title)}</div>${variant === 'wide' || variant === 'grid-card' ? `<div class="cat">${catEmoji(g.category)} ${esc(catLabel(g.category))}</div>` : ''}`;
  if (variant === 'rank') return `<a class="card rank-card press" data-game="${esc(g.key)}" style="--i:${i}"><span class="big-num">${extra}</span><div>${inner}</div></a>`;
  return `<a class="card ${variant} press" data-game="${esc(g.key)}" style="--i:${Math.min(i, 14)}">${inner}</a>`;
}
function rowHTML(title, games, { href, sub, variant = 'wide', emoji = '', rank = false } = {}) {
  if (!games.length) return '';
  return `<section class="section">
    <div class="section-head">${emoji ? `<span class="emoji">${emoji}</span>` : ''}<h2>${esc(title)}</h2>
      <div class="head-r">${href ? `<a class="more press" href="${href}">전체 보기${ICON.chevron}</a>` : ''}<div class="scroll-btns"><button class="press" data-scroll="-1" aria-label="이전">${ICON.chevron}</button><button class="press" data-scroll="1" aria-label="다음">${ICON.chevron}</button></div></div></div>
    ${sub ? `<p class="sub">${esc(sub)}</p>` : ''}
    <div class="row">${games.map((g, i) => (rank ? cardHTML(g, 'rank', i, i + 1) : cardHTML(g, variant, i))).join('')}</div></section>`;
}

function infiniteGrid(container, list, emptyHTML) {
  container._io?.disconnect();
  container.innerHTML = '';
  if (!list.length) { container.innerHTML = emptyHTML || emptyBox(`${icon('search')}`, '결과가 없어요', '다른 검색어나 카테고리를 골라 보세요.'); return; }
  const grid = document.createElement('div'); grid.className = 'grid';
  const sentinel = document.createElement('div'); sentinel.className = 'sentinel';
  container.append(grid, sentinel);
  let n = 0;
  const io = new IntersectionObserver((es) => es[0].isIntersecting && more(), { rootMargin: '900px' });
  const more = () => {
    const chunk = list.slice(n, n + 48);
    grid.insertAdjacentHTML('beforeend', chunk.map((g, i) => cardHTML(g, 'grid-card', i)).join(''));
    n += chunk.length;
    sentinel.textContent = n < list.length ? '불러오는 중…' : `총 ${num(list.length)}개`;
    if (n >= list.length) io.disconnect();
  };
  more(); io.observe(sentinel); container._io = io;
}
const emptyBox = (emoji, title, text, btn = '') => `<div class="empty"><span class="big">${emoji}</span><b>${esc(title)}</b>${esc(text)}${btn ? `<br>${btn}` : ''}</div>`;

function segHTML(tabs, cur, id = 'seg') {
  return `<div class="seg" id="${id}">${tabs.map(([tid, label]) => `<button data-tab="${tid}" class="${tid === cur ? 'on' : ''}">${label}</button>`).join('')}<i class="pill"></i></div>`;
}
function placePill(seg) {
  const on = seg.querySelector('button.on'), pill = seg.querySelector('.pill');
  if (on) { pill.style.left = on.offsetLeft + 'px'; pill.style.width = on.offsetWidth + 'px'; }
}
function mountSeg(seg, onPick) {
  requestAnimationFrame(() => placePill(seg));
  seg.onclick = (e) => {
    const b = e.target.closest('button[data-tab]'); if (!b) return;
    e.preventDefault(); sfx.tab();
    seg.querySelectorAll('button').forEach((x) => x.classList.toggle('on', x === b)); placePill(seg);
    onPick(b.dataset.tab);
  };
}

// ───────────── 보상 처리 (업적/미션/레벨) ─────────────
async function afterProgress(beforeLevel, ctx) {
  const got = await F.checkAchievements(ctx);
  got.forEach((a, i) => setTimeout(() => achievementToast(a), 600 + i * 1400));
  const t = totals();
  if (t.level > beforeLevel) setTimeout(() => { confetti(); sfx.success(); toast(`레벨 업! Lv.${t.level}`, 2800, { icon: 'celebration' }); }, 200);
  const ready = F.todaysMissions().filter((m) => m.done && !m.claimed);
  if (ready.length) $('#btn-bell .dot').hidden = false;
  cloud.pushXP(t.xp, profileInfo()).catch(() => {});
  updateChrome();
}

// ───────────── 게임 화면 (팝업이 아닌 독립 화면: #/game?k=...) ─────────────
function openGame(key) { location.hash = `#/game?k=${encodeURIComponent(key)}`; }
function goBack() { if (navDepth > 0) history.back(); else location.hash = '#/home'; }

function renderGame(params) {
  const key = params.get('k') || '';
  const g = getGame(key);
  if (!g) { view.innerHTML = emptyBox(icon('search'), '게임을 찾을 수 없어요', '목록에서 삭제되었을 수 있어요.', '<a class="btn press" href="#/home">홈으로</a>'); return; }
  const st = state.stats[key];
  const fav = state.favorites.includes(key);
  const r = state.ratings[key] || 0;
  const inColl = state.collections.some((c) => c.keys.includes(key));
  const art = g.thumb ? `<img src="${esc(g.thumb)}" alt="" referrerpolicy="no-referrer" />` : `<div class="placeholder-thumb">${esc(g.title[0] || '?')}</div>`;
  const tags = g.tags && !g.offline ? g.tags.split(',').map((t) => t.trim()).filter((t) => t && !/^html5?$|^mobile$/i.test(t)).slice(0, 8) : [];
  const needsDownload = g.community && !g.offline && g.kind !== 'url';
  const playLabel = needsDownload ? `${icon('download')} 저장하고 플레이` : `${icon('play_arrow')} 플레이`;
  view.innerHTML = `<div class="game-page">
    <div class="game-top"><button class="btn ghost sm press" id="g-back">${icon('arrow_back')} 뒤로</button>
      <span class="crumb">${catEmoji(g.category)} <a href="#/search?cat=${encodeURIComponent(g.category)}">${esc(catLabel(g.category))}</a></span></div>
    <section class="game-hero">
      <div class="hero-bg" style="background-image:url('${esc(g.thumb || '')}')"></div>
      <div class="game-art">${art}<button class="big-play press" id="g-big" aria-label="플레이">${icon('play_arrow')}</button></div>
      <div class="game-info">
        <span class="kicker">${catEmoji(g.category)} ${esc(catLabel(g.category))} · ${g.offline ? `${icon('inventory_2')} 오프라인${g.engine ? ' · ' + esc(g.engine) : ''}` : g.link ? `${icon('link')} 웹 링크` : `${icon('public')} 온라인`}</span>
        <h1>${esc(g.title)}</h1>
        <div class="meta">${st ? `<span>${icon('sports_esports')} ${num(st.plays)}회 플레이</span><span>${icon('timer')} ${fmtTime(st.seconds)}</span>` : `<span>${icon('kid_star')} 처음 해봐요</span>`}
          ${st?.best != null ? `<span>${icon('trophy')} 최고 ${num(st.best)}점</span>` : ''}${g.ownerName ? `<span>${icon('person')} ${esc(g.ownerName)}</span>` : ''}${g.w && g.h ? `<span>${icon(g.w >= g.h ? 'fullscreen' : 'grid_view')} ${g.w >= g.h ? '가로' : '세로'} 화면</span>` : ''}</div>
        ${g.desc ? `<p class="desc">${esc(g.desc)}${g.desc.length >= 140 ? '…' : ''}</p>` : ''}
        <div class="game-actions">
          <button class="btn big press" id="g-play">${playLabel}</button>
          <button class="round glass press ${fav ? 'on' : ''}" id="g-fav" title="즐겨찾기">${icon('favorite')}</button>
          <button class="round glass up press ${r === 1 ? 'on' : ''}" id="g-up" title="좋아요">${icon('thumb_up')}</button>
          <button class="round glass down press ${r === -1 ? 'on' : ''}" id="g-down" title="별로예요">${icon('thumb_down')}</button>
          <button class="round glass press ${inColl ? 'on' : ''}" id="g-coll" title="컬렉션에 추가">${icon('create_new_folder')}</button>
          <button class="round glass press" id="g-share" title="공유">${icon('share')}</button>
        </div>
      </div>
    </section>
    <div class="game-body">
      <div>
        ${tags.length ? `<div class="chips wrap" style="padding:18px 0 0">${tags.map((t) => `<a class="chip press" href="#/search?q=${encodeURIComponent(t)}">${icon('tag')} ${esc(t)}</a>`).join('')}</div>` : ''}
        ${!g.offline && !g.community ? `<div class="section-head" style="padding:0;margin-top:26px"><span class="emoji">${icon('grid_view')}</span><h2>비슷한 게임</h2></div><div class="grid" id="g-similar" style="padding:0"></div>` : ''}
        ${g.link ? `<p class="note" style="margin-top:20px">${icon('link')} ${esc(g.url)}</p>` : ''}
        ${g.mine ? `<button class="btn danger press" id="g-del" style="margin-top:${g.link ? 8 : 20}px">${icon('delete')} ${g.link ? '목록에서 삭제' : '기기에서 삭제'}</button>` : ''}
      </div>
      <aside>
        <div class="card-box"><h3>${icon('trophy')} 이 게임 랭킹</h3><div id="g-board"><p class="note">불러오는 중…</p></div></div>
        <div class="card-box"><h3>${icon('bar_chart')} 내 기록</h3>
          <div class="list-btn"><span class="lbl">${icon('sports_esports')} 플레이 횟수</span><b>${num(st?.plays || 0)}회</b></div>
          <div class="list-btn"><span class="lbl">${icon('timer')} 플레이 시간</span><b>${fmtTime(st?.seconds || 0)}</b></div>
          <div class="list-btn"><span class="lbl">${icon('trophy')} 최고 점수</span><b>${st?.best != null ? num(st.best) + '점' : '-'}</b></div>
          <div class="list-btn"><span class="lbl">${icon('history')} 처음 플레이</span><b>${st?.first ? new Date(st.first).toLocaleDateString('ko-KR') : '-'}</b></div></div>
      </aside>
    </div></div>`;

  const go = async () => { if (needsDownload) await downloadCommunity(g); else play(key); };
  $('#g-back').onclick = goBack;
  $('#g-play').onclick = go; $('#g-big').onclick = go;
  $('#g-fav').onclick = async (e) => {
    const before = totals().level;
    const on = await toggleFavorite(key);
    e.currentTarget.classList.toggle('on', on);
    toast(on ? '즐겨찾기에 추가했어요' : '즐겨찾기에서 뺐어요', 1800, { icon: 'favorite' });
    afterProgress(before);
  };
  const rateBtn = async (v) => {
    const before = totals().level;
    const now = await rate(key, v);
    $('#g-up').classList.toggle('on', now === 1); $('#g-down').classList.toggle('on', now === -1);
    if (now) toast(now === 1 ? '좋아요! 비슷한 게임을 더 추천해 드릴게요' : '알겠어요, 덜 추천할게요', 2000, { icon: now === 1 ? 'thumb_up' : 'thumb_down' });
    afterProgress(before);
  };
  $('#g-up').onclick = () => rateBtn(1);
  $('#g-down').onclick = () => rateBtn(-1);
  $('#g-coll').onclick = () => openCollectionPicker(key);
  $('#g-share').onclick = () => shareGame(g);
  const del = $('#g-del');
  if (del) del.onclick = async () => {
    if (!confirm(`'${g.title}'을(를) 이 기기에서 삭제할까요?`)) return;
    await deleteGame(key); kvSet('ls:' + key, null);
    state.offline = state.offline.filter((x) => x.key !== key);
    toast('삭제했어요', 1800, { icon: 'delete' }); location.hash = '#/library?tab=offline';
  };
  const sim = $('#g-similar');
  if (sim) setTimeout(() => { sim.innerHTML = F.similar(g, 12).map((o, i) => cardHTML(o, 'grid-card', i)).join(''); }, 60);
  cloud.topScores(key).then((list) => {
    const box = $('#g-board'); if (!box) return;
    box.innerHTML = list.length ? boardHTML(list, '점') : '<p class="note" style="margin:0">아직 기록이 없어요. 점수를 보내는 게임은 플레이하면 자동으로 기록돼요.</p>';
  }).catch((e) => { const box = $('#g-board'); if (box) box.innerHTML = `<p class="note">${esc(e.message)}</p>`; });
}

async function shareGame(g) {
  const url = g.url || location.href;
  const text = `Astra Games에서 '${g.title}' 해보세요!`;
  try {
    if (navigator.share) { await navigator.share({ title: g.title, text, url }); return; }
    await navigator.clipboard.writeText(`${text} ${url}`);
    toast('링크를 복사했어요', 1800, { icon: 'link' });
  } catch {}
}

function openCollectionPicker(key) {
  const g = getGame(key);
  const render = () => state.collections.map((c) => `<button class="list-btn press" data-c="${c.id}"><span class="lbl"><span class="em">${esc(c.emoji)}</span><span><b>${esc(c.name)}</b><br><small>${c.keys.length}개</small></span></span><span class="chk ${c.keys.includes(key) ? 'on' : ''}">${icon('check')}</span></button>`).join('');
  openSheet(`<h2>${icon('folder')} 컬렉션에 추가</h2><p class="note" style="margin-top:0">'${esc(g?.title || '')}'</p>
    <div class="pick-list" id="cp-list">${render() || '<p class="note">아직 컬렉션이 없어요. 아래에서 만들어 보세요.</p>'}</div>
    <div style="display:flex;gap:8px;margin-top:14px"><input id="cp-name" class="field" style="flex:1;margin:0;padding:13px 14px;border-radius:14px;background:var(--panel);border:0;outline:none" placeholder="새 컬렉션 이름" maxlength="30" />
    <button class="btn press" id="cp-new">만들기</button></div>`, (sheet) => {
    const list = $('#cp-list', sheet);
    list.onclick = async (e) => {
      const b = e.target.closest('[data-c]'); if (!b) return;
      const on = await F.toggleInCollection(b.dataset.c, key);
      b.querySelector('.chk').classList.toggle('on', on);
      toast(on ? '컬렉션에 담았어요' : '컬렉션에서 뺐어요', 1500, { icon: 'folder' });
    };
    $('#cp-new', sheet).onclick = async () => {
      const name = $('#cp-name', sheet).value.trim(); if (!name) return toast('이름을 입력해 주세요.');
      const before = totals().level;
      const c = await F.createCollection(name, ['📁', '⭐', '🔥', '🎯', '🌙', '🏆'][state.collections.length % 6]);
      await F.toggleInCollection(c.id, key);
      list.innerHTML = render(); $('#cp-name', sheet).value = '';
      toast(`'${c.name}' 컬렉션을 만들었어요`, 1800, { icon: 'kid_star' });
      afterProgress(before);
    };
  });
}

async function downloadCommunity(g) {
  if (!navigator.onLine) return toast('인터넷 연결이 필요해요.', 2000, { icon: 'wifi_off' });
  toast('다운로드 중…', 1500, { icon: '⬇️' });
  try {
    const file = await (await fetch(g.fileUrl)).blob();
    const thumb = g.thumbUrl ? await (await fetch(g.thumbUrl)).blob().catch(() => null) : await makeThumb(g.title);
    const pkg = g.kind === 'zip' ? await packFromZip(file) : await packFromHtml(file);
    const key = 'cm:' + g.id;
    const rec = { key, title: g.title, category: g.category, desc: g.desc, kind: 'pkg', entry: pkg.entry, data: pkg.files, engine: pkg.engine, thumb, size: pkg.size, addedAt: Date.now(), source: 'community', ownerName: g.ownerName };
    await saveGame(rec);
    const { data: _d, ...meta } = rec; state.offline.unshift(meta);
    toast('저장 완료! 이제 오프라인에서도 플레이할 수 있어요', 2400, { icon: 'check_circle' });
    location.hash = `#/game?k=${encodeURIComponent(key)}`;
    setTimeout(() => play(key), 300);
  } catch (e) { toast('다운로드 실패: ' + e.message); }
}

// ───────────── 플레이어 ─────────────
// 그래픽 품질: 게임이 그리는 화면 크기를 줄였다가 확대해서 보여줌 → 그려야 할 픽셀 수가 줄어 무거운 3D(Unity) 게임이 빨라짐
const QUALITY = { high: 1, balanced: 0.8, low: 0.62 };
function renderScale() {
  const q = state.settings.quality;
  if (q === 'auto') return isAndroid && devicePixelRatio > 2.2 ? 0.85 : 1;
  return QUALITY[q] || 1;
}
const autoFull = () => state.settings.autoFull ?? isAndroid;
let adHintShown = false, fsExitAt = 0;

async function play(key) {
  const g = getGame(key);
  if (!g) return;
  if (g.online && !navigator.onLine) { sfx.fail(); return toast('오프라인 상태예요. 오프라인 게임만 실행할 수 있어요.', 3200, { icon: 'wifi_off' }); }
  const root = $('#player-root');
  const el = document.createElement('div');
  el.className = 'player';
  const fav = state.favorites.includes(key);
  const landscape = g.w && g.h ? g.w >= g.h : null;
  el.innerHTML = `<div class="player-bar">
      <button class="icon-btn press" id="p-close" aria-label="닫기">${ICON.back}</button>
      <div class="title">${esc(g.title)}</div><span class="timer" id="p-time">0:00</span>
      ${isAndroid ? `<button class="icon-btn press" id="p-rotate" title="화면 회전">${icon('mobile_rotate')}</button>` : ''}
      ${g.link ? `<button class="icon-btn press" id="p-ext" title="브라우저로 열기">${icon('open_in_new')}</button>` : ''}
      <button class="icon-btn press" id="p-restart" title="다시 시작">${ICON.restart}</button>
      <button class="icon-btn press ${fav ? 'on' : ''}" id="p-fav" title="즐겨찾기">${ICON.heart}</button>
      <button class="icon-btn press" id="p-share" title="공유">${ICON.share}</button>
      <button class="icon-btn press" id="p-full" title="전체 화면 (F)">${ICON.full}</button></div>
    <div class="stage" id="p-stage"><div class="loading"><div class="spinner"></div><span id="p-msg">${catEmoji(g.category)} 게임 불러오는 중…</span></div></div>
    <button class="p-float press" id="p-exit" aria-label="전체 화면 끝내기">${icon('fullscreen_exit')}</button>`;
  const stage = $('#p-stage', el);
  const frame = document.createElement('iframe');
  frame.allow = 'autoplay; fullscreen; gamepad; accelerometer; gyroscope; clipboard-write; screen-wake-lock; xr-spatial-tracking';
  frame.setAttribute('allowfullscreen', '');
  const k = renderScale();
  if (k < 1) stage.style.setProperty('--k', k);
  stage.append(frame); root.append(el);
  document.body.classList.add('playing');
  sfx.open(); keepAwake(true);

  // ── 전체 화면: 위쪽 막대를 숨기고 게임만 꽉 차게. PC는 창도 전체 화면, Android는 상태바/내비게이션 바까지 숨기고 게임 방향으로 회전
  let full = false, fadeT;
  const exitBtn = $('#p-exit', el);
  const nudge = () => { exitBtn.classList.remove('dim'); clearTimeout(fadeT); fadeT = setTimeout(() => exitBtn.classList.add('dim'), 2500); };
  const setFull = (on) => {
    if (full === on) return; full = on;
    el.classList.toggle('full', on);
    $('#p-full', el).innerHTML = icon(on ? 'fullscreen_exit' : 'fullscreen');
    if (on) {
      if (!isAndroid && !document.fullscreenElement) el.requestFullscreen?.({ navigationUI: 'hide' }).catch(() => {});
      setImmersive(true);
      if (isAndroid && landscape != null) setOrientation(landscape ? 'landscape' : 'portrait');
      nudge();
    } else {
      fsExitAt = Date.now();
      if (document.fullscreenElement) document.exitFullscreen().catch(() => {});
      setImmersive(false); if (isAndroid) setOrientation('auto');
    }
  };
  const onFs = () => { if (!document.fullscreenElement && full && !isAndroid) setFull(false); };
  document.addEventListener('fullscreenchange', onFs);
  exitBtn.onclick = () => (exitBtn.classList.contains('dim') ? nudge() : setFull(false));
  el.addEventListener('pointerdown', (e) => { if (full && e.clientY < 80) nudge(); });
  if (autoFull()) setFull(true); // 클릭 직후에 호출해야 브라우저가 전체 화면을 허락함

  // ── 게임 로드
  let pkg = null, unmount = null;
  const done = () => $('.loading', el)?.remove();
  frame.onload = done;
  if (g.online) {
    frame.src = g.url;
    if (!g.link && !adHintShown && !(adBlockSupported && state.settings.adblock)) { adHintShown = true; setTimeout(() => toast('게임 시작 전에 광고가 나올 수 있어요. 광고가 끝나면 게임이 이어져요', 3600, { icon: 'info' }), 1500); }
  } else {
    // 업로드 게임: 런처와 분리된 sandbox 에서 실행 (allow-same-origin 없음)
    frame.sandbox = 'allow-scripts allow-pointer-lock allow-popups allow-popups-to-escape-sandbox allow-forms allow-modals allow-orientation-lock allow-downloads';
    try {
      const rec = await loadGame(key);
      if (!rec) throw new Error('저장된 파일을 찾지 못했어요');
      if (rec.kind === 'pkg') pkg = { entry: rec.entry, files: rec.data };
      else {
        // 예전 버전에서 저장한 게임은 한 번만 새 형식으로 변환
        $('#p-msg', el).textContent = '처음 한 번만 게임 파일을 정리하는 중…';
        pkg = await packFromRecord(rec);
        const up = { ...rec, kind: 'pkg', entry: pkg.entry, data: pkg.files, engine: pkg.engine, size: pkg.size };
        await saveGame(up);
        const i = state.offline.findIndex((o) => o.key === key); if (i >= 0) { const { data, ...m } = up; state.offline[i] = m; }
      }
      unmount = mountPackage(frame, pkg, { ls: await kvGet('ls:' + key, null), onSave: (d) => kvSet('ls:' + key, d) });
    } catch (e) { toast('게임을 열 수 없어요: ' + e.message, 3600, { icon: 'error' }); closeTop(); return; }
  }
  // 3D 게임에 필요한 WebGL 이 꺼져 있으면 알려 줌
  const gl = webglInfo();
  if (!gl.ok) setTimeout(() => toast('이 기기에서 WebGL(3D 그래픽)을 쓸 수 없어 Unity·3D 게임이 실행되지 않을 수 있어요. 그래픽 드라이버를 업데이트해 주세요.', 6000, { icon: 'error' }), 800);

  // 화면이 보일 때만 시간 측정 (창을 내리면 멈춤)
  let active = 0, last = Date.now();
  const tick = setInterval(() => {
    const now = Date.now(); if (!document.hidden) active += now - last; last = now;
    const s = Math.floor(active / 1000); $('#p-time', el).textContent = `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
  }, 500);

  const onMsg = async (e) => {
    if (e.source !== frame.contentWindow || e.data?.type !== 'playnest:score') return;
    const score = Number(e.data.score);
    if (!Number.isFinite(score)) return;
    if (await recordScore(key, score)) { toast(`최고 기록 ${num(score)}점!`, 2200, { icon: 'trophy' }); sfx.success(); }
    cloud.pushScore(key, score, profileInfo()).catch(() => {});
  };
  addEventListener('message', onMsg);
  const onKey = (e) => {
    if (e.key === 'Escape' && full) { setFull(false); return; }
    if ((e.key === 'f' || e.key === 'F') && !/INPUT|TEXTAREA/.test(document.activeElement?.tagName)) setFull(!full);
  };
  addEventListener('keydown', onKey);

  $('#p-close', el).onclick = closeTop;
  $('#p-full', el).onclick = () => setFull(!full);
  let rot = landscape ? 'landscape' : 'portrait';
  $('#p-rotate', el)?.addEventListener('click', () => { rot = rot === 'landscape' ? 'portrait' : 'landscape'; setOrientation(rot); toast(rot === 'landscape' ? '가로 화면' : '세로 화면', 1200, { icon: 'mobile_rotate' }); });
  $('#p-ext', el)?.addEventListener('click', () => openExternal(g.url));
  $('#p-restart', el).onclick = () => {
    if (pkg) frame.srcdoc = SHIM_DOC + `<!--${Date.now()}-->`; else frame.src = g.url;
    toast('다시 시작!', 1200, { icon: 'refresh' });
  };
  $('#p-fav', el).onclick = async (e) => { const on = await toggleFavorite(key); e.currentTarget.classList.toggle('on', on); toast(on ? '즐겨찾기 추가' : '즐겨찾기 해제', 1400, { icon: 'favorite' }); };
  $('#p-share', el).onclick = () => shareGame(g);
  const before = totals().level;
  pushOverlay(async () => {
    clearInterval(tick); clearTimeout(fadeT); removeEventListener('message', onMsg); removeEventListener('keydown', onKey);
    document.removeEventListener('fullscreenchange', onFs);
    setFull(false); keepAwake(false); unmount?.();
    document.body.classList.remove('playing');
    frame.src = 'about:blank'; // 게임을 바로 멈추고 메모리 반환
    el.classList.add('out'); setTimeout(() => el.remove(), 250); sfx.close();
    const secs = active / 1000;
    if (secs >= 10) {
      const xpBefore = totals().xp;
      await recordPlay(key, secs, g.category);
      toast(`+${totals().xp - xpBefore} XP · ${fmtTime(secs)} 플레이`, 2000, { icon: 'bolt' });
      await afterProgress(before, { hour: new Date().getHours() });
      if (secs >= 45 && state.ratings[key] === undefined) setTimeout(() => ratePrompt(key, g), 900);
      refreshCurrent();
    }
  });
}

function ratePrompt(key, g) {
  const el = document.createElement('div');
  el.className = 'toast'; el.style.pointerEvents = 'auto';
  el.innerHTML = `<span>'${esc(g.title.slice(0, 22))}' 어땠어요?</span><button class="round up press" style="width:38px;height:38px" data-v="1">${ICON.up}</button><button class="round down press" style="width:38px;height:38px" data-v="-1">${ICON.down}</button>`;
  $('#toast-root').append(el);
  const done = () => { el.classList.add('out'); setTimeout(() => el.remove(), 260); };
  el.onclick = async (e) => { const b = e.target.closest('[data-v]'); if (!b) return; const before = totals().level; await rate(key, +b.dataset.v); done(); toast('평가 고마워요!', 1400, { icon: 'sentiment_satisfied' }); afterProgress(before); };
  setTimeout(done, 6000);
}

// ───────────── 랜덤 룰렛 ─────────────
function openRoulette() {
  openSheet(`<h2>${icon('casino')} 랜덤 게임</h2><p class="note" style="margin-top:0">${num(catalog.games.length)}개 중에서 하나를 골라 드려요</p>
    <div class="chips wrap" style="padding:0" id="rl-cats"><button class="chip press on" data-cat="">전체</button>${catalog.cats.slice(0, 12).map((c) => `<button class="chip press" data-cat="${esc(c)}">${catEmoji(c)} ${esc(catLabel(c))}</button>`).join('')}</div>
    <div class="roulette"><div class="reel" id="rl-reel"></div></div>
    <div class="actions" style="margin-top:0"><button class="btn big press" id="rl-spin">${icon('casino')} 돌리기</button><button class="btn ghost big press" id="rl-play" disabled>${ICON.play} 플레이</button></div>`, (sheet) => {
    let cat = '', picked = null, spinning = false;
    const reel = $('#rl-reel', sheet);
    const pool = () => (cat ? catalog.byCat.get(cat) : catalog.games);
    const rnd = () => { const p = pool(); return p[Math.floor(Math.random() * p.length)]; };
    const fill = () => { const items = Array.from({ length: 30 }, rnd); reel.innerHTML = items.map((g, i) => cardHTML(g, 'grid-card', 0)).join(''); return items; };
    fill(); reel.style.transform = 'translateX(0)';
    $('#rl-cats', sheet).onclick = (e) => { const b = e.target.closest('[data-cat]'); if (!b) return; cat = b.dataset.cat; $$('#rl-cats .chip', sheet).forEach((x) => x.classList.toggle('on', x === b)); };
    $('#rl-spin', sheet).onclick = () => {
      if (spinning) return; spinning = true;
      const items = fill(); picked = items[25];
      reel.style.transition = 'none'; reel.style.transform = 'translateX(0)';
      const w = 212, box = reel.parentElement.clientWidth;
      const target = -(25 * w - box / 2 + 100);
      requestAnimationFrame(() => requestAnimationFrame(() => {
        reel.style.transition = 'transform 3.2s cubic-bezier(.12,.75,.15,1.02)';
        reel.style.transform = `translateX(${target}px)`;
      }));
      let t = 0; const ticker = setInterval(() => { sfx.tick(); haptic(4); if ((t += 1) > 22) clearInterval(ticker); }, 120 + t * 8);
      setTimeout(() => { spinning = false; sfx.success(); confetti({ count: 50 }); $('#rl-play', sheet).disabled = false; toast(`'${picked.title}' 당첨!`, 2000, { icon: 'celebration' }); }, 3300);
    };
    $('#rl-play', sheet).onclick = () => { if (!picked) return; const k = picked.key; closeTop(); setTimeout(() => openGame(k), 120); };
    reel.onclick = (e) => { if (spinning) { e.stopPropagation(); e.preventDefault(); } };
  }, { wide: true });
}

// ───────────── 화면: 홈 ─────────────
let heroTimer;
function heroHTML(games) {
  return `<div class="hero"><div class="hero-track" id="hero-track">${games.map((g, i) => `
    <div class="hero-slide" data-i="${i}"><div class="hero-bg" style="background-image:url('${esc(g.thumb)}')"></div>
      <div class="hero-info"><span class="kicker">${i === 0 && F.categoryWeights().length ? `${icon('kid_star')} 당신을 위한 추천` : `${icon('local_fire_department')} 오늘의 추천`} · ${catEmoji(g.category)} ${esc(catLabel(g.category))}</span>
        <h2>${esc(g.title)}</h2><p>${esc(g.desc || '')}</p>
        <div class="btns"><button class="btn big press" data-play="${esc(g.key)}">${ICON.play} 지금 플레이</button><button class="btn glass big press" data-game="${esc(g.key)}">자세히</button></div></div>
      <a class="hero-art press" data-game="${esc(g.key)}"><img src="${esc(g.thumb)}" alt="" referrerpolicy="no-referrer" /></a></div>`).join('')}</div>
    <div class="hero-dots" id="hero-dots">${games.map((_, i) => `<button class="${i ? '' : 'on'}" data-dot="${i}" aria-label="${i + 1}번"></button>`).join('')}</div></div>`;
}
function mountHero() {
  const track = $('#hero-track'); if (!track) return;
  const dots = $$('#hero-dots button');
  const n = dots.length; let i = 0;
  const go = (k) => { i = (k + n) % n; track.scrollTo({ left: i * track.clientWidth, behavior: 'smooth' }); };
  track.addEventListener('scroll', () => { const k = Math.round(track.scrollLeft / track.clientWidth); if (k !== i) i = k; dots.forEach((d, j) => d.classList.toggle('on', j === k)); }, { passive: true });
  $('#hero-dots').onclick = (e) => { const d = e.target.closest('[data-dot]'); if (d) { go(+d.dataset.dot); restart(); } };
  const restart = () => { clearInterval(heroTimer); heroTimer = setInterval(() => { if (!document.hidden && !overlayCount() && $('#hero-track')) go(i + 1); else if (!$('#hero-track')) clearInterval(heroTimer); }, 6000); };
  track.addEventListener('pointerdown', restart); restart();
}

function widgetsHTML() {
  const ms = F.todaysMissions();
  const s = state.streak;
  const days = Array.from({ length: 7 }, (_, i) => i < Math.min(s.count, 7) ? 'on' : '');
  const nextStreak = s.last === today() ? s.count : s.last === today(new Date(Date.now() - 864e5)) ? s.count + 1 : 1;
  const reward = 10 + 5 * Math.min(nextStreak, 7);
  return `<div class="widgets">
    <div class="widget checkin"><div class="blob"></div><h3>${icon('local_fire_department')} 출석 체크</h3><p>${s.count ? `${s.count}일 연속 접속 중! (최고 ${s.best || s.count}일)` : '오늘부터 연속 접속을 시작해 보세요'}</p>
      <div class="week">${days.map((d, i) => `<span class="${d}" style="--i:${i}">${d ? `${icon('check')}` : i + 1}</span>`).join('')}</div>
      <button class="btn light press" id="checkin" ${state.daily.checkin ? 'disabled' : ''}>${state.daily.checkin ? `오늘 출석 완료 ${icon('check')}` : `출석하고 +${reward} XP 받기`}</button></div>
    <div class="widget"><h3>${icon('flag')} 오늘의 미션 <small style="margin-left:auto;color:var(--muted);font-size:12px">${ms.filter((m) => m.claimed).length}/3 완료</small></h3>
      ${ms.map((m) => `<div class="mission"><span class="em">${icon(m.ic)}</span><div class="info"><b>${esc(m.name)}</b><div class="bar"><i style="width:${(m.progress / m.goal) * 100}%"></i></div></div>
        <button class="claim press ${m.claimed ? 'done' : m.done ? 'ready' : ''}" data-claim="${m.id}" ${m.done && !m.claimed ? '' : 'disabled'}>${m.claimed ? `완료 ${icon('check')}` : m.done ? `+${m.xp} 받기` : `${m.progress}/${m.goal}${m.unit || ''}`}</button></div>`).join('')}</div>
  </div>`;
}
function mountWidgets() {
  $('#checkin')?.addEventListener('click', async (e) => {
    const before = totals().level;
    const xp = await checkIn();
    if (xp) { confetti({ x: e.clientX, y: e.clientY, count: 60 }); sfx.success(); toast(`출석 완료! +${xp} XP`, 2200, { icon: 'local_fire_department' }); await afterProgress(before); refreshCurrent(); }
  });
  $$('[data-claim]').forEach((b) => b.addEventListener('click', async (e) => {
    const before = totals().level;
    const xp = await F.claimMission(b.dataset.claim);
    if (xp) { confetti({ x: e.clientX, y: e.clientY, count: 50 }); sfx.success(); toast(`미션 완료! +${xp} XP`, 2000, { icon: 'flag' }); await afterProgress(before); refreshCurrent(); }
  }));
}

function renderHome() {
  const recent = state.recent.map((r) => getGame(r.key)).filter(Boolean).slice(0, 20);
  const favs = state.favorites.map(getGame).filter(Boolean).slice(0, 20);
  const offline = state.offline.map(offlineToGame).slice(0, 20);
  const fy = F.forYou(16);
  const daily = dailyPicks(30);
  const heroGames = [...(fy.length ? fy.slice(0, 2) : []), ...daily.slice(0, 5)].slice(0, 5);
  let html = heroHTML(heroGames);
  html += widgetsHTML();
  html += rowHTML('이어서 플레이', recent, { href: '#/library?tab=recent', variant: 'square', emoji: `${icon('history')}` });
  html += rowHTML('당신을 위한 추천', fy, { emoji: `${icon('kid_star')}`, sub: '플레이 기록·좋아요·즐겨찾기를 바탕으로 매일 골라요' });
  html += rowHTML('오늘의 TOP 10', daily.slice(5, 15), { emoji: `${icon('workspace_premium')}`, rank: true });
  html += rowHTML('새로 나온 게임', catalog.games.slice(0, 16), { href: '#/search?sort=new', emoji: '🆕' });
  html += `<section class="section"><div class="section-head"><span class="emoji">${icon('category')}</span><h2>카테고리</h2></div><div class="tiles">${catalog.cats.map((c, i) => `<a class="tile press" style="--i:${Math.min(i, 14)};background:hsl(${catHue(c)} 45% 32%)" href="#/search?cat=${encodeURIComponent(c)}">${esc(catLabel(c))}<small>${num(catalog.byCat.get(c).length)}개</small><span class="em">${catEmoji(c)}</span></a>`).join('')}</div></section>`;
  html += rowHTML('즐겨찾기', favs, { href: '#/library?tab=fav', emoji: `${icon('favorite')}` });
  html += rowHTML('오프라인 게임', offline, { href: '#/library?tab=offline', emoji: `${icon('inventory_2')}` });
  if (!state.bannerClosed && !state.offline.length) html += `<div class="banner"><button class="close press" id="banner-close" aria-label="닫기">${ICON.close}</button>
      <h3>${icon('inventory_2')} 인터넷 없이도 플레이하세요</h3><p>직접 만든 HTML5 게임을 올리거나 커뮤니티 게임을 저장하면 오프라인에서 바로 실행돼요.</p>
      <a class="btn light press" href="#/library?tab=offline">${ICON.upload} 게임 올리기</a></div>`;
  catalog.cats.slice(0, 8).forEach((c) => { html += rowHTML(`${catLabel(c)}`, catalog.byCat.get(c).slice(0, 16), { href: `#/search?cat=${encodeURIComponent(c)}`, emoji: catEmoji(c) }); });
  html += `<section class="section"><div class="section-head"><span class="emoji">#️⃣</span><h2>인기 태그</h2></div><div class="chips wrap">${F.topTags(30).map((t) => `<a class="chip press" href="#/search?q=${encodeURIComponent(t)}">#${esc(t)}</a>`).join('')}</div></section>`;
  view.innerHTML = html;
  mountHero(); mountWidgets();
  $('#banner-close')?.addEventListener('click', async (e) => {
    const b = e.currentTarget.closest('.banner');
    b.style.transition = 'transform .35s ease-in, opacity .35s'; b.style.transform = 'scale(.9)'; b.style.opacity = '0';
    setTimeout(() => b.remove(), 330); state.bannerClosed = true; save('bannerClosed');
  });
}

// ───────────── 화면: 검색 ─────────────
function renderSearch(params) {
  let cat = params.get('cat') || '';
  let sort = params.get('sort') || 'rel';
  const q0 = params.get('q') || '';
  view.innerHTML = `<div class="searchbar"><label>${ICON.search}
      <input id="q" type="search" placeholder="${num(catalog.games.length)}개 게임 검색" value="${esc(q0)}" autocomplete="off" enterkeyhint="search" />
      <select id="sort" aria-label="정렬"><option value="rel">기본순</option><option value="new">최신순</option><option value="abc">가나다순</option><option value="rnd">랜덤</option><option value="mine">많이 한 순</option></select></label></div>
    <div class="chips" id="cats"><button class="chip press ${cat ? '' : 'on'}" data-cat="">전체</button>${catalog.cats.map((c) => `<button class="chip press ${c === cat ? 'on' : ''}" data-cat="${esc(c)}">${catEmoji(c)} ${esc(catLabel(c))}</button>`).join('')}</div>
    <div id="extra"></div><div id="results"></div>`;
  const input = $('#q'), results = $('#results'), sortSel = $('#sort');
  sortSel.value = sort;
  const extra = () => {
    const show = !input.value.trim() && !cat;
    $('#extra').innerHTML = show ? `<div class="search-extra">${state.searches.length ? `<h4>최근 검색 <button class="note press" id="clear-s" style="margin-left:6px">지우기</button></h4><div class="chips wrap">${state.searches.map((s) => `<button class="chip press" data-q="${esc(s)}">${icon('history')} ${esc(s)}</button>`).join('')}</div>` : ''}
      <h4>인기 태그</h4><div class="chips wrap">${F.topTags(18).map((t) => `<button class="chip press" data-q="${esc(t)}">#${esc(t)}</button>`).join('')}</div><h4 style="margin-top:22px">모든 게임</h4></div>` : '';
  };
  const run = () => {
    let list = search(input.value, cat);
    if (sort !== 'rel') {
      list = [...list];
      if (sort === 'abc') list.sort((a, b) => a.title.localeCompare(b.title, 'ko'));
      if (sort === 'new') list.sort((a, b) => b.id - a.id);
      if (sort === 'rnd') for (let i = list.length - 1; i > 0; i--) { const j = Math.floor(Math.random() * (i + 1)); [list[i], list[j]] = [list[j], list[i]]; }
      if (sort === 'mine') list.sort((a, b) => (state.stats[b.key]?.seconds || 0) - (state.stats[a.key]?.seconds || 0));
    }
    extra(); infiniteGrid(results, list);
  };
  const remember = () => {
    const q = input.value.trim(); if (q.length < 2) return;
    state.searches = [q, ...state.searches.filter((s) => s !== q)].slice(0, 10); save('searches');
  };
  let t; input.oninput = () => { clearTimeout(t); t = setTimeout(run, 140); };
  input.onkeydown = (e) => { if (e.key === 'Enter') { remember(); input.blur(); } };
  results.addEventListener('click', remember);
  sortSel.onchange = () => { sort = sortSel.value; run(); };
  $('#extra').onclick = (e) => {
    if (e.target.id === 'clear-s') { state.searches = []; save('searches'); extra(); return; }
    const b = e.target.closest('[data-q]'); if (b) { input.value = b.dataset.q; remember(); run(); }
  };
  $('#cats').onclick = (e) => {
    const b = e.target.closest('[data-cat]'); if (!b) return;
    cat = b.dataset.cat; sfx.tab();
    $$('#cats .chip').forEach((x) => x.classList.toggle('on', x === b));
    history.replaceState(history.state, '', `#/search${cat ? '?cat=' + encodeURIComponent(cat) : ''}`);
    run();
  };
  run();
  $('#cats .chip.on')?.scrollIntoView({ inline: 'center', block: 'nearest' });
  if (!cat && !q0 && matchMedia('(pointer:fine)').matches) input.focus();
}

// ───────────── 화면: 내 게임 ─────────────
function collageHTML(c) {
  const thumbs = c.keys.map(getGame).filter(Boolean).slice(0, 4);
  if (!thumbs.length) return `<div class="collage"><div class="one">${esc(c.emoji)}</div></div>`;
  return `<div class="collage">${Array.from({ length: 4 }, (_, i) => (thumbs[i]?.thumb ? `<img src="${esc(thumbs[i].thumb)}" alt="" loading="lazy" referrerpolicy="no-referrer" />` : '<div></div>')).join('')}</div>`;
}
async function renderLibrary(params) {
  const tab = params.get('tab') || 'recent';
  const tabs = [['recent', `${icon('history')} 최근`], ['fav', `${icon('favorite')} 즐겨찾기`], ['coll', `${icon('folder')} 컬렉션`], ['liked', `${icon('thumb_up')} 좋아요`], ['offline', `${icon('inventory_2')} 업로드`], ['community', `${icon('public')} 커뮤니티`]];
  view.innerHTML = `${segHTML(tabs, tab)}
    <div style="padding:4px 24px 0;display:flex;gap:10px;flex-wrap:wrap"><button class="btn press" id="up-btn">${ICON.upload} 게임 업로드</button>${tab === 'recent' && state.recent.length ? '<button class="btn ghost press" id="clear-recent">기록 지우기</button>' : ''}</div>
    <div id="lib"></div>`;
  mountSeg($('#seg'), (t) => history.replaceState(history.state, '', `#/library?tab=${t}`) || renderLibrary(new URLSearchParams(`tab=${t}`)));
  $('#up-btn').onclick = openUpload;
  $('#clear-recent')?.addEventListener('click', async () => { state.recent = []; await save('recent'); renderLibrary(params); });
  const lib = $('#lib');
  if (tab === 'recent') infiniteGrid(lib, state.recent.map((r) => getGame(r.key)).filter(Boolean), emptyBox(`${icon('sports_esports')}`, '아직 플레이한 게임이 없어요', '홈에서 마음에 드는 게임을 골라 보세요.', '<a class="btn press" href="#/home">게임 둘러보기</a>'));
  if (tab === 'fav') infiniteGrid(lib, state.favorites.map(getGame).filter(Boolean), emptyBox(`${icon('favorite')}`, '즐겨찾기가 비어 있어요', `게임 화면의 ${icon('favorite')} 버튼을 눌러 추가하세요.`));
  if (tab === 'liked') infiniteGrid(lib, Object.entries(state.ratings).filter(([, v]) => v === 1).map(([k]) => getGame(k)).filter(Boolean), emptyBox(`${icon('thumb_up')}`, '좋아요한 게임이 없어요', `게임 화면이나 플레이 후에 ${icon('thumb_up')}를 눌러 보세요.`));
  if (tab === 'coll') {
    lib.innerHTML = `<div class="collections" style="margin-top:12px">${state.collections.map((c, i) => `<a class="coll press" style="--i:${i}" href="#/collection?id=${c.id}">${collageHTML(c)}<div class="info"><b>${esc(c.emoji)} ${esc(c.name)}</b><small>게임 ${c.keys.length}개</small></div></a>`).join('')}
      <button class="coll new press" id="coll-new"><div><span>＋</span>새 컬렉션</div></button></div>`;
    $('#coll-new').onclick = () => editCollection();
  }
  if (tab === 'offline') {
    const size = state.offline.reduce((a, g) => a + (g.size || 0), 0);
    infiniteGrid(lib, state.offline.map(offlineToGame), emptyBox(`${icon('inventory_2')}`, '업로드한 게임이 없어요', '웹사이트 주소를 붙여 넣거나, .html / .zip 파일, 게임 폴더를 올려 보세요. 파일로 올린 게임은 인터넷 없이도 실행돼요.', `<button class="btn press" onclick="document.getElementById('up-btn').click()">${icon('upload')} 게임 업로드</button>`));
    if (state.offline.length) lib.insertAdjacentHTML('afterbegin', `<p class="sub" style="margin:14px 0 4px">${state.offline.length}개 · ${(size / 1048576).toFixed(1)}MB 사용 중</p>`);
  }
  if (tab === 'community') {
    if (cloud.mode === 'local') { lib.innerHTML = emptyBox(`${icon('public')}`, '커뮤니티는 클라우드 모드에서 열려요', 'Firebase 설정을 넣으면 다른 사람이 올린 게임을 받아서 플레이하고, 내 게임도 공개할 수 있어요.'); return; }
    lib.innerHTML = '<p class="sub" style="margin:14px 0">불러오는 중…</p>';
    try {
      const list = await cloud.listCommunity();
      const games = list.map((d) => {
        const local = state.offline.find((o) => o.key === 'cm:' + d.id);
        if (local) return offlineToGame(local);
        const g = { key: 'cmr:' + d.id, id: d.id, title: d.title, category: d.category, desc: d.desc, thumb: d.thumbUrl, thumbUrl: d.thumbUrl, fileUrl: d.fileUrl, url: d.url, link: d.kind === 'url', kind: d.kind, ownerName: d.ownerName, community: true, online: true, tags: '' };
        communityCache.set(g.key, g); return g;
      });
      infiniteGrid(lib, games, emptyBox(`${icon('kid_star')}`, '아직 공개된 게임이 없어요', '첫 번째로 게임을 올려 보세요!'));
    } catch (e) { lib.innerHTML = emptyBox(`${icon('error')}`, '불러오지 못했어요', e.message); }
  }
}

function renderCollection(params) {
  const c = state.collections.find((x) => x.id === params.get('id'));
  if (!c) { view.innerHTML = emptyBox(`${icon('folder')}`, '컬렉션을 찾을 수 없어요', '삭제되었을 수 있어요.', '<a class="btn press" href="#/library?tab=coll">컬렉션 목록</a>'); return; }
  view.innerHTML = `<div class="section-head" style="margin-top:22px"><a class="icon-btn press" href="#/library?tab=coll">${ICON.back}</a><span class="emoji" style="font-size:30px">${esc(c.emoji)}</span><h2 style="font-size:26px">${esc(c.name)}</h2>
    <div class="head-r"><button class="btn ghost sm press" id="c-edit">편집</button><button class="btn danger sm press" id="c-del">삭제</button></div></div>
    <p class="sub">게임 ${c.keys.length}개 ${c.keys.length ? `· <a href="#" id="c-rand" style="color:var(--accent);font-weight:700">${icon('casino')} 이 중에서 랜덤 플레이</a>` : ''}</p><div id="c-list"></div>`;
  infiniteGrid($('#c-list'), c.keys.map(getGame).filter(Boolean), emptyBox(`${icon('folder')}`, '비어 있는 컬렉션이에요', `게임 화면의 ${icon('folder')} 버튼으로 게임을 담아 보세요.`));
  $('#c-edit').onclick = () => editCollection(c);
  $('#c-del').onclick = async () => { if (!confirm(`'${c.name}' 컬렉션을 삭제할까요? (게임은 지워지지 않아요)`)) return; await F.deleteCollection(c.id); location.hash = '#/library?tab=coll'; };
  $('#c-rand')?.addEventListener('click', (e) => { e.preventDefault(); play(c.keys[Math.floor(Math.random() * c.keys.length)]); });
}
function editCollection(c) {
  const emojis = ['📁', '⭐', '🔥', '🎯', '🌙', '🏆', '💎', '🎮', '🧠', '😂', '🏎️', '🧩', '👾', '🌈', '☕', '🎉'];
  let em = c?.emoji || '⭐';
  openSheet(`<h2>${c ? '컬렉션 편집' : '새 컬렉션'}</h2>
    <label class="field"><span>이름</span><input id="ce-name" maxlength="30" value="${esc(c?.name || '')}" placeholder="예: 점심시간용 게임" /></label>
    <div class="field"><span>아이콘</span><div class="emoji-pick" id="ce-em">${emojis.map((e) => `<button class="press ${e === em ? 'on' : ''}" data-e="${e}">${e}</button>`).join('')}</div></div>
    <button class="btn block big press" id="ce-save">${c ? '저장' : '만들기'}</button>`, (sheet) => {
    $('#ce-em', sheet).onclick = (e) => { const b = e.target.closest('[data-e]'); if (!b) return; em = b.dataset.e; $$('#ce-em button', sheet).forEach((x) => x.classList.toggle('on', x === b)); };
    $('#ce-save', sheet).onclick = async () => {
      const name = $('#ce-name', sheet).value;
      const before = totals().level;
      if (c) await F.renameCollection(c.id, name, em); else await F.createCollection(name, em);
      closeTop(); toast(c ? '저장했어요' : '컬렉션을 만들었어요', 1600, { icon: em });
      afterProgress(before); setTimeout(refreshCurrent, 50);
    };
  });
}

// ───────────── 게임 추가: 웹 주소 / 파일(.html·.zip) / 폴더 ─────────────
const UPLOAD_MAX = 500 * 1048576;
// 드래그한 폴더 안의 파일을 모두 읽기
async function readDropped(items) {
  const walk = async (entry, path) => {
    if (entry.isFile) return [await new Promise((res, rej) => entry.file((f) => { f.relPath = path + f.name; res(f); }, rej))];
    const reader = entry.createReader(); const out = [];
    for (;;) {
      const batch = await new Promise((res, rej) => reader.readEntries(res, rej));
      if (!batch.length) break;
      for (const e of batch) out.push(...await walk(e, path + entry.name + '/'));
    }
    return out;
  };
  const entries = [...items].map((i) => i.webkitGetAsEntry?.()).filter(Boolean);
  if (entries.length === 1 && entries[0].isFile) return null; // 파일 하나 → 일반 처리
  const all = []; for (const e of entries) all.push(...await walk(e, ''));
  return all;
}
function normalizeUrl(v) {
  v = v.trim(); if (!v) return null;
  if (!/^[a-z]+:\/\//i.test(v)) v = 'https://' + v;
  try { const u = new URL(v); return /^https?:$/.test(u.protocol) && u.hostname.includes('.') ? u.href : null; } catch { return null; }
}
async function readMeta(url) {
  const html = await fetchText(url);
  const doc = new DOMParser().parseFromString(html, 'text/html');
  const meta = (n) => doc.querySelector(`meta[property="${n}"],meta[name="${n}"]`)?.content?.trim() || '';
  const img = meta('og:image') || meta('twitter:image');
  return {
    title: (meta('og:title') || doc.title || '').trim().slice(0, 60),
    desc: (meta('og:description') || meta('description')).slice(0, 300),
    image: img ? new URL(img, url).href : '',
    engine: /createUnityInstance|UnityLoader/.test(html) ? 'Unity' : '',
  };
}

function openUpload() {
  const cats = catalog.cats.filter((c) => c !== 'Other');
  const tabs = [['url', `${icon('link')} 웹 주소`], ['file', `${icon('description')} HTML · ZIP`], ['folder', `${icon('folder_open')} 폴더`]];
  openSheet(`<h2>${icon('upload')} 게임 추가</h2>
    ${segHTML(tabs, 'url', 'u-seg')}
    <div class="u-src" data-src="url">
      <label class="field"><span>게임 주소</span><div class="url-row"><input id="u-url" type="url" inputmode="url" autocomplete="off" placeholder="https://example.com/my-game/" /><button class="btn ghost sm press" id="u-paste" type="button">${icon('content_paste')} 붙여넣기</button></div></label>
      <p class="note" id="u-url-msg" style="margin-top:-4px">게임이 바로 실행되는 페이지 주소를 넣으세요. 예) itch.io 게임 페이지, 직접 올린 웹 게임, GitHub Pages</p>
    </div>
    <div class="u-src" data-src="file" hidden>
      <label class="drop press" id="drop-file"><input type="file" id="u-file" accept=".html,.htm,.zip" hidden />${ICON.upload}<span>.html 파일 또는 게임이 든 .zip 을 선택하거나 끌어다 놓으세요</span><small>Unity WebGL 빌드는 폴더를 zip 으로 묶어서 올리면 돼요</small></label>
    </div>
    <div class="u-src" data-src="folder" hidden>
      <label class="drop press" id="drop-folder"><input type="file" id="u-dir" webkitdirectory directory multiple hidden />${icon('folder_open')}<span>게임 폴더를 선택하거나 끌어다 놓으세요</span><small>index.html 이 들어 있는 폴더 (Unity WebGL 빌드 폴더 그대로 가능)</small></label>
    </div>
    <div class="u-info" id="u-info" hidden></div>
    <label class="field"><span>제목</span><input id="u-title" maxlength="60" placeholder="게임 이름" /></label>
    <label class="field"><span>카테고리</span><select id="u-cat">${cats.map((c) => `<option value="${esc(c)}">${esc(catLabel(c))}</option>`).join('')}</select></label>
    <label class="field"><span>설명 (선택)</span><textarea id="u-desc" rows="2" maxlength="300"></textarea></label>
    <label class="field"><span>썸네일 이미지 (선택, 없으면 자동)</span><input type="file" id="u-thumb" accept="image/*" /></label>
    <label class="check"><input type="checkbox" id="u-pub" ${cloud.mode === 'local' ? 'disabled' : ''} /> 커뮤니티에 공개하기 ${cloud.mode === 'local' ? '(클라우드 모드 필요)' : ''}</label>
    <button class="btn block big press" id="u-save" disabled>추가하기</button>
    <p class="note">본인이 만들었거나 배포 권한이 있는 게임만 올려 주세요. 파일·폴더로 올린 게임은 기기에 저장되어 <b>인터넷 없이</b> 실행되고, 웹 주소 게임은 인터넷이 필요해요.<br>점수 연동: <code>parent.postMessage({type:'playnest:score', score})</code></p>`, (sheet) => {
    let src = 'url', pkg = null, original = null, url = null, meta = null, metaT, busy = false;
    const saveBtn = $('#u-save', sheet), info = $('#u-info', sheet), titleIn = $('#u-title', sheet), descIn = $('#u-desc', sheet);
    const setInfo = (html, kind = '') => { info.hidden = !html; info.className = 'u-info ' + kind; info.innerHTML = html; };
    const ready = () => { saveBtn.disabled = busy || !(src === 'url' ? url : pkg); };
    const fillTitle = (t) => { if (t && !titleIn.value) titleIn.value = t; };
    const saved = {}; // 탭마다 고른 파일·안내 문구를 따로 기억
    mountSeg($('#u-seg', sheet), (t) => {
      saved[src] = { pkg, original, html: info.innerHTML, cls: info.className, hidden: info.hidden };
      src = t; $$('.u-src', sheet).forEach((d) => (d.hidden = d.dataset.src !== t));
      const r = saved[t] || {}; pkg = r.pkg || null; original = r.original || null;
      info.innerHTML = r.html || ''; info.className = r.cls || 'u-info'; info.hidden = r.hidden ?? true; ready();
    });

    // ── 웹 주소
    const urlIn = $('#u-url', sheet), urlMsg = $('#u-url-msg', sheet);
    const checkUrl = () => {
      url = normalizeUrl(urlIn.value); meta = null; clearTimeout(metaT); ready();
      if (!urlIn.value.trim()) return setInfo('');
      if (!url) return setInfo(`${icon('error')} 올바른 웹 주소가 아니에요`, 'bad');
      if (url.startsWith('http://')) setInfo(`${icon('info')} http 주소는 Android 앱에서 막힐 수 있어요. 가능하면 https 주소를 쓰세요.`, 'warn');
      else setInfo(`${icon('hourglass_top')} 사이트 정보를 읽는 중…`);
      metaT = setTimeout(async () => {
        const want = url;
        try {
          meta = await readMeta(want); if (want !== url) return;
          fillTitle(meta.title); if (meta.desc && !descIn.value) descIn.value = meta.desc;
          setInfo(`${meta.image ? `<img src="${esc(meta.image)}" alt="" referrerpolicy="no-referrer" />` : icon('check_circle')}<div><b>${esc(meta.title || new URL(want).hostname)}</b><small>${esc(new URL(want).hostname)}${meta.engine ? ' · ' + meta.engine : ''}</small></div>`, 'ok');
        } catch {
          if (want !== url) return;
          fillTitle(new URL(want).hostname.replace(/^www\./, ''));
          setInfo(`${icon('info')} 사이트 정보를 읽지 못했어요. 제목만 직접 입력하면 돼요. (실행에는 문제없어요)`, 'warn');
        }
      }, 500);
    };
    urlIn.oninput = checkUrl;
    $('#u-paste', sheet).onclick = async () => { try { urlIn.value = await navigator.clipboard.readText(); checkUrl(); } catch { urlIn.focus(); toast('주소 입력란을 길게 눌러 붙여 넣어 주세요', 2000); } };
    urlMsg.innerHTML += isDesktopApp ? '' : '<br>일부 사이트는 다른 앱 안에서 열리는 걸 막아 둬서, 그때는 플레이어의 <b>브라우저로 열기</b> 버튼을 쓰세요.';

    // ── 파일 / 폴더
    const usePkg = async (make, orig, label) => {
      busy = true; ready(); pkg = null; original = orig;
      setInfo(`${icon('hourglass_top')} ${esc(label)} 확인하는 중…`);
      try {
        pkg = await make();
        if (pkg.size > UPLOAD_MAX) { pkg = null; throw new Error('500MB 이하 게임만 올릴 수 있어요.'); }
        const html = await pkg.files.find((f) => f.p === pkg.entry).blob.text();
        const lonely = pkg.count === 1 && /(src|href)\s*=\s*["'](?!https?:|data:|\/\/|#|mailto:|javascript:)[^"']+\.(js|css|png|jpe?g|data|wasm|json|mp3|ogg)["']/i.test(html);
        fillTitle((html.match(/<title>([^<]{1,60})<\/title>/i)?.[1] || label.replace(/\.(html?|zip)$/i, '')).replace(/[-_]+/g, ' ').trim());
        setInfo(`${icon(lonely ? 'error' : 'check_circle')}<div><b>${esc(pkg.engine)} 게임 · 파일 ${num(pkg.count)}개 · ${(pkg.size / 1048576).toFixed(1)}MB</b>
          <small>${lonely ? '이 HTML은 다른 파일(이미지·스크립트·Build 폴더)을 불러와요. 게임 폴더 전체나 zip 으로 올려야 실행돼요.' : `시작 파일: ${esc(pkg.entry)}${pkg.unpacked ? ` · 압축 파일 ${pkg.unpacked}개를 미리 풀어 둬서 더 빨리 실행돼요` : ''}`}</small></div>`, lonely ? 'warn' : 'ok');
      } catch (e) { pkg = null; setInfo(`${icon('error')} ${esc(e.message)}`, 'bad'); }
      busy = false; ready();
    };
    const pickFile = (f) => {
      if (!f) return;
      if (!/\.(html?|zip)$/i.test(f.name)) return setInfo(`${icon('error')} .html 또는 .zip 파일만 올릴 수 있어요. 폴더는 '폴더' 탭을 쓰세요.`, 'bad');
      if (f.size > UPLOAD_MAX) return setInfo(`${icon('error')} 500MB 이하 파일만 올릴 수 있어요.`, 'bad');
      usePkg(() => (/\.zip$/i.test(f.name) ? packFromZip(f) : packFromHtml(f)), { file: f, kind: /\.zip$/i.test(f.name) ? 'zip' : 'html' }, f.name);
    };
    const pickFolder = (files) => { if (files?.length) usePkg(() => packFromFiles(files), null, (files[0].webkitRelativePath || files[0].relPath || '').split('/')[0] || '폴더'); };
    $('#u-file', sheet).onchange = (e) => pickFile(e.target.files[0]);
    $('#u-dir', sheet).onchange = (e) => pickFolder([...e.target.files]);
    for (const id of ['#drop-file', '#drop-folder']) {
      const d = $(id, sheet);
      d.ondragover = (e) => { e.preventDefault(); d.classList.add('has'); };
      d.ondragleave = () => d.classList.remove('has');
      d.ondrop = async (e) => {
        e.preventDefault(); d.classList.remove('has');
        const dirFiles = await readDropped(e.dataTransfer.items).catch(() => null);
        if (dirFiles) pickFolder(dirFiles); else pickFile(e.dataTransfer.files[0]);
      };
    }

    // ── 저장
    saveBtn.onclick = async () => {
      const title = titleIn.value.trim() || '이름 없는 게임';
      const base = { title, category: $('#u-cat', sheet).value, desc: descIn.value.trim(), addedAt: Date.now() };
      const ownThumb = $('#u-thumb', sheet).files[0];
      saveBtn.disabled = true; saveBtn.textContent = '저장 중…';
      try {
        let rec;
        if (src === 'url') {
          const thumbUrl = !ownThumb && meta?.image ? meta.image : null;
          rec = { key: 'url:' + crypto.randomUUID(), ...base, kind: 'url', url, thumbUrl, thumb: thumbUrl ? null : ownThumb || (await makeThumb(title)), size: 0, source: 'link', engine: meta?.engine || '' };
        } else {
          rec = { key: 'up:' + crypto.randomUUID(), ...base, kind: 'pkg', entry: pkg.entry, data: pkg.files, engine: pkg.engine, thumb: ownThumb || (await makeThumb(title)), size: pkg.size, source: 'upload' };
        }
        await saveGame(rec);
        const { data, ...m } = rec; state.offline.unshift(m);
        if ($('#u-pub', sheet).checked) {
          saveBtn.textContent = '커뮤니티에 올리는 중…';
          if (src === 'url') await cloud.publishGame({ ...base, kind: 'url', url }, null, rec.thumb);
          else {
            const file = original?.file || (await packToZip(pkg));
            await cloud.publishGame({ ...base, kind: original?.kind || 'zip' }, file, rec.thumb);
          }
          toast('커뮤니티에 공개했어요!', 2000, { icon: 'public' });
        } else toast(src === 'url' ? '게임을 추가했어요' : '저장했어요! 인터넷 없이도 플레이할 수 있어요', 2200, { icon: src === 'url' ? 'link' : 'inventory_2' });
        const before = totals().level;
        // 시트가 닫힌(뒤로가기 처리) 다음에 게임 화면으로 이동
        addEventListener('popstate', () => setTimeout(() => { location.hash = `#/game?k=${encodeURIComponent(rec.key)}`; }, 0), { once: true });
        closeTop(); afterProgress(before);
      } catch (e) { toast('실패: ' + e.message, 3200, { icon: 'error' }); saveBtn.disabled = false; saveBtn.textContent = '추가하기'; }
    };
  });
}

// ───────────── 화면: 랭킹 ─────────────
function boardHTML(list, unit, from = 0) {
  const me = cloud.user?.uid || 'guest';
  return `<ol class="board">${list.map((e, i) => `<li class="${e.uid === me ? 'me' : ''}" style="--i:${Math.min(i, 15)}"><span class="rk">${i + 1 + from}</span>${avatarHTML(e.uid === me ? myAvatar() : e)}<span class="nm">${esc(e.uid === me ? displayName() : e.name || '플레이어')}${e.uid === me ? ' (나)' : ''}</span><span class="sc">${num(e.score)} ${unit}</span></li>`).join('')}</ol>`;
}
function podiumHTML(list, unit) {
  const me = cloud.user?.uid || 'guest';
  const p = (e, cls, rank) => e ? `<div class="p ${cls}">${avatarHTML(e.uid === me ? myAvatar() : e)}<b>${esc(e.uid === me ? displayName() : e.name || '플레이어')}</b><small>${num(e.score)} ${unit}</small><div class="stand">${rank}</div></div>` : '<div></div>';
  return `<div class="podium">${p(list[1], 'p2', 2)}${p(list[0], 'p1', 1)}${p(list[2], 'p3', 3)}</div>`;
}
async function renderRank(params) {
  const tab = params.get('tab') || 'all';
  view.innerHTML = `${segHTML([['all', `${icon('public')} 전체 랭킹`], ['mine', `${icon('bar_chart')} 내 기록`], ['ach', `${icon('workspace_premium')} 업적`]], tab)}<div class="wrap" id="rk"></div>`;
  mountSeg($('#seg'), (t) => history.replaceState(history.state, '', `#/rank?tab=${t}`) || renderRank(new URLSearchParams(`tab=${t}`)));
  const box = $('#rk');
  if (tab === 'ach') { box.innerHTML = achievementsBox(); return; }
  if (tab === 'mine') {
    const rows = Object.entries(state.stats).map(([k, s]) => ({ g: getGame(k), ...s })).filter((r) => r.g).sort((a, b) => b.seconds - a.seconds);
    box.innerHTML = rows.length ? `<div class="card-box"><h3>${icon('sports_esports')} 많이 플레이한 게임</h3><ol class="board">${rows.slice(0, 50).map((r, i) => `<li style="--i:${Math.min(i, 15)}" data-game="${esc(r.g.key)}" class="press"><span class="rk">${i + 1}</span><span class="avatar" style="border-radius:12px;${r.g.thumb ? `background-image:url('${esc(r.g.thumb)}')` : ''}"></span><span class="nm">${esc(r.g.title)}</span><span class="sc">${fmtTime(r.seconds)}${r.best != null ? ` · ${num(r.best)}점` : ''}</span></li>`).join('')}</ol></div>`
      : emptyBox(`${icon('bar_chart')}`, '아직 기록이 없어요', '게임을 10초 이상 플레이하면 기록돼요.');
    return;
  }
  const t = totals();
  box.innerHTML = `<div class="card-box"><h3>${icon('bolt')} XP 랭킹 <small>${cloud.mode === 'local' ? '이 기기' : '전 세계'}</small></h3><p class="note" style="margin-top:-6px">플레이 1분 = 10XP · 1판 = 5XP · 출석/미션/업적 보너스 · 내 XP <b>${num(t.xp)}</b></p><div id="xp-board"><p class="note">불러오는 중…</p></div></div>`;
  try {
    await cloud.pushXP(t.xp, profileInfo()).catch(() => {});
    const list = await cloud.topXP();
    $('#xp-board').innerHTML = list.length ? `${list.length >= 2 ? podiumHTML(list, 'XP') : ''}${boardHTML(list.length >= 2 ? list.slice(3) : list, 'XP', list.length >= 2 ? 3 : 0)}` : '<p class="note">아직 아무도 없어요. 첫 번째가 되어 보세요!</p>';
  } catch (e) { $('#xp-board').innerHTML = `<p class="note">${esc(e.message)}</p>`; }
}
function achievementsBox() {
  const got = Object.keys(state.achievements).length;
  return `<div class="card-box"><h3>${icon('workspace_premium')} 업적 <small>${got}/${F.ACHIEVEMENTS.length}</small></h3><div class="xpbar" style="margin:-4px 0 14px"><i style="width:${(got / F.ACHIEVEMENTS.length) * 100}%"></i></div>
    <div class="ach-grid">${F.ACHIEVEMENTS.map((a, i) => `<div class="ach ${state.achievements[a.id] ? 'got' : 'locked'}" style="--i:${i}" title="${esc(a.desc)}"><span class="e">${a.emoji}</span><b>${esc(a.name)}</b><small>${esc(a.desc)}</small></div>`).join('')}</div></div>`;
}

// ───────────── 화면: 나 ─────────────
function renderMe() {
  const u = cloud.user;
  const t = totals();
  const days = F.lastDays(7);
  const maxMin = Math.max(10, ...days.map((d) => d.min));
  const cats = F.topCategories(5);
  const catMax = Math.max(1, ...cats.map(([, s]) => s));
  const s = state.settings;
  const profile = `<div class="profile"><div class="blob"></div>${avatarHTML(myAvatar(), '', 'me-avatar')}<div style="flex:1;min-width:0;position:relative">
      <h3>${esc(displayName())}</h3><p>${u ? `${esc(u.email || '')} · ${u.provider === 'google.com' ? '구글 계정' : u.provider === 'local' ? '로컬 계정' : '이메일 계정'}` : '로그인하면 랭킹에 이름이 올라가요'}</p>
      <span class="title-badge">${F.latestTitle()}</span>
      <div class="lv"><div style="display:flex;justify-content:space-between;font-size:13px;font-weight:700"><span>Lv.${t.level}</span><span>다음 레벨까지 ${num(t.toNext)} XP</span></div><div class="xpbar"><i style="width:${Math.max(3, t.progress * 100)}%"></i></div></div></div>
      ${u ? '<button class="btn glass sm press" id="logout" style="position:relative;align-self:flex-start">로그아웃</button>' : ''}</div>`;
  const stats = `<div class="stats">${[[`${icon('bolt')}`, 'XP', num(t.xp)], [`${icon('sports_esports')}`, '플레이', num(t.plays) + '회'], [`${icon('timer')}`, '플레이 시간', fmtTime(t.seconds)], [`${icon('local_fire_department')}`, '연속 접속', state.streak.count + '일']].map(([ic, k, v], i) => `<div class="stat" style="--i:${i}"><span class="ic">${ic}</span><b>${v}</b><span>${k}</span></div>`).join('')}</div>`;
  const chart = `<div class="card-box"><h3>${icon('bar_chart')} 최근 7일 <small>총 ${num(days.reduce((a, d) => a + d.min, 0))}분</small></h3><div class="chart">${days.map((d, i) => `<div class="col"><div class="bar ${d.isToday ? 'today' : ''}" style="--i:${i};height:${Math.max(4, (d.min / maxMin) * 100)}%"><em>${d.min ? d.min + '분' : ''}</em></div><span>${d.label}</span></div>`).join('')}</div></div>
    <div class="card-box"><h3>${icon('category')} 많이 한 카테고리</h3>${cats.length ? cats.map(([c, sec], i) => `<div class="hbar"><div><b>${catEmoji(c)} ${esc(catLabel(c))}</b><span>${fmtTime(sec)}</span></div><i style="width:${(sec / catMax) * 100}%;animation-delay:${i * 80}ms"></i></div>`).join('') : '<p class="note">게임을 플레이하면 여기에 나타나요.</p>'}</div>`;
  const auth = u ? '' : `<div class="card-box" id="auth-box"><h3>${icon('lock')} 로그인</h3>${segHTML([['in', '로그인'], ['up', '회원가입']], 'in', 'auth-seg')}
        <form id="auth-form"><label class="field" id="f-name" hidden><span>닉네임</span><input name="name" maxlength="20" autocomplete="nickname" /></label>
        <label class="field"><span>이메일</span><input name="email" type="email" required autocomplete="email" /></label>
        <label class="field"><span>비밀번호</span><input name="password" type="password" required minlength="6" autocomplete="current-password" /></label>
        <button class="btn block big press" id="auth-submit">로그인</button></form>
        <button class="btn ghost block press" id="forgot" style="margin-top:8px">비밀번호를 잊었어요</button>
        <div class="or">또는</div>
        <button class="btn google block big press" id="google">${ICON.google} Google로 계속하기</button>
        ${cloud.mode === 'local' ? '<p class="note">지금은 로컬 모드예요. 이메일 계정은 이 기기에만 저장되고, 구글 로그인은 Firebase 설정 후 사용할 수 있어요.</p>' : ''}</div>`;
  const opt = (name, cur, list) => `<div class="opt-row" data-opt="${name}">${list.map(([v, l]) => `<button class="chip press ${cur === v ? 'on' : ''}" data-v="${v}">${l}</button>`).join('')}</div>`;
  const sw = (name, on) => `<label class="switch"><input type="checkbox" data-sw="${name}" ${on ? 'checked' : ''} /><i></i></label>`;
  const settings = `<div class="card-box"><h3>${icon('palette')} 꾸미기</h3>
      <div class="list-btn"><span class="lbl">테마</span>${opt('theme', s.theme, [['dark', `다크`], ['oled', `블랙`], ['light', `라이트`]])}</div>
      <div class="list-btn"><span class="lbl">포인트 색</span><div class="swatches" id="swatches">${Object.entries(ACCENTS).map(([k, [a, b, l]]) => `<button class="swatch press ${s.accent === k ? 'on' : ''}" data-acc="${k}" title="${l}" style="background:${a}"></button>`).join('')}</div></div>
      <div class="list-btn"><span class="lbl">카드 크기</span>${opt('cardSize', s.cardSize, [['s', '작게'], ['m', '보통'], ['l', '크게']])}</div>
      <div class="list-btn"><span class="lbl">애니메이션</span>${opt('motion', s.motion, [['full', '부드럽게'], ['reduced', '최소화']])}</div>
      <div class="list-btn"><span class="lbl">${icon('volume_up')} 효과음</span>${sw('sound', s.sound)}</div>
      <div class="list-btn"><span class="lbl">${icon('mobile_vibrate')} 진동</span>${sw('haptic', s.haptic)}</div></div>
    <div class="card-box"><h3>${icon('sports_esports')} 게임 실행</h3>
      <div class="list-btn stack"><span class="lbl">${icon('speed')} 그래픽 품질 <small>· 낮출수록 Unity·3D 게임이 부드러워져요</small></span>${opt('quality', s.quality, [['auto', '자동'], ['high', '고화질'], ['balanced', '균형'], ['low', '성능']])}</div>
      <div class="list-btn"><span class="lbl">${icon('block')} 광고 차단${adBlockSupported ? '' : ' <small>· Windows·Android 앱에서만 돼요</small>'}</span>${sw('adblock', adBlockSupported && s.adblock)}</div>
      <div class="list-btn"><span class="lbl">${icon('fullscreen')} 시작할 때 전체 화면</span>${sw('autoFull', autoFull())}</div>
      <div class="list-btn"><span class="lbl">${icon('view_in_ar')} 3D 그래픽 (WebGL)</span><small>${(() => { const g = webglInfo(); return g.ok ? (g.software ? '소프트웨어 모드 (느릴 수 있음)' : `사용 가능${g.v2 ? ' · WebGL 2' : ''}`) : '사용 불가 · 드라이버 업데이트 필요'; })()}</small></div></div>
    <div class="card-box"><h3>${icon('settings')} 설정</h3>
      <button class="list-btn press" id="s-onb"><span class="lbl">${icon('flag')} 좋아하는 장르 다시 고르기</span><small>${state.prefs.cats.length}개 선택</small></button>
      <button class="list-btn press" id="s-refresh"><span class="lbl">${icon('refresh')} 게임 목록 새로고침</span><small>${num(catalog.games.length)}개</small></button>
      <button class="list-btn press" id="s-backup"><span class="lbl">${icon('save')} 백업 / 복원</span><small>기록을 파일로</small></button>
      <div class="list-btn"><span class="lbl">${icon('cloud')} 데이터 모드</span><small>${cloud.mode === 'cloud' ? '클라우드 (Firebase)' : '로컬 (이 기기에만 저장)'}</small></div>
      <div class="list-btn"><span class="lbl">${icon('database')} 저장 공간</span><small id="s-storage">계산 중…</small></div>
      <button class="list-btn press" id="s-reset"><span class="lbl" style="color:#f87171">${icon('delete')} 플레이 기록 초기화</span><small></small></button></div>
    <div class="card-box"><h3>${icon('info')} 정보</h3><p class="note" style="margin:0">Astra Games v3.0.0 · 단축키: <b>/</b> 검색, <b>R</b> 랜덤, <b>F</b> 전체 화면(플레이 중), <b>Esc</b> 닫기<br>게임 목록은 GameMonetize 퍼블리셔 피드에서 제공되며 각 게임의 권리는 해당 개발사에 있습니다. 온라인 게임 광고는 '광고 차단' 설정으로 끌 수 있어요(앱 전용).</p></div>`;
  view.innerHTML = `<div class="wrap" style="max-width:1200px">${profile}${stats}<div class="two-col"><div>${chart}${achievementsBox()}</div><div>${auth}${settings}</div></div></div>`;

  $('#me-avatar').onclick = openProfileEdit;
  $('#logout')?.addEventListener('click', async () => { await cloud.signOut(); toast('로그아웃했어요', 1600, { icon: 'waving_hand' }); });
  if (!u) {
    let signup = false;
    mountSeg($('#auth-seg'), (tab) => { signup = tab === 'up'; $('#f-name').hidden = !signup; $('#auth-submit').textContent = signup ? '가입하기' : '로그인'; });
    $('#auth-form').onsubmit = async (e) => {
      e.preventDefault();
      const f = new FormData(e.target); const btn = $('#auth-submit'); btn.disabled = true;
      try {
        if (signup) await cloud.signUpEmail(f.get('email'), f.get('password'), f.get('name'));
        else await cloud.signInEmail(f.get('email'), f.get('password'));
        confetti({ count: 60 }); sfx.success();
        toast(signup ? '가입 완료! 환영해요' : '로그인했어요', 2000, { icon: 'celebration' });
      } catch (err) { sfx.fail(); toast(err.message, 3200, { icon: 'error' }); btn.disabled = false; }
    };
    $('#forgot').onclick = async () => {
      const email = $('#auth-form').email.value;
      if (!email) return toast('이메일을 먼저 입력해 주세요.');
      try { await cloud.resetPassword(email); toast('비밀번호 재설정 메일을 보냈어요.', 2400, { icon: 'mail' }); } catch (err) { toast(err.message, 3200); }
    };
    $('#google').onclick = async () => { try { await cloud.signInGoogle(); toast('구글 계정으로 로그인했어요', 2000, { icon: 'celebration' }); } catch (err) { toast(err.message, 3600, { icon: 'error' }); } };
  }
  // 꾸미기
  const setSetting = async (k, v) => {
    state.settings = { ...state.settings, [k]: v }; await save('settings'); applyTheme();
    if (k === 'adblock') { setAdBlock(v); toast(v ? '광고 차단을 켰어요. 다음에 여는 게임부터 적용돼요' : '광고 차단을 껐어요', 2200, { icon: 'block' }); }
  };
  $$('[data-opt]').forEach((row) => row.addEventListener('click', async (e) => {
    const b = e.target.closest('[data-v]'); if (!b) return;
    row.querySelectorAll('.chip').forEach((x) => x.classList.toggle('on', x === b));
    await setSetting(row.dataset.opt, b.dataset.v);
  }));
  $('#swatches').onclick = async (e) => { const b = e.target.closest('[data-acc]'); if (!b) return; $$('#swatches .swatch').forEach((x) => x.classList.toggle('on', x === b)); await setSetting('accent', b.dataset.acc); confetti({ x: e.clientX, y: e.clientY, count: 30 }); };
  $$('[data-sw]').forEach((i) => i.addEventListener('change', () => setSetting(i.dataset.sw, i.checked)));
  $('#s-onb').onclick = openOnboarding;
  $('#s-backup').onclick = openBackup;
  $('#s-refresh').onclick = async () => {
    if (!navigator.onLine) return toast('인터넷 연결이 필요해요.', 2000, { icon: 'wifi_off' });
    try { const n = await refreshCatalog(); toast(n ? `새 게임 ${n}개를 추가했어요!` : '이미 최신 목록이에요', 2000, { icon: 'refresh' }); renderMe(); } catch (e) { toast('새로고침 실패: ' + e.message); }
  };
  $('#s-reset').onclick = async () => {
    if (!confirm('플레이 기록, 최근 목록, 즐겨찾기, 평가, 업적, XP를 모두 지울까요? (업로드한 게임과 컬렉션은 남아요)')) return;
    Object.assign(state, { recent: [], favorites: [], stats: {}, ratings: {}, achievements: {}, history: {}, bonusXP: 0 });
    await Promise.all(['recent', 'favorites', 'stats', 'ratings', 'achievements', 'history', 'bonusXP'].map(save));
    toast('초기화했어요', 1600, { icon: 'delete' }); renderMe(); updateChrome();
  };
  navigator.storage?.estimate?.().then((e) => { const el = $('#s-storage'); if (el) el.textContent = `${(e.usage / 1048576).toFixed(1)}MB 사용`; });
}

function openProfileEdit() {
  let em = state.profile.emoji, color = state.profile.color || 0;
  openSheet(`<h2>${icon('sentiment_satisfied')} 프로필 꾸미기</h2>
    <label class="field"><span>닉네임 (랭킹에 표시)</span><input id="pe-name" maxlength="20" value="${esc(state.profile.nickname || cloud.user?.name || '')}" placeholder="게스트" /></label>
    <div class="field"><span>아바타</span><div class="emoji-pick" id="pe-em"><button class="press ${em ? '' : 'on'}" data-e="" style="font-size:13px">기본</button>${AVATAR_EMOJI.map((e) => `<button class="press ${e === em ? 'on' : ''}" data-e="${e}">${e}</button>`).join('')}</div></div>
    <div class="field"><span>배경색</span><div class="swatches" id="pe-col">${AVATAR_COLORS.map(([a, b], i) => `<button class="swatch press ${i === color ? 'on' : ''}" data-c="${i}" style="background:${a}"></button>`).join('')}</div></div>
    <button class="btn block big press" id="pe-save">저장</button>`, (sheet) => {
    $('#pe-em', sheet).onclick = (e) => { const b = e.target.closest('[data-e]'); if (!b) return; em = b.dataset.e; $$('#pe-em button', sheet).forEach((x) => x.classList.toggle('on', x === b)); };
    $('#pe-col', sheet).onclick = (e) => { const b = e.target.closest('[data-c]'); if (!b) return; color = +b.dataset.c; $$('#pe-col .swatch', sheet).forEach((x) => x.classList.toggle('on', x === b)); };
    $('#pe-save', sheet).onclick = async () => {
      state.profile = { emoji: em, color, nickname: $('#pe-name', sheet).value.trim() };
      await save('profile'); closeTop(); toast('프로필을 저장했어요', 1600, { icon: em || 'kid_star' });
      cloud.pushXP(totals().xp, profileInfo()).catch(() => {}); updateChrome(); setTimeout(refreshCurrent, 50);
    };
  });
}

function openOnboarding() {
  const picked = new Set(state.prefs.cats);
  const cats = catalog.cats.filter((c) => c !== 'Other' && c !== 'AI').slice(0, 18);
  openSheet(`<h2>${icon('waving_hand')} 어떤 게임을 좋아하세요?</h2><p class="note" style="margin-top:0">골라 주시면 홈에서 맞춤 추천을 보여드려요. 나중에 '나 → 설정'에서 바꿀 수 있어요.</p>
    <div class="onb-cats" id="onb">${cats.map((c) => `<button class="press ${picked.has(c) ? 'on' : ''}" data-c="${esc(c)}"><span>${catEmoji(c)}</span>${esc(catLabel(c))}</button>`).join('')}</div>
    <button class="btn block big press" id="onb-done">시작하기</button>`, (sheet) => {
    $('#onb', sheet).onclick = (e) => { const b = e.target.closest('[data-c]'); if (!b) return; picked.has(b.dataset.c) ? picked.delete(b.dataset.c) : picked.add(b.dataset.c); b.classList.toggle('on'); };
    $('#onb-done', sheet).onclick = async () => {
      state.prefs = { cats: [...picked] }; state.onboarded = true;
      await Promise.all([save('prefs'), save('onboarded')]);
      closeTop(); confetti(); sfx.success(); toast(picked.size ? '맞춤 추천을 준비했어요!' : '환영해요!', 2000, { icon: 'kid_star' });
      setTimeout(refreshCurrent, 100);
    };
  });
}

function openBackup() {
  openSheet(`<h2>${icon('save')} 백업 / 복원</h2><p class="note" style="margin-top:0">플레이 기록, 즐겨찾기, 컬렉션, 업적, 설정을 파일로 저장하고 다른 기기에서 불러올 수 있어요. (업로드한 게임 파일과 로그인 정보는 포함되지 않아요)</p>
    <div class="actions"><button class="btn press" id="bk-save">${ICON.download} 파일로 저장</button><button class="btn ghost press" id="bk-copy">복사</button></div>
    <div class="or">불러오기</div>
    <label class="drop press"><input type="file" id="bk-file" accept=".json,application/json" hidden />${ICON.upload}<span>백업 파일 선택</span></label>
    <label class="field"><span>또는 백업 내용을 붙여넣기</span><textarea id="bk-text" rows="3"></textarea></label>
    <button class="btn ghost block press" id="bk-load">붙여넣은 내용 불러오기</button>`, (sheet) => {
    const dump = async () => {
      const all = await kvAll();
      for (const k of ['accounts', 'session', 'catalogExtra', 'localBoard']) delete all[k];
      for (const k of Object.keys(all)) if (k.startsWith('scores:')) delete all[k];
      return JSON.stringify({ app: 'playnest', v: 2, at: new Date().toISOString(), data: all });
    };
    $('#bk-save', sheet).onclick = async () => {
      const blob = new Blob([await dump()], { type: 'application/json' });
      const a = document.createElement('a'); a.href = URL.createObjectURL(blob); a.download = `playnest-backup-${new Date().toISOString().slice(0, 10)}.json`; a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 2000); toast('백업 파일을 저장했어요', 1800, { icon: 'save' });
    };
    $('#bk-copy', sheet).onclick = async () => { await navigator.clipboard.writeText(await dump()); toast('백업 내용을 복사했어요', 1800, { icon: 'content_copy' }); };
    const restore = async (text) => {
      try {
        const j = JSON.parse(text);
        if (j.app !== 'playnest' || !j.data) throw new Error('Astra Games 백업이 아니에요');
        if (!confirm('지금 기록을 백업 내용으로 바꿀까요?')) return;
        await Promise.all(Object.entries(j.data).map(([k, v]) => kvSet(k, v)));
        toast('복원했어요! 다시 불러올게요', 1600, { icon: 'check_circle' }); setTimeout(() => location.reload(), 900);
      } catch (e) { toast('불러오기 실패: ' + e.message, 3000, { icon: 'error' }); }
    };
    $('#bk-file', sheet).onchange = async (e) => { const f = e.target.files[0]; if (f) restore(await f.text()); };
    $('#bk-load', sheet).onclick = () => restore($('#bk-text', sheet).value);
  });
}

// ───────────── 알림 ─────────────
async function openNotes() {
  const notes = await kvGet('notes', []);
  $('#btn-bell .dot').hidden = true; kvSet('notesSeen', Date.now());
  const ready = F.todaysMissions().filter((m) => m.done && !m.claimed);
  openSheet(`<h2>${icon('notifications')} 알림</h2>
    ${ready.length ? `<div class="card-box" style="margin-top:12px"><h3>${icon('flag')} 받을 수 있는 보상</h3>${ready.map((m) => `<div class="list-btn"><span class="lbl">${icon(m.ic)} ${esc(m.name)}</span><small>+${m.xp} XP</small></div>`).join('')}<a class="btn block press" href="#/home" style="margin-top:10px">보상 받으러 가기</a></div>` : ''}
    ${!state.daily.checkin ? `<div class="list-btn"><span class="lbl">${icon('local_fire_department')} 오늘 출석 체크를 아직 안 했어요</span><a class="chip press" href="#/home">출석하기</a></div>` : ''}
    ${notes.length ? notes.slice(0, 30).map((n) => `<div class="list-btn"><span>${esc(n.text)}</span><small>${new Date(n.t).toLocaleDateString('ko-KR')}</small></div>`).join('') : !ready.length && state.daily.checkin ? '<p class="note">새 알림이 없어요.</p>' : ''}`);
}
async function addNote(text) {
  const notes = await kvGet('notes', []);
  await kvSet('notes', [{ text, t: Date.now() }, ...notes].slice(0, 50));
  $('#btn-bell .dot').hidden = false;
}

// ───────────── 공통 UI 틀 (사이드바/탭바/상단바) ─────────────
const NAV = [['home', '홈', 'home'], ['search', '검색', 'search'], ['library', '내 게임', 'bookmarks'], ['rank', '랭킹', 'leaderboard'], ['me', '나', 'person']];
function buildChrome() {
  $('#tabbar').innerHTML = NAV.map(([id, label, ic]) => `<a href="#/${id}" data-tab="${id}" class="press">${icon(ic)}<span>${label}</span></a>`).join('');
  $('#btn-dice').innerHTML = icon('casino');
  $('#btn-bell').insertAdjacentHTML('afterbegin', icon('notifications'));
  $('.top-search').insertAdjacentHTML('afterbegin', icon('search'));
  $('#top-search-ph').textContent = `${num(catalog.games.length)}개 게임 검색`;
  updateChrome();
}
function updateChrome() {
  const t = totals();
  $('#sidebar').innerHTML = `<a class="brand press" href="#/home" aria-label="Astra Games 홈"><svg class="logo-mark" viewBox="0 0 940 536" aria-hidden="true"><path d="M473 0 940 536H758L473 213 183 536H0Z"/><path d="M403 401H558L670 536H515Z"/></svg></a>
    ${NAV.map(([id, label, ic]) => `<a href="#/${id}" data-tab="${id}" class="nav press ${current === id ? 'on' : ''}">${icon(ic)}${label}</a>`).join('')}
    ${state.collections.length ? `<h4>내 컬렉션</h4>${state.collections.slice(0, 6).map((c) => `<a class="side-cat press" href="#/collection?id=${c.id}"><span>${esc(c.emoji)}</span><span>${esc(c.name)}</span><span>${c.keys.length}</span></a>`).join('')}` : ''}
    <h4>카테고리</h4>${catalog.cats.slice(0, 10).map((c) => `<a class="side-cat press" href="#/search?cat=${encodeURIComponent(c)}"><span>${catEmoji(c)}</span><span>${esc(catLabel(c))}</span><span>${num(catalog.byCat.get(c).length)}</span></a>`).join('')}
    <a class="side-level press" href="#/me"><b>Lv.${t.level} · ${esc(displayName())}</b><br><small>${num(t.xp)} XP · 다음 레벨까지 ${num(t.toNext)}</small><div class="xpbar"><i style="width:${Math.max(3, t.progress * 100)}%"></i></div></a>`;
  $('#streak-pill').innerHTML = `${ICON.fire}${state.streak.count}`;
  $('#streak-pill').hidden = !state.streak.count;
  const old = $('#top-avatar'); if (old) old.outerHTML = avatarHTML(myAvatar(), '', 'top-avatar');
  $$('.tabbar a').forEach((a) => a.classList.toggle('on', a.dataset.tab === current));
}

// ───────────── 라우터 ─────────────
let current = 'home';
const VIEWS = { home: renderHome, search: renderSearch, library: renderLibrary, rank: renderRank, me: renderMe, collection: renderCollection, game: renderGame };
const parseHash = () => { const [path, qs] = (location.hash.slice(2) || 'home').split('?'); return [VIEWS[path] ? path : 'home', new URLSearchParams(qs || '')]; };
function route() {
  const [path, params] = parseHash();
  current = path === 'collection' ? 'library' : path === 'game' ? '' : path;
  $$('.tabbar a, .sidebar a.nav').forEach((a) => a.classList.toggle('on', a.dataset.tab === current));
  view.classList.remove('view-enter'); void view.offsetWidth; view.classList.add('view-enter');
  scrollTo({ top: 0 });
  VIEWS[path](params);
}
function refreshCurrent() {
  const y = scrollY;
  const [path, params] = parseHash();
  if (path === 'search') return; // 검색 화면은 입력 상태 유지
  VIEWS[path](params);
  scrollTo({ top: y });
}
let navDepth = 0;
addEventListener('hashchange', () => { navDepth++; dropOverlays(); route(); });

document.addEventListener('click', (e) => {
  const playBtn = e.target.closest('[data-play]');
  if (playBtn) { e.preventDefault(); play(playBtn.dataset.play); return; }
  const card = e.target.closest('[data-game]');
  if (card && !card.closest('.roulette')) { e.preventDefault(); openGame(card.dataset.game); return; }
  const sc = e.target.closest('[data-scroll]');
  if (sc) { const row = sc.closest('.section').querySelector('.row'); row.scrollBy({ left: +sc.dataset.scroll * row.clientWidth * 0.85, behavior: 'smooth' }); }
});
$('#btn-me').onclick = () => (location.hash = '#/me');
$('#btn-bell').onclick = openNotes;
$('#btn-dice').onclick = openRoulette;
document.addEventListener('keydown', (e) => {
  if (e.target.closest?.('input, textarea, select') || e.ctrlKey || e.metaKey || e.altKey) { if (e.key === 'Escape') e.target.blur?.(); return; }
  if (e.key === '/') { e.preventDefault(); if (current !== 'search') location.hash = '#/search'; else $('#q')?.focus(); }
  // 전체 화면 중 Esc 는 전체 화면만 끝냄 (게임은 계속)
  if (e.key === 'Escape') { if ($('.player.full') || document.fullscreenElement || Date.now() - fsExitAt < 500) return; closeTop(); }
  if ((e.key === 'r' || e.key === 'R') && !overlayCount()) openRoulette();
});
// 데스크톱: 휠로 가로 줄 스크롤
document.addEventListener('wheel', (e) => {
  const row = e.target.closest('.row, .mini-row');
  if (row && Math.abs(e.deltaY) > Math.abs(e.deltaX) && !e.shiftKey) {
    const max = row.scrollWidth - row.clientWidth;
    if ((e.deltaY > 0 && row.scrollLeft < max - 1) || (e.deltaY < 0 && row.scrollLeft > 0)) { e.preventDefault(); row.style.scrollBehavior = 'auto'; row.scrollLeft += e.deltaY; row.style.scrollBehavior = ''; }
  }
}, { passive: false });
addEventListener('offline', () => toast('오프라인이에요. 오프라인 게임은 계속 플레이할 수 있어요.', 3000, { icon: 'wifi_off' }));
addEventListener('online', () => toast('다시 온라인이에요!', 1800, { icon: 'public' }));

// ───────────── 시작 ─────────────
(async function start() {
  installInteractions();
  await loadState();
  // v3 새 디자인: 예전 기본색(바이올렛)이면 새 기본색으로 한 번 바꿈
  if (state.settings.uiv !== 3) { if (state.settings.accent === 'violet') state.settings.accent = 'astra'; state.settings.uiv = 3; save('settings'); }
  applyTheme();
  setAdBlock(state.settings.adblock);
  await loadCatalog();
  buildChrome();
  cloud.onUser(() => { updateChrome(); if (current === 'me' || current === 'rank') refreshCurrent(); });
  cloud.initAuth().catch((e) => console.warn('auth', e));
  route();
  setTimeout(() => $('#splash').classList.add('gone'), 150);
  if (!state.onboarded) setTimeout(openOnboarding, 700);
  // 업적 소급 확인 (예: 기존 사용자)
  F.checkAchievements().then((got) => { if (got.length) { got.slice(0, 3).forEach((a, i) => setTimeout(() => achievementToast(a), 1500 + i * 1400)); updateChrome(); } });
  // 새 게임 확인 (하루 1번)
  const last = await kvGet('lastRefresh', 0);
  if (navigator.onLine && Date.now() - last > 864e5) {
    const before = new Set(catalog.byKey.keys());
    refreshCatalog().then(async (n) => {
      await kvSet('lastRefresh', Date.now());
      if (n) { catalog.games.slice(0, n).forEach((g) => !before.has(g.key) && newKeys.add(g.key)); addNote(`🆕 새 게임 ${n}개가 추가됐어요!`); }
    }).catch(() => {});
  }
  const notes = await kvGet('notes', []); const seen = await kvGet('notesSeen', 0);
  if (notes.some((n) => n.t > seen) || F.todaysMissions().some((m) => m.done && !m.claimed)) $('#btn-bell .dot').hidden = false;
})();
