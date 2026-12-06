// 게임 카탈로그: 앱에 내장된 catalog.json (GameMonetize 피드 38,000+개) + 실행 중 새 게임 갱신
import { FEED_URL, gameUrl, thumbUrl } from './config.js';
import { kvGet, kvSet } from './store.js';

const CAT_KO = {
  Puzzle: '퍼즐', Arcade: '아케이드', Hypercasual: '캐주얼', Girls: '꾸미기', Racing: '레이싱', Adventure: '어드벤처',
  Shooting: '슈팅', Action: '액션', Sports: '스포츠', Clicker: '클리커', Boys: '배틀', Multiplayer: '멀티플레이',
  Stickman: '스틱맨', '3D': '3D', Cooking: '요리', Soccer: '축구', 'Baby Hazel': '육아', Bejeweled: '매치3',
  '2 Player': '2인용', '.IO': '.io', AI: 'AI', Other: '기타',
};
export const catLabel = (c) => CAT_KO[c] || c;

export const catalog = { games: [], byKey: new Map(), cats: [], byCat: new Map(), fetchedAt: '' };

function toGame(a, cats) {
  const [id, hash, title, ci, tags, w, h, desc] = a;
  return { key: 'gm:' + id, id, hash, title, category: cats[ci] || 'Other', tags, w, h, desc,
    url: gameUrl(hash), thumb: thumbUrl(hash), online: true, search: (title + ' ' + tags).toLowerCase() };
}

function index(list) {
  catalog.games = list;
  catalog.byKey = new Map(list.map((g) => [g.key, g]));
  catalog.byCat = new Map();
  for (const g of list) {
    if (!catalog.byCat.has(g.category)) catalog.byCat.set(g.category, []);
    catalog.byCat.get(g.category).push(g);
  }
  catalog.cats = [...catalog.byCat.keys()].sort((a, b) => catalog.byCat.get(b).length - catalog.byCat.get(a).length);
}

export async function loadCatalog() {
  const res = await fetch('./catalog.json');
  const data = await res.json();
  const extra = await kvGet('catalogExtra', []); // 앱 실행 중 받아온 새 게임
  const base = data.games.map((a) => toGame(a, data.cats));
  const known = new Set(base.map((g) => g.id));
  const fresh = extra.filter((g) => !known.has(g.id)).map((g) => ({ ...g, search: (g.title + ' ' + g.tags).toLowerCase() }));
  catalog.fetchedAt = data.fetchedAt;
  index([...fresh, ...base]);
}

// 피드 첫 페이지(최신 100개)를 받아 새 게임을 추가. 새로 생긴 개수를 돌려줌.
export async function refreshCatalog() {
  const res = await fetch(FEED_URL, { cache: 'no-store' });
  const list = await res.json();
  const added = [];
  for (const g of list) {
    const m = /^https:\/\/html5\.gamemonetize\.co\/([a-z0-9]+)\/?$/.exec(g.url);
    if (!m || catalog.byKey.has('gm:' + g.id)) continue;
    const plain = (s = '') => s.replace(/&[a-z#0-9]+;/gi, ' ').replace(/\s+/g, ' ').trim();
    added.push(toGame([+g.id, m[1], plain(g.title), 0, plain(g.tags).slice(0, 60), +g.width, +g.height, plain(g.description).slice(0, 140)], [plain(g.category) || 'Other']));
  }
  if (added.length) {
    const extra = await kvGet('catalogExtra', []);
    await kvSet('catalogExtra', [...added.map(({ search, ...g }) => g), ...extra].slice(0, 3000));
    index([...added, ...catalog.games]);
  }
  return added.length;
}

// 날짜마다 바뀌는 추천 (같은 날엔 같은 결과)
export function dailyPicks(n) {
  const d = new Date(); let seed = d.getFullYear() * 1000 + d.getMonth() * 40 + d.getDate();
  const rnd = () => ((seed = (seed * 1103515245 + 12345) & 0x7fffffff) / 0x7fffffff);
  const out = new Set();
  while (out.size < Math.min(n, catalog.games.length)) out.add(catalog.games[Math.floor(rnd() * catalog.games.length)]);
  return [...out];
}

export function search(q, cat) {
  const words = q.toLowerCase().split(/\s+/).filter(Boolean);
  const pool = cat ? catalog.byCat.get(cat) || [] : catalog.games;
  if (!words.length) return pool;
  return pool.filter((g) => words.every((w) => g.search.includes(w)));
}
