// 업적, 일일 미션, 추천, 비슷한 게임, 컬렉션
import { state, save, totals, addBonus, today } from './store.js';
import { catalog } from './catalog.js';

// ───────────── 업적 ─────────────
export const ACHIEVEMENTS = [
  { id: 'first', emoji: '🎮', name: '첫 발걸음', desc: '게임을 처음 플레이', xp: 20, test: (t) => t.plays >= 1 },
  { id: 'plays10', emoji: '🔟', name: '단골손님', desc: '게임 10판 플레이', xp: 40, test: (t) => t.plays >= 10 },
  { id: 'plays50', emoji: '🔥', name: '게임 중독자', desc: '게임 50판 플레이', xp: 100, test: (t) => t.plays >= 50 },
  { id: 'plays200', emoji: '👑', name: '전설의 플레이어', desc: '게임 200판 플레이', xp: 300, test: (t) => t.plays >= 200 },
  { id: 'games10', emoji: '🧭', name: '탐험가', desc: '서로 다른 게임 10개', xp: 50, test: (t) => t.games >= 10 },
  { id: 'games50', emoji: '🗺️', name: '대모험가', desc: '서로 다른 게임 50개', xp: 150, test: (t) => t.games >= 50 },
  { id: 'hour1', emoji: '⏰', name: '한 시간의 몰입', desc: '총 1시간 플레이', xp: 60, test: (t) => t.seconds >= 3600 },
  { id: 'hour10', emoji: '⌛', name: '시간 여행자', desc: '총 10시간 플레이', xp: 250, test: (t) => t.seconds >= 36000 },
  { id: 'cats5', emoji: '🌈', name: '팔방미인', desc: '5가지 카테고리 플레이', xp: 60, test: (t) => t.cats >= 5 },
  { id: 'night', emoji: '🦉', name: '올빼미', desc: '자정~새벽 5시에 플레이', xp: 30, test: (t, ctx) => ctx?.hour >= 0 && ctx?.hour < 5 },
  { id: 'early', emoji: '🐓', name: '아침형 게이머', desc: '오전 5~8시에 플레이', xp: 30, test: (t, ctx) => ctx?.hour >= 5 && ctx?.hour < 8 },
  { id: 'fav10', emoji: '💖', name: '애정 가득', desc: '즐겨찾기 10개', xp: 40, test: () => state.favorites.length >= 10 },
  { id: 'critic', emoji: '🧐', name: '평론가', desc: '게임 10개 평가', xp: 40, test: () => Object.keys(state.ratings).length >= 10 },
  { id: 'collector', emoji: '📁', name: '큐레이터', desc: '컬렉션 만들기', xp: 30, test: () => state.collections.length >= 1 },
  { id: 'creator', emoji: '🛠️', name: '크리에이터', desc: '게임 업로드', xp: 80, test: () => state.offline.some((g) => g.source === 'upload') },
  { id: 'score', emoji: '🏆', name: '기록 보유자', desc: '게임 점수 기록', xp: 30, test: () => Object.values(state.stats).some((s) => s.best != null) },
  { id: 'streak3', emoji: '📅', name: '3일 연속', desc: '3일 연속 접속', xp: 50, test: () => state.streak.count >= 3 },
  { id: 'streak7', emoji: '🗓️', name: '일주일 개근', desc: '7일 연속 접속', xp: 150, test: () => state.streak.count >= 7 },
  { id: 'lv5', emoji: '⭐', name: '레벨 5', desc: '레벨 5 달성', xp: 0, test: (t) => t.level >= 5 },
  { id: 'lv10', emoji: '🌟', name: '레벨 10', desc: '레벨 10 달성', xp: 0, test: (t) => t.level >= 10 },
];

function playedCats() {
  const set = new Set();
  for (const k of Object.keys(state.stats)) { const g = catalog.byKey.get(k) || state.offline.find((o) => o.key === k); if (g) set.add(g.category); }
  return set.size;
}

// 새로 달성한 업적 목록을 돌려줌 (보상 XP 자동 지급)
export async function checkAchievements(ctx) {
  const unlocked = [];
  for (let round = 0; round < 2; round++) { // 보상 XP로 레벨 업적이 연쇄 달성될 수 있음
    const t = { ...totals(), cats: playedCats() };
    for (const a of ACHIEVEMENTS) {
      if (state.achievements[a.id] || !a.test(t, ctx)) continue;
      state.achievements[a.id] = Date.now();
      if (a.xp) await addBonus(a.xp);
      unlocked.push(a);
    }
  }
  if (unlocked.length) await save('achievements');
  return unlocked;
}
export const latestTitle = () => {
  const ids = Object.entries(state.achievements).sort((a, b) => b[1] - a[1]);
  const a = ids.length && ACHIEVEMENTS.find((x) => x.id === ids[0][0]);
  return a ? `${a.emoji} ${a.name}` : '🌱 새내기';
};

// ───────────── 일일 미션 ─────────────
const MISSION_POOL = [
  { id: 'play3', ic: 'sports_esports', name: '게임 3판 플레이', goal: 3, xp: 30, value: (d) => d.plays },
  { id: 'time15', ic: 'timer', name: '15분 플레이', goal: 15, unit: '분', xp: 40, value: (d) => Math.floor(d.seconds / 60) },
  { id: 'new2', ic: 'kid_star', name: '처음 해보는 게임 2개', goal: 2, xp: 30, value: (d) => d.newGames },
  { id: 'cats3', ic: 'category', name: '3가지 카테고리 플레이', goal: 3, xp: 40, value: (d) => d.cats.length },
  { id: 'fav1', ic: 'favorite', name: '즐겨찾기 1개 추가', goal: 1, xp: 15, value: (d) => d.favs },
  { id: 'rate2', ic: 'thumb_up', name: '게임 2개 평가', goal: 2, xp: 20, value: (d) => d.rates },
  { id: 'play5', ic: 'rocket_launch', name: '게임 5판 플레이', goal: 5, xp: 50, value: (d) => d.plays },
];
export function todaysMissions() {
  let seed = [...today()].reduce((a, c) => a * 31 + c.charCodeAt(0), 7) >>> 0;
  const pool = [...MISSION_POOL];
  const out = [];
  while (out.length < 3) { seed = (seed * 1103515245 + 12345) >>> 0; out.push(pool.splice(seed % pool.length, 1)[0]); }
  return out.map((m) => {
    const v = Math.min(m.goal, m.value(state.daily));
    return { ...m, progress: v, done: v >= m.goal, claimed: Boolean(state.daily.claimed[m.id]) };
  });
}
export async function claimMission(id) {
  const m = todaysMissions().find((x) => x.id === id);
  if (!m || !m.done || m.claimed) return 0;
  state.daily.claimed[id] = true;
  await save('daily'); await addBonus(m.xp);
  return m.xp;
}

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
