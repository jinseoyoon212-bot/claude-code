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

// 오프라인 게임: { key, title, category, desc, thumb(Blob|null), kind:'html'|'zip', data(Blob), size, addedAt, source:'upload'|'community', remoteId? }
export const saveGame = (g) => tx('games', 'readwrite', (s) => s.put(g));
export const loadGame = (key) => tx('games', 'readonly', (s) => s.get(key));
export const deleteGame = (key) => tx('games', 'readwrite', (s) => s.delete(key));
export const listGames = () => tx('games', 'readonly', (s) => s.getAll());

// 메모리 상태 (시작 시 로드)
export const state = {
  recent: [],      // [{ key, t }]
  favorites: [],   // [key]
  stats: {},       // key -> { plays, seconds, best }
  offline: [],     // listGames() 결과에서 data 제외한 요약
  bannerClosed: false,
};

export async function loadState() {
  const [recent, favorites, stats, bannerClosed, offline] = await Promise.all([
    kvGet('recent', []), kvGet('favorites', []), kvGet('stats', {}), kvGet('bannerClosed', false), listGames(),
  ]);
  Object.assign(state, { recent, favorites, stats, bannerClosed });
  state.offline = offline.map(({ data, ...meta }) => meta);
}

export function totals() {
  let seconds = 0, plays = 0;
  for (const s of Object.values(state.stats)) { seconds += s.seconds || 0; plays += s.plays || 0; }
  const xp = Math.floor(seconds / 60) * 10 + plays * 5;
  const level = Math.floor(Math.sqrt(xp / 50)) + 1;
  const cur = 50 * (level - 1) ** 2, next = 50 * level ** 2;
  return { seconds, plays, xp, level, progress: (xp - cur) / (next - cur), games: Object.keys(state.stats).length };
}

export async function recordPlay(key, seconds) {
  const s = (state.stats[key] ||= { plays: 0, seconds: 0, best: null });
  s.plays += 1; s.seconds += Math.round(seconds);
  state.recent = [{ key, t: Date.now() }, ...state.recent.filter((r) => r.key !== key)].slice(0, 40);
  await Promise.all([kvSet('stats', state.stats), kvSet('recent', state.recent)]);
}
export async function recordScore(key, score) {
  const s = (state.stats[key] ||= { plays: 0, seconds: 0, best: null });
  if (s.best == null || score > s.best) { s.best = score; await kvSet('stats', state.stats); return true; }
  return false;
}
export async function toggleFavorite(key) {
  const on = !state.favorites.includes(key);
  state.favorites = on ? [key, ...state.favorites] : state.favorites.filter((k) => k !== key);
  await kvSet('favorites', state.favorites);
  return on;
}
