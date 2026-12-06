// 공통 UI: 아이콘, 토스트, 시트, 사운드, 진동, 폭죽, 테마
import { state } from './store.js';
import { icon, hasIcon } from './icons.js';

export { icon };
export const $ = (sel, el = document) => el.querySelector(sel);
export const $$ = (sel, el = document) => [...el.querySelectorAll(sel)];
export const esc = (s = '') => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
export const num = (n) => Number(n || 0).toLocaleString('ko-KR');
export const fmtTime = (s) => (s >= 3600 ? `${Math.floor(s / 3600)}시간 ${Math.floor((s % 3600) / 60)}분` : `${Math.floor(s / 60)}분`);

// 자주 쓰는 아이콘 (Material Symbols Rounded)
export const ICON = new Proxy({
  play: 'play_arrow', heart: 'favorite', chevron: 'chevron_right', chevronL: 'chevron_left', close: 'close', back: 'arrow_back',
  full: 'fullscreen', upload: 'upload', download: 'download', trophy: 'trophy', dice: 'casino', share: 'share', restart: 'restart_alt',
  folder: 'create_new_folder', up: 'thumb_up', down: 'thumb_down', search: 'search', gear: 'settings', fire: 'local_fire_department',
}, { get: (map, k) => { const v = map[k] ?? k; return typeof v === 'string' && v.startsWith('<') ? v : icon(v); } });
ICON.google = '<svg viewBox="0 0 48 48" width="20" height="20"><path fill="#FFC107" d="M43.6 20.5H42V20H24v8h11.3C33.7 32.7 29.2 36 24 36c-6.6 0-12-5.4-12-12s5.4-12 12-12c3 0 5.8 1.1 7.9 3l5.7-5.7C34 6.1 29.3 4 24 4 12.9 4 4 12.9 4 24s8.9 20 20 20 20-8.9 20-20c0-1.3-.1-2.4-.4-3.5z"/><path fill="#FF3D00" d="m6.3 14.7 6.6 4.8C14.7 15.1 19 12 24 12c3 0 5.8 1.1 7.9 3l5.7-5.7C34 6.1 29.3 4 24 4 16.3 4 9.7 8.3 6.3 14.7z"/><path fill="#4CAF50" d="M24 44c5.2 0 9.9-2 13.4-5.2l-6.2-5.2A11.9 11.9 0 0 1 24 36c-5.2 0-9.6-3.3-11.3-8l-6.5 5C9.5 39.6 16.2 44 24 44z"/><path fill="#1976D2" d="M43.6 20.5H42V20H24v8h11.3a12 12 0 0 1-4.1 5.6l6.2 5.2C37 39.2 44 34 44 24c0-1.3-.1-2.4-.4-3.5z"/></svg>';

// ───────────── 테마 ─────────────
export const ACCENTS = {
  astra: ['#16a34a', '#9be15d', '아스트라 그린'], violet: ['#7c5cff', '#ec4899', '바이올렛'], pink: ['#ff4d8d', '#ff9f43', '핑크'], blue: ['#3b82f6', '#22d3ee', '블루'],
  green: ['#10b981', '#a3e635', '그린'], orange: ['#f97316', '#facc15', '오렌지'], red: ['#ef4444', '#f472b6', '레드'],
};
export function applyTheme() {
  const s = state.settings;
  const root = document.documentElement;
  root.dataset.theme = s.theme;
  root.dataset.motion = s.motion;
  root.dataset.size = s.cardSize;
  const [a, b] = ACCENTS[s.accent] || ACCENTS.astra;
  root.style.setProperty('--accent', a);
  root.style.setProperty('--accent-2', b);
  document.querySelector('meta[name=theme-color]')?.setAttribute('content', s.theme === 'light' ? '#f3f3f3' : s.theme === 'oled' ? '#000000' : '#111213');
}

