// 공통 UI: 아이콘, 토스트, 시트, 사운드, 진동, 폭죽, 테마, 3D 틸트
import { state } from './store.js';

export const $ = (sel, el = document) => el.querySelector(sel);
export const $$ = (sel, el = document) => [...el.querySelectorAll(sel)];
export const esc = (s = '') => String(s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
export const num = (n) => Number(n || 0).toLocaleString('ko-KR');
export const fmtTime = (s) => (s >= 3600 ? `${Math.floor(s / 3600)}시간 ${Math.floor((s % 3600) / 60)}분` : `${Math.floor(s / 60)}분`);

const P = (d) => `<svg viewBox="0 0 24 24"><path d="${d}"/></svg>`;
export const ICON = {
  play: P('M8 5v14l11-7z'),
  heart: P('M12 21s-7.5-4.6-10-9.3C.4 8.4 2.3 4 6.4 4c2.3 0 3.7 1.3 4.6 2.6h2C13.9 5.3 15.3 4 17.6 4c4.1 0 6 4.4 4.4 7.7C19.5 16.4 12 21 12 21z'),
  chevron: P('m9 6 6 6-6 6-1.4-1.4 4.6-4.6-4.6-4.6z'),
  close: P('M6.4 5 12 10.6 17.6 5 19 6.4 13.4 12l5.6 5.6-1.4 1.4-5.6-5.6L6.4 19 5 17.6l5.6-5.6L5 6.4z'),
  back: P('M15.4 6 14 4.6 6.6 12l7.4 7.4 1.4-1.4-6-6z'),
  full: P('M4 4h6v2H6v4H4zm10 0h6v6h-2V6h-4zM4 14h2v4h4v2H4zm14 4v-4h2v6h-6v-2z'),
  upload: P('M11 16V7.8l-3.6 3.6L6 10l6-6 6 6-1.4 1.4L13 7.8V16zm-7 4v-4h2v2h12v-2h2v4z'),
  download: P('M13 4v8.2l3.6-3.6L18 10l-6 6-6-6 1.4-1.4 3.6 3.6V4zM4 20v-4h2v2h12v-2h2v4z'),
  trophy: P('M7 3h10v2h4v3a4 4 0 0 1-4 4h-.3A5 5 0 0 1 13 15v3h3v3H8v-3h3v-3a5 5 0 0 1-3.7-3H7a4 4 0 0 1-4-4V5h4zm0 4H5v1a2 2 0 0 0 2 2zm10 0v3a2 2 0 0 0 2-2V7z'),
  dice: P('M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Zm2.5 3a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3Zm9 0a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3ZM12 10.5a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3ZM7.5 15a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3Zm9 0a1.5 1.5 0 1 0 0 3 1.5 1.5 0 0 0 0-3Z'),
  share: P('M18 16a3 3 0 0 0-2.4 1.2l-6.7-3.4a3 3 0 0 0 0-1.6l6.7-3.4A3 3 0 1 0 15 7l-6.7 3.4a3 3 0 1 0 0 3.2L15 17a3 3 0 1 0 3-1Z'),
  restart: P('M12 5V2L7 6l5 4V7a5 5 0 1 1-5 5H5a7 7 0 1 0 7-7Z'),
  folder: P('M3 5a2 2 0 0 1 2-2h5l2 2h7a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2Zm8 5v3H8v2h3v3h2v-3h3v-2h-3v-3Z'),
  up: P('M2 21h4V9H2Zm20-11a2 2 0 0 0-2-2h-6.3l1-4.6v-.3a1.5 1.5 0 0 0-.4-1L13.2 1 6.6 7.6A2 2 0 0 0 6 9v10a2 2 0 0 0 2 2h9a2 2 0 0 0 1.8-1.2l3-7.1a2 2 0 0 0 .2-.7Z'),
  down: P('M22 3h-4v12h4ZM2 14a2 2 0 0 0 2 2h6.3l-1 4.6v.3a1.5 1.5 0 0 0 .4 1l1.1 1.1 6.6-6.6A2 2 0 0 0 18 15V5a2 2 0 0 0-2-2H7a2 2 0 0 0-1.8 1.2l-3 7.1a2 2 0 0 0-.2.7Z'),
  search: P('M10.5 3a7.5 7.5 0 0 1 5.96 12.05l4.25 4.24-1.42 1.42-4.24-4.25A7.5 7.5 0 1 1 10.5 3Zm0 2a5.5 5.5 0 1 0 0 11 5.5 5.5 0 0 0 0-11Z'),
  gear: P('M19.4 13a7.6 7.6 0 0 0 0-2l2.1-1.6-2-3.5-2.5 1a7.4 7.4 0 0 0-1.7-1L15 3h-4l-.4 2.9a7.4 7.4 0 0 0-1.7 1l-2.5-1-2 3.5L6.6 11a7.6 7.6 0 0 0 0 2l-2.1 1.6 2 3.5 2.5-1a7.4 7.4 0 0 0 1.7 1L11 21h4l.4-2.9a7.4 7.4 0 0 0 1.7-1l2.5 1 2-3.5ZM13 15.5a3.5 3.5 0 1 1 0-7 3.5 3.5 0 0 1 0 7Z'),
  fire: P('M13.5 1s.7 2.6.7 4.7c0 2-1.3 3.7-3.4 3.7S7.2 7.7 7.2 5.7l.1-.4C5.2 7.8 4 11 4 14.5a8 8 0 0 0 16 0c0-5.4-2.6-10.2-6.5-13.5ZM11.7 19a2.9 2.9 0 0 1-2.9-2.8c0-1.4.9-2.4 2.4-2.7 1.5-.3 3-1 3.9-2.2.3 1.1.5 2.2.5 3.4a3.9 3.9 0 0 1-3.9 4.3Z'),
  google: '<svg viewBox="0 0 48 48" width="20" height="20"><path fill="#FFC107" d="M43.6 20.5H42V20H24v8h11.3C33.7 32.7 29.2 36 24 36c-6.6 0-12-5.4-12-12s5.4-12 12-12c3 0 5.8 1.1 7.9 3l5.7-5.7C34 6.1 29.3 4 24 4 12.9 4 4 12.9 4 24s8.9 20 20 20 20-8.9 20-20c0-1.3-.1-2.4-.4-3.5z"/><path fill="#FF3D00" d="m6.3 14.7 6.6 4.8C14.7 15.1 19 12 24 12c3 0 5.8 1.1 7.9 3l5.7-5.7C34 6.1 29.3 4 24 4 16.3 4 9.7 8.3 6.3 14.7z"/><path fill="#4CAF50" d="M24 44c5.2 0 9.9-2 13.4-5.2l-6.2-5.2A11.9 11.9 0 0 1 24 36c-5.2 0-9.6-3.3-11.3-8l-6.5 5C9.5 39.6 16.2 44 24 44z"/><path fill="#1976D2" d="M43.6 20.5H42V20H24v8h11.3a12 12 0 0 1-4.1 5.6l6.2 5.2C37 39.2 44 34 44 24c0-1.3-.1-2.4-.4-3.5z"/></svg>',
};

// ───────────── 테마 ─────────────
export const ACCENTS = {
  violet: ['#7c5cff', '#ec4899', '바이올렛'], pink: ['#ff4d8d', '#ff9f43', '핑크'], blue: ['#3b82f6', '#22d3ee', '블루'],
  green: ['#10b981', '#a3e635', '그린'], orange: ['#f97316', '#facc15', '오렌지'], red: ['#ef4444', '#f472b6', '레드'],
};
export function applyTheme() {
  const s = state.settings;
  const root = document.documentElement;
  root.dataset.theme = s.theme;
  root.dataset.motion = s.motion;
  root.dataset.size = s.cardSize;
  const [a, b] = ACCENTS[s.accent] || ACCENTS.violet;
  root.style.setProperty('--accent', a);
  root.style.setProperty('--accent-2', b);
  document.querySelector('meta[name=theme-color]')?.setAttribute('content', s.theme === 'light' ? '#f6f4fb' : s.theme === 'oled' ? '#000000' : '#14121c');
}

// ───────────── 사운드 (WebAudio로 짧은 효과음 합성) ─────────────
let ctx;
function tone(freq, dur, type = 'sine', vol = 0.06, slide = 0) {
  if (!state.settings.sound) return;
  try {
    ctx ||= new (window.AudioContext || window.webkitAudioContext)();
    const o = ctx.createOscillator(), g = ctx.createGain(), t = ctx.currentTime;
    o.type = type; o.frequency.setValueAtTime(freq, t);
    if (slide) o.frequency.exponentialRampToValueAtTime(freq * slide, t + dur);
    g.gain.setValueAtTime(vol, t); g.gain.exponentialRampToValueAtTime(0.0001, t + dur);
    o.connect(g).connect(ctx.destination); o.start(t); o.stop(t + dur);
  } catch {}
}
export const sfx = {
  pop: () => tone(520 + Math.random() * 80, 0.09, 'sine', 0.05, 1.6),
  tab: () => tone(700, 0.07, 'triangle', 0.04, 1.3),
  open: () => tone(380, 0.16, 'sine', 0.05, 1.8),
  close: () => tone(600, 0.12, 'sine', 0.04, 0.6),
  success: () => [523, 659, 784, 1047].forEach((f, i) => setTimeout(() => tone(f, 0.18, 'triangle', 0.05), i * 80)),
  tick: () => tone(1200, 0.03, 'square', 0.015),
  fail: () => tone(220, 0.2, 'sawtooth', 0.03, 0.7),
};
export const haptic = (ms = 8) => { if (state.settings.haptic) navigator.vibrate?.(ms); };

// ───────────── 토스트 ─────────────
export function toast(msg, ms = 2400, { icon = '' } = {}) {
  const el = document.createElement('div');
  el.className = 'toast'; el.innerHTML = `${icon ? `<span class="toast-ic">${icon}</span>` : ''}<span>${esc(msg)}</span>`;
  $('#toast-root').append(el);
  setTimeout(() => { el.classList.add('out'); setTimeout(() => el.remove(), 260); }, ms);
}
export function achievementToast(a) {
  const el = document.createElement('div');
  el.className = 'ach-toast';
  el.innerHTML = `<div class="ach-emoji">${a.emoji}</div><div><small>업적 달성!</small><b>${esc(a.name)}</b><span>${esc(a.desc)}${a.xp ? ` · +${a.xp}XP` : ''}</span></div>`;
  $('#toast-root').append(el);
  sfx.success(); haptic([10, 40, 10]); confetti();
  setTimeout(() => { el.classList.add('out'); setTimeout(() => el.remove(), 300); }, 3600);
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
  sheet.innerHTML = `<div class="grab"></div><button class="sheet-x press" aria-label="닫기">${ICON.close}</button>${html}`;
  root.append(scrim, sheet);
  sfx.open();
  const close = () => { sfx.close(); scrim.classList.add('out'); sheet.classList.add('out'); setTimeout(() => { scrim.remove(); sheet.remove(); }, 300); };
  scrim.onclick = closeTop;
  sheet.querySelector('.sheet-x').onclick = closeTop;
  // 아래로 끌어서 닫기 (고무줄 저항)
  let y0 = null, dy = 0;
  sheet.addEventListener('touchstart', (e) => { if (sheet.scrollTop <= 0) y0 = e.touches[0].clientY; }, { passive: true });
  sheet.addEventListener('touchmove', (e) => {
    if (y0 == null) return;
    const raw = e.touches[0].clientY - y0;
    dy = raw > 0 ? raw : -Math.sqrt(-raw) * 3;
    sheet.style.animation = 'none'; sheet.style.transition = 'none';
    sheet.style.transform = `translate(-50%, ${dy}px)`;
  }, { passive: true });
  sheet.addEventListener('touchend', () => {
    if (y0 == null) return; y0 = null;
    if (dy > 110) closeTop();
    else { sheet.style.transition = 'transform .65s var(--spring)'; sheet.style.transform = 'translate(-50%, 0)'; }
    dy = 0;
  });
  pushOverlay(close);
  onMount?.(sheet);
  return sheet;
}

// ───────────── 폭죽 ─────────────
export function confetti({ x = innerWidth / 2, y = innerHeight * 0.4, count = 90 } = {}) {
  if (state.settings.motion === 'reduced') return;
  const c = document.createElement('canvas');
  c.className = 'confetti'; c.width = innerWidth * devicePixelRatio; c.height = innerHeight * devicePixelRatio;
  document.body.append(c);
  const g = c.getContext('2d'); g.scale(devicePixelRatio, devicePixelRatio);
  const cs = getComputedStyle(document.documentElement);
  const colors = [cs.getPropertyValue('--accent'), cs.getPropertyValue('--accent-2'), '#facc15', '#34d399', '#60a5fa', '#fff'];
  const ps = Array.from({ length: count }, () => {
    const a = Math.random() * Math.PI * 2, v = 4 + Math.random() * 9;
    return { x, y, vx: Math.cos(a) * v, vy: Math.sin(a) * v - 6, r: Math.random() * 6.28, vr: (Math.random() - 0.5) * 0.4, w: 6 + Math.random() * 6, h: 4 + Math.random() * 4, c: colors[Math.floor(Math.random() * colors.length)], life: 0 };
  });
  let frame = 0;
  (function loop() {
    g.clearRect(0, 0, innerWidth, innerHeight);
    for (const p of ps) {
      p.vy += 0.32; p.vx *= 0.985; p.vy *= 0.985; p.x += p.vx; p.y += p.vy; p.r += p.vr; p.life++;
      g.save(); g.translate(p.x, p.y); g.rotate(p.r); g.globalAlpha = Math.max(0, 1 - p.life / 110);
      g.fillStyle = p.c; g.fillRect(-p.w / 2, -p.h / 2, p.w, p.h * Math.abs(Math.cos(p.r * 2))); g.restore();
    }
    if (++frame < 120) requestAnimationFrame(loop); else c.remove();
  })();
}

// ───────────── 전역 인터랙션: 누름 소리/진동, 3D 틸트, 이미지 페이드인 ─────────────
export function installInteractions() {
  document.addEventListener('pointerdown', (e) => {
    if (e.target.closest('.press')) { sfx.pop(); haptic(6); }
  }, { passive: true });
  // 이미지가 로드되면 블러→선명하게
  document.addEventListener('load', (e) => { if (e.target.tagName === 'IMG') e.target.classList.add('ld'); }, true);
  // 썸네일이 없는 게임은 그라디언트 + 아이콘으로 대체
  document.addEventListener('error', (e) => {
    const img = e.target; if (img.tagName !== 'IMG' || img.classList.contains('broken')) return;
    img.classList.add('ld', 'broken');
    const fb = document.createElement('div'); fb.className = 'img-fallback'; fb.textContent = '🎮';
    img.after(fb);
    img.closest('.hero-slide')?.querySelector('.hero-bg')?.style.setProperty('background-image', 'none');
  }, true);
  // 데스크톱: 카드 3D 틸트 + 하이라이트
  if (matchMedia('(pointer:fine)').matches) {
    let cur;
    document.addEventListener('pointermove', (e) => {
      const card = e.target.closest?.('.card .thumb, .hero-slide .hero-art');
      if (cur && cur !== card) { cur.style.transform = ''; cur = null; }
      if (!card || state.settings.motion === 'reduced') return;
      cur = card;
      const r = card.getBoundingClientRect();
      const px = (e.clientX - r.left) / r.width - 0.5, py = (e.clientY - r.top) / r.height - 0.5;
      card.style.transform = `perspective(700px) rotateY(${px * 10}deg) rotateX(${-py * 10}deg) translateZ(6px)`;
      card.style.setProperty('--mx', `${(px + 0.5) * 100}%`); card.style.setProperty('--my', `${(py + 0.5) * 100}%`);
    }, { passive: true });
  }
}
