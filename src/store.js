// IndexedDB 저장소: 설정/기록(kv) + 오프라인 게임 파일(games)
const DB = 'playnest';
let dbp;
function db() {
  return (dbp ??= new Promise((resolve, reject) => {
    const req = indexedDB.open(DB, 1);
    req.onupgradeneeded = () => {
      const d = req.result;
      d.createObjectStore('kv');
      d.createObjectStore('games', { keyPath: 'key' });
    };
    req.onsuccess = () => resolve(req.result);
    req.onerror = () => reject(req.error);
  }));
}
async function tx(store, mode, fn) {
  const d = await db();
  return new Promise((resolve, reject) => {
    const t = d.transaction(store, mode);
    const r = fn(t.objectStore(store));
    t.oncomplete = () => resolve(r?.result);
    t.onerror = () => reject(t.error);
  });
}

export const kvGet = (k, fallback) => tx('kv', 'readonly', (s) => s.get(k)).then((v) => (v === undefined ? fallback : v));
export const kvSet = (k, v) => tx('kv', 'readwrite', (s) => s.put(v, k));
export const kvAll = () => tx('kv', 'readonly', (s) => s.getAllKeys()).then(async (keys) => Object.fromEntries(await Promise.all(keys.map(async (k) => [k, await kvGet(k)]))));

// 오프라인 게임: { key, title, category, desc, thumb(Blob|null), kind:'html'|'zip', data(Blob), size, addedAt, source:'upload'|'community', remoteId? }
export const saveGame = (g) => tx('games', 'readwrite', (s) => s.put(g));
export const loadGame = (key) => tx('games', 'readonly', (s) => s.get(key));
export const deleteGame = (key) => tx('games', 'readwrite', (s) => s.delete(key));
export const listGames = () => tx('games', 'readonly', (s) => s.getAll());

export const today = (d = new Date()) => `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
const freshDaily = () => ({ date: today(), plays: 0, seconds: 0, newGames: 0, cats: [], favs: 0, rates: 0, claimed: {}, checkin: false });

export const DEFAULT_SETTINGS = { theme: 'dark', accent: 'violet', sound: true, haptic: true, motion: 'full', cardSize: 'm', quality: 'auto', autoFull: null, adblock: true };

// 저장되는 상태 (키 이름 = kv 키)
const PERSIST = {
  recent: [],        // [{ key, t }]
  favorites: [],     // [key]
  stats: {},         // key -> { plays, seconds, best, first }
  ratings: {},       // key -> 1 | -1
  collections: [],   // [{ id, name, emoji, keys: [] }]
  achievements: {},  // id -> unlockedAt
  daily: freshDaily(),
  streak: { last: '', count: 0, best: 0 },
  history: {},       // 'YYYY-MM-DD' -> seconds
  bonusXP: 0,
  settings: DEFAULT_SETTINGS,
  profile: { emoji: '', color: 0, nickname: '' },
  searches: [],      // 최근 검색어
  prefs: { cats: [] },
  onboarded: false,
  bannerClosed: false,
};
export const state = { ...structuredClone(PERSIST), offline: [] };
export const save = (k) => kvSet(k, state[k]);

export async function loadState() {
  const keys = Object.keys(PERSIST);
  const vals = await Promise.all(keys.map((k) => kvGet(k, structuredClone(PERSIST[k]))));
  keys.forEach((k, i) => (state[k] = vals[i]));
  state.settings = { ...DEFAULT_SETTINGS, ...state.settings };
  if (state.daily.date !== today()) { state.daily = freshDaily(); save('daily'); }
  state.offline = (await listGames()).map(({ data, ...meta }) => meta);
}

export function levelOf(xp) {
  const level = Math.floor(Math.sqrt(xp / 50)) + 1;
  const cur = 50 * (level - 1) ** 2, next = 50 * level ** 2;
  return { level, progress: (xp - cur) / (next - cur), toNext: next - xp };
}
export function totals() {
  let seconds = 0, plays = 0;
  for (const s of Object.values(state.stats)) { seconds += s.seconds || 0; plays += s.plays || 0; }
  const xp = Math.floor(seconds / 60) * 10 + plays * 5 + (state.bonusXP || 0);
  return { seconds, plays, xp, ...levelOf(xp), games: Object.keys(state.stats).length };
}

function touchStreak() {
  const t = today();
  if (state.streak.last === t) return;
  const y = today(new Date(Date.now() - 864e5));
  state.streak.count = state.streak.last === y ? state.streak.count + 1 : 1;
  state.streak.best = Math.max(state.streak.best || 0, state.streak.count);
  state.streak.last = t;
  save('streak');
}

export async function recordPlay(key, seconds, category) {
  const isNew = !state.stats[key];
  const s = (state.stats[key] ||= { plays: 0, seconds: 0, best: null, first: Date.now() });
  s.plays += 1; s.seconds += Math.round(seconds);
  state.recent = [{ key, t: Date.now() }, ...state.recent.filter((r) => r.key !== key)].slice(0, 60);
  const d = state.daily;
  d.plays += 1; d.seconds += Math.round(seconds); if (isNew) d.newGames += 1;
  if (category && !d.cats.includes(category)) d.cats.push(category);
  state.history[today()] = (state.history[today()] || 0) + Math.round(seconds);
  touchStreak();
  await Promise.all(['stats', 'recent', 'daily', 'history'].map(save));
}
export async function recordScore(key, score) {
  const s = (state.stats[key] ||= { plays: 0, seconds: 0, best: null, first: Date.now() });
  if (s.best == null || score > s.best) { s.best = score; await save('stats'); return true; }
  return false;
}
export async function toggleFavorite(key) {
  const on = !state.favorites.includes(key);
  state.favorites = on ? [key, ...state.favorites] : state.favorites.filter((k) => k !== key);
  if (on) { state.daily.favs += 1; save('daily'); }
  await save('favorites');
  return on;
}
export async function rate(key, v) {
  const prev = state.ratings[key];
  if (prev === v) delete state.ratings[key]; else state.ratings[key] = v;
  if (prev === undefined) { state.daily.rates += 1; save('daily'); }
  await save('ratings');
  return state.ratings[key] || 0;
}
export async function checkIn() {
  if (state.daily.checkin) return 0;
  touchStreak();
  const reward = 10 + 5 * Math.min(state.streak.count, 7);
  state.daily.checkin = true; state.bonusXP += reward;
  await Promise.all(['daily', 'bonusXP'].map(save));
  return reward;
}
export async function addBonus(xp) { state.bonusXP += xp; await save('bonusXP'); }