// ───────────── 사운드 (WebAudio로 짧은 효과음 합성) ─────────────
let ctx;
function tone(freq, dur, type = 'sine', vol = 0.05, slide = 0) {
  if (!state.settings.sound) return;
  try {
    ctx ||= new (window.AudioContext || window.webkitAudioContext)();
    const o = ctx.createOscillator(), g = ctx.createGain(), t = ctx.currentTime;
    o.type = type; o.frequency.setValueAtTime(freq, t);
    if (slide) o.frequency.exponentialRampToValueAtTime(freq * slide, t + dur);
    g.gain.setValueAtTime(0.0001, t); g.gain.exponentialRampToValueAtTime(vol, t + 0.01); g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    o.connect(g).connect(ctx.destination); o.start(t); o.stop(t + dur);
  } catch {}
}
export const sfx = {
  pop: () => tone(440, 0.06, 'sine', 0.025, 0.8),
  tab: () => tone(620, 0.06, 'sine', 0.03),
  open: () => tone(420, 0.12, 'sine', 0.03, 1.3),
  close: () => tone(520, 0.1, 'sine', 0.025, 0.75),
  success: () => [523, 659, 784].forEach((f, i) => setTimeout(() => tone(f, 0.16, 'sine', 0.04), i * 90)),
  tick: () => tone(1100, 0.03, 'sine', 0.02),
  fail: () => tone(260, 0.18, 'sine', 0.03, 0.7),
};
export const haptic = (ms = 8) => { if (state.settings.haptic) navigator.vibrate?.(ms); };

// ───────────── 토스트 ─────────────
// icon: Material 아이콘 이름 또는 짧은 글자
export function toast(msg, ms = 2400, { icon: ic = '' } = {}) {
  const el = document.createElement('div');
  el.className = 'toast';
  const icHTML = ic ? `<span class="toast-ic">${hasIcon(ic) ? icon(ic) : esc(ic)}</span>` : '';
  el.innerHTML = `${icHTML}<span>${esc(msg)}</span>`;
  $('#toast-root').append(el);
  setTimeout(() => { el.classList.add('out'); setTimeout(() => el.remove(), 300); }, ms);
}
export function achievementToast(a) {
  const el = document.createElement('div');
  el.className = 'ach-toast';
  el.innerHTML = `<div class="ach-emoji">${a.emoji}</div><div><small>ACHIEVEMENT UNLOCKED</small><b>${esc(a.name)}</b><span>${esc(a.desc)}${a.xp ? ` · +${a.xp} XP` : ''}</span></div>`;
  $('#toast-root').append(el);
  sfx.success(); haptic([10, 40, 10]); confetti({ count: 60 });
  setTimeout(() => { el.classList.add('out'); setTimeout(() => el.remove(), 350); }, 3600);
}

// ───────────── 오버레이 (뒤로가기로 닫기) ─────────────
const overlays = [];
export const overlayCount = () => overlays.length;
export function pushOverlay(close) { overlays.push(close); history.pushState({ overlay: overlays.length }, ''); }
export function popOverlay() { overlays.pop()?.(); }
export function dropOverlays() { while (overlays.length) overlays.pop()?.(); }
export function closeTop() { if (overlays.length) history.back(); }
addEventListener('popstate', () => { if (overlays.length) popOverlay(); });

