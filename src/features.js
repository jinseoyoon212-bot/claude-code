// 추천, 비슷한 게임, 컬렉션, 플레이 통계
import { state, save, today } from './store.js';
import { catalog } from './catalog.js';

// ───────────── 추천 ─────────────
function seeded(seedStr) {
  let s = [...seedStr].reduce((a, c) => (a * 31 + c.charCodeAt(0)) >>> 0, 17);
  return () => ((s = (s * 1103515245 + 12345) >>> 0) / 4294967296);
}
export function categoryWeights() {
  const w = new Map();
  const add = (c, v) => c && w.set(c, (w.get(c) || 0) + v);
  for (const c of state.prefs.cats) add(c, 3);
  for (const [k, s] of Object.entries(state.stats)) add(catalog.byKey.get(k)?.category, 1 + s.seconds / 120);
  for (const [k, v] of Object.entries(state.ratings)) add(catalog.byKey.get(k)?.category, v * 4);
  for (const k of state.favorites) add(catalog.byKey.get(k)?.category, 3);
  return [...w.entries()].filter(([, v]) => v > 0).sort((a, b) => b[1] - a[1]);
}
export function forYou(n = 16) {
  const weights = categoryWeights().slice(0, 4);
  if (!weights.length) return [];
  const rnd = seeded(today() + 'fy');
  const total = weights.reduce((a, [, v]) => a + v, 0);
  const out = new Map();
  let guard = 0;
  while (out.size < n && guard++ < n * 20) {
    let r = rnd() * total, cat = weights[0][0];
    for (const [c, v] of weights) { if ((r -= v) <= 0) { cat = c; break; } }
    const list = catalog.byCat.get(cat) || [];
    const g = list[Math.floor(rnd() * Math.min(list.length, 3000))];
    if (g && !state.stats[g.key] && state.ratings[g.key] !== -1) out.set(g.key, g);
  }
  return [...out.values()];
}
export function similar(g, n = 12) {
  const list = catalog.byCat.get(g.category) || [];
  const tags = new Set((g.tags || '').toLowerCase().split(',').map((t) => t.trim()).filter(Boolean));
  const scored = [];
  for (let i = 0; i < Math.min(list.length, 4000); i++) {
    const o = list[i];
    if (o.key === g.key) continue;
    let s = 0;
    for (const t of (o.tags || '').toLowerCase().split(',')) if (tags.has(t.trim())) s += 1;
    const words = g.title.toLowerCase().split(/\s+/).filter((w) => w.length > 3);
    for (const w of words) if (o.search.includes(w)) s += 0.5;
    if (s > 0) scored.push([s + Math.random() * 0.3, o]);
  }
  scored.sort((a, b) => b[0] - a[0]);
  const out = scored.slice(0, n).map((x) => x[1]);
  for (let i = 0; out.length < n && i < list.length; i++) if (list[i].key !== g.key && !out.includes(list[i])) out.push(list[i]);
  return out;
}
export const randomGame = () => catalog.games[Math.floor(Math.random() * catalog.games.length)];

// 인기 태그 (카탈로그 앞부분에서 집계)
let tagCache;
export function topTags(n = 24) {
  if (tagCache) return tagCache.slice(0, n);
  const c = new Map();
  for (const g of catalog.games.slice(0, 8000)) for (let t of g.tags.split(',')) { t = t.trim().toLowerCase(); if (t.length > 1 && t !== 'html5' && t !== 'html' && t !== 'mobile') c.set(t, (c.get(t) || 0) + 1); }
  tagCache = [...c.entries()].sort((a, b) => b[1] - a[1]).map(([t]) => t);
  return tagCache.slice(0, n);
}

// ───────────── 컬렉션 ─────────────
export async function createCollection(name, emoji = '📁') {
  const c = { id: crypto.randomUUID(), name: name.trim() || '새 컬렉션', emoji, keys: [] };
  state.collections.push(c); await save('collections'); return c;
}
export async function toggleInCollection(id, key) {
  const c = state.collections.find((x) => x.id === id); if (!c) return false;
  const on = !c.keys.includes(key);
  c.keys = on ? [key, ...c.keys] : c.keys.filter((k) => k !== key);
  await save('collections'); return on;
}
export async function deleteCollection(id) { state.collections = state.collections.filter((c) => c.id !== id); await save('collections'); }
export async function renameCollection(id, name, emoji) {
  const c = state.collections.find((x) => x.id === id); if (!c) return;
  c.name = name.trim() || c.name; if (emoji) c.emoji = emoji; await save('collections');
}

// 지난 7일 플레이 시간 (분)
export function lastDays(n = 7) {
  const out = [];
  for (let i = n - 1; i >= 0; i--) {
    const d = new Date(Date.now() - i * 864e5);
    out.push({ label: ['일', '월', '화', '수', '목', '금', '토'][d.getDay()], min: Math.round((state.history[today(d)] || 0) / 60), isToday: i === 0 });
  }
  return out;
}
export function topCategories(n = 5) {
  const m = new Map();
  for (const [k, s] of Object.entries(state.stats)) {
    const g = catalog.byKey.get(k) || state.offline.find((o) => o.key === k);
    if (g) m.set(g.category, (m.get(g.category) || 0) + s.seconds);
  }
  return [...m.entries()].sort((a, b) => b[1] - a[1]).slice(0, n);
}
