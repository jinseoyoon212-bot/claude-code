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
    url: gameUrl(hash), thumb: thumbUrl(hash), online: true, search: (title + ' ' + tags + ' ' + (CAT_KO[cats[ci]] || '')).toLowerCase() };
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
  const fresh = extra.filter((g) => !known.has(g.id)).map((g) => ({ ...g, search: (g.title + ' ' + g.tags + ' ' + (CAT_KO[g.category] || '')).toLowerCase() }));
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

// 한글 검색어 → 영어 제목·태그에서 찾을 단어 (게임 제목이 대부분 영어라서)
const KO_WORDS = {
  자동차: 'car', 차: 'car', 레이스: 'race', 경주: 'race', 운전: 'driv', 주차: 'park', 트럭: 'truck', 버스: 'bus', 오토바이: 'moto', 바이크: 'bike',
  축구: 'soccer', 농구: 'basketball', 야구: 'baseball', 골프: 'golf', 테니스: 'tennis', 볼링: 'bowling', 당구: 'pool',
  좀비: 'zombie', 총: 'gun', 저격: 'sniper', 전쟁: 'war', 탱크: 'tank', 비행기: 'plane', 우주: 'space', 로봇: 'robot', 닌자: 'ninja', 해적: 'pirate', 괴물: 'monster', 공룡: 'dino',
  공주: 'princess', 인형: 'doll', 옷: 'dress', 드레스: 'dress', 화장: 'makeup', 메이크업: 'makeup', 헤어: 'hair', 네일: 'nail', 결혼: 'wedding', 아기: 'baby',
  요리: 'cook', 케이크: 'cake', 피자: 'pizza', 음식: 'food', 식당: 'restaurant', 카페: 'cafe',
  고양이: 'cat', 강아지: 'dog', 개: 'dog', 동물: 'animal', 물고기: 'fish', 말: 'horse', 새: 'bird',
  블록: 'block', 퍼즐: 'puzzle', 숫자: 'number', 단어: 'word', 색칠: 'color', 그림: 'draw', 숨은그림: 'hidden', 짝맞추기: 'match', 마작: 'mahjong', 체스: 'chess', 카드: 'card', 솔리테어: 'solitaire', 스도쿠: 'sudoku',
  공: 'ball', 점프: 'jump', 달리기: 'run', 탈출: 'escape', 방탈출: 'escape', 미로: 'maze', 무서운: 'horror', 공포: 'horror', 스틱맨: 'stickman', 슬라임: 'slime', 뱀: 'snake', 물: 'water', 불: 'fire',
  마인크래프트: 'craft', 크래프트: 'craft', 건물: 'build', 건설: 'build', 도시: 'city', 농장: 'farm', 시뮬레이터: 'simulator', 시뮬: 'simul', 타워: 'tower', 디펜스: 'defense',
  멀티: 'multiplayer', '2인': '2 player', 두명: '2 player', 이인용: '2 player',
};
const isKo = (w) => /[가-힣ㄱ-ㅎㅏ-ㅣ]/.test(w);
function wordMatch(text, w) {
  if (text.includes(w)) return true;
  if (!isKo(w)) return false;
  // 완성된 한글 단어: 사전에서 영어 단어로 바꿔 찾음 (앞부분이 같은 단어도 허용: "자동" → 자동차)
  for (const ko in KO_WORDS) if (ko.startsWith(w) && text.includes(KO_WORDS[ko])) return true;
  return false;
}
export function search(q, cat) {
  // 조합 중인 낱자(ㅈ, ㅏ)는 빼고 검색 → 타자 치는 동안 결과가 깜빡 사라지지 않음
  const words = q.toLowerCase().split(/\s+/).map((w) => w.replace(/[ㄱ-ㅎㅏ-ㅣ]+$/, '')).filter(Boolean);
  const pool = cat ? catalog.byCat.get(cat) || [] : catalog.games;
  if (!words.length) return pool;
  return pool.filter((g) => words.every((w) => wordMatch(g.search, w)));
}