export function openSheet(html, onMount, { wide = false } = {}) {
  const root = $('#sheet-root');
  const scrim = document.createElement('div'); scrim.className = 'scrim';
  const sheet = document.createElement('div'); sheet.className = 'sheet' + (wide ? ' wide' : '');
  sheet.innerHTML = `<div class="grab"></div><button class="sheet-x press" aria-label="닫기">${icon('close')}</button>${html}`;
  root.append(scrim, sheet);
  sfx.open();
  const close = () => { sfx.close(); scrim.classList.add('out'); sheet.classList.add('out'); setTimeout(() => { scrim.remove(); sheet.remove(); }, 300); };
  scrim.onclick = closeTop;
  sheet.querySelector('.sheet-x').onclick = closeTop;
  // 아래로 끌어서 닫기
  let y0 = null, dy = 0;
  sheet.addEventListener('touchstart', (e) => { if (sheet.scrollTop <= 0) y0 = e.touches[0].clientY; }, { passive: true });
  sheet.addEventListener('touchmove', (e) => {
    if (y0 == null) return;
    dy = Math.max(0, e.touches[0].clientY - y0);
    sheet.style.animation = 'none'; sheet.style.transition = 'none';
    sheet.style.transform = `translate(-50%, ${dy}px)`;
  }, { passive: true });
  sheet.addEventListener('touchend', () => {
    if (y0 == null) return; y0 = null;
    if (dy > 110) closeTop();
    else { sheet.style.transition = 'transform .35s var(--ease)'; sheet.style.transform = 'translate(-50%, 0)'; }
    dy = 0;
  });
  pushOverlay(close);
  onMount?.(sheet);
  return sheet;
}

// ───────────── 축하 효과 (부드럽게 흩날림) ─────────────
export function confetti({ x = innerWidth / 2, y = innerHeight * 0.35, count = 70 } = {}) {
  if (state.settings.motion === 'reduced') return;
  const c = document.createElement('canvas');
  c.className = 'confetti'; c.width = innerWidth * devicePixelRatio; c.height = innerHeight * devicePixelRatio;
  document.body.append(c);
  const g = c.getContext('2d'); g.scale(devicePixelRatio, devicePixelRatio);
  const cs = getComputedStyle(document.documentElement);
  const colors = [cs.getPropertyValue('--accent'), cs.getPropertyValue('--accent-2'), '#facc15', '#67e8f9', '#fff'];
  const ps = Array.from({ length: count }, () => {
    const a = -Math.PI / 2 + (Math.random() - 0.5) * 2.2, v = 3 + Math.random() * 6;
    return { x, y, vx: Math.cos(a) * v, vy: Math.sin(a) * v, r: Math.random() * 6.28, vr: (Math.random() - 0.5) * 0.15, w: 5 + Math.random() * 5, h: 3 + Math.random() * 3, c: colors[Math.floor(Math.random() * colors.length)], life: 0 };
  });
  let frame = 0;
  (function loop() {
    g.clearRect(0, 0, innerWidth, innerHeight);
    for (const p of ps) {
      p.vy += 0.12; p.vx *= 0.98; p.vy *= 0.98; p.x += p.vx; p.y += p.vy; p.r += p.vr; p.life++;
      g.save(); g.translate(p.x, p.y); g.rotate(p.r); g.globalAlpha = Math.max(0, 1 - p.life / 130);
      g.fillStyle = p.c; g.fillRect(-p.w / 2, -p.h / 2, p.w, p.h); g.restore();
    }
    if (++frame < 140) requestAnimationFrame(loop); else c.remove();
  })();
}

// ───────────── 전역 인터랙션: 누름 소리/진동, 이미지 페이드인 ─────────────
export function installInteractions() {
  document.addEventListener('pointerdown', (e) => {
    if (e.target.closest('.press')) { sfx.pop(); haptic(5); }
  }, { passive: true });
  document.addEventListener('load', (e) => { if (e.target.tagName === 'IMG') e.target.classList.add('ld'); }, true);
  // 썸네일이 없는 게임은 그라디언트 + 아이콘으로 대체
  document.addEventListener('error', (e) => {
    const img = e.target; if (img.tagName !== 'IMG' || img.classList.contains('broken')) return;
    img.classList.add('ld', 'broken');
    const fb = document.createElement('div'); fb.className = 'img-fallback'; fb.innerHTML = icon('sports_esports');
    img.after(fb);
    img.closest('.hero-slide, .game-hero')?.querySelector('.hero-bg')?.style.setProperty('background-image', 'none');
  }, true);
}
