// GameMonetize 공개 퍼블리셔 피드에서 전체 게임 목록을 받아 public/catalog.json 으로 저장합니다.
// 게임 파일은 받지 않고, 메타데이터(제목/카테고리/썸네일 주소/임베드 주소)만 저장합니다.
import { writeFile, readFile } from 'node:fs/promises';

// 사용법: node scripts/fetch-catalog.mjs            (피드에서 직접 받기)
//         node scripts/fetch-catalog.mjs <폴더>     (미리 받아둔 p1.json, p2.json ... 사용)
const fromDir = process.argv[2];
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function getPage(page) {
  if (fromDir) { try { return JSON.parse(await readFile(`${fromDir}/p${page}.json`, 'utf8')); } catch { return []; } }
  for (let attempt = 0; attempt < 6; attempt++) {
    try {
      const res = await fetch(FEED + page);
      const text = await res.text();
      if (text.trimStart().startsWith('[')) return JSON.parse(text);
    } catch {}
    await sleep(2000 * 2 ** attempt); // 서버가 잠시 막으면 기다렸다가 다시 시도
  }
  throw new Error(`page ${page} 받기 실패`);
}

const FEED = 'https://gamemonetize.com/feed.php?format=0&num=1000&page=';
const re = /^https:\/\/html5\.gamemonetize\.co\/([a-z0-9]+)\/?$/;
const clean = (s = '') => s.replace(/&[a-z#0-9]+;/gi, ' ').replace(/\s+/g, ' ').trim();

const cats = [];
const catIdx = (c) => { c = c || 'Other'; let i = cats.indexOf(c); if (i < 0) { cats.push(c); i = cats.length - 1; } return i; };
const seen = new Set();
const games = [];

for (let page = 1; page < 200; page++) {
  const list = await getPage(page);
  if (!Array.isArray(list) || list.length === 0) break;
  for (const g of list) {
    const m = re.exec(g.url);
    if (!m || seen.has(g.id)) continue;
    seen.add(g.id);
    // [id, hash, title, categoryIndex, tags, width, height, description]
    games.push([+g.id, m[1], clean(g.title), catIdx(clean(g.category)), clean(g.tags).slice(0, 60),
      +g.width || 0, +g.height || 0, clean(g.description).slice(0, 140)]);
  }
  console.log(`page ${page}: total ${games.length}`);
}

await writeFile('public/catalog.json', JSON.stringify({ source: 'gamemonetize', fetchedAt: new Date().toISOString(), cats, games }));
console.log(`saved ${games.length} games, ${cats.length} categories`);
