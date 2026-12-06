// 오프라인 게임(업로드한 .html / .zip)을 인터넷 없이 실행할 수 있는 문서로 바꿉니다.
// 보안: 실행 문서는 sandbox iframe(별도 origin)에서 돌아가므로 런처의 로그인 정보에 접근할 수 없습니다.
import { unzipSync, strFromU8 } from 'fflate';

const TEXT = /\.(html?|css|js|mjs|json|txt|xml|glsl|frag|vert|atlas|fnt)$/i;
const MIME = {
  png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', gif: 'image/gif', webp: 'image/webp', svg: 'image/svg+xml', ico: 'image/x-icon',
  mp3: 'audio/mpeg', ogg: 'audio/ogg', wav: 'audio/wav', m4a: 'audio/mp4', mp4: 'video/mp4', webm: 'video/webm',
  woff: 'font/woff', woff2: 'font/woff2', ttf: 'font/ttf', otf: 'font/otf', wasm: 'application/wasm',
  js: 'text/javascript', mjs: 'text/javascript', css: 'text/css', json: 'application/json', html: 'text/html', htm: 'text/html',
};
const mimeOf = (p) => MIME[p.split('.').pop().toLowerCase()] || 'application/octet-stream';

function toDataUrl(bytes, mime) {
  let bin = '';
  for (let i = 0; i < bytes.length; i += 0x8000) bin += String.fromCharCode.apply(null, bytes.subarray(i, i + 0x8000));
  return `data:${mime};base64,${btoa(bin)}`;
}
const esc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');

// zip 안의 시작 HTML 찾기 (index.html 우선, 가장 얕은 경로)
export function findEntry(names) {
  const htmls = names.filter((n) => /\.html?$/i.test(n) && !n.startsWith('__MACOSX'));
  const depth = (n) => n.split('/').length;
  return htmls.filter((n) => /(^|\/)index\.html?$/i.test(n)).sort((a, b) => depth(a) - depth(b))[0]
    || htmls.sort((a, b) => depth(a) - depth(b))[0];
}

export async function inspectZip(blob) {
  const files = unzipSync(new Uint8Array(await blob.arrayBuffer()));
  const entry = findEntry(Object.keys(files));
  if (!entry) throw new Error('zip 안에 index.html 이 없어요.');
  return { entry, count: Object.keys(files).length };
}

// 반환: iframe srcdoc 에 넣을 HTML 문자열
export async function buildSrcdoc(game) {
  if (game.kind === 'html') return game.data.text();
  const files = unzipSync(new Uint8Array(await game.data.arrayBuffer()));
  const entry = findEntry(Object.keys(files));
  if (!entry) throw new Error('zip 안에 index.html 이 없어요.');
  const base = entry.includes('/') ? entry.slice(0, entry.lastIndexOf('/') + 1) : '';

  // 시작 HTML 기준 상대 경로 → 파일
  const rel = Object.keys(files).filter((p) => p.startsWith(base) && !p.endsWith('/') && p !== entry).map((p) => p.slice(base.length));
  rel.sort((a, b) => b.length - a.length); // 긴 경로부터 바꿔야 부분 일치 사고가 없음
  const urls = new Map();
  const replaceRefs = (text) => {
    for (const r of rel) {
      const url = urls.get(r);
      if (!url) continue;
      text = text.replace(new RegExp(`(["'(=\\s])(?:\\./)?${esc(r)}(?=["')\\s?#>])`, 'g'), `$1${url}`);
    }
    return text;
  };
  // 1) 바이너리 파일
  for (const r of rel) if (!TEXT.test(r)) urls.set(r, toDataUrl(files[base + r], mimeOf(r)));
  // 2) 텍스트 파일 (짧은 경로→깊은 의존 순서로 2번 처리해서 css→이미지, js→json 참조를 해결)
  for (let pass = 0; pass < 2; pass++) {
    for (const r of rel) {
      if (!TEXT.test(r)) continue;
      const text = replaceRefs(strFromU8(files[base + r]));
      urls.set(r, toDataUrl(new TextEncoder().encode(text), mimeOf(r)));
    }
  }
  return replaceRefs(strFromU8(files[entry]));
}

// 업로드 썸네일이 없을 때 쓸 그라디언트 이미지
export function makeThumb(title) {
  const c = document.createElement('canvas'); c.width = 512; c.height = 384;
  const x = c.getContext('2d');
  let h = 0; for (const ch of title) h = (h * 31 + ch.charCodeAt(0)) % 360;
  const g = x.createLinearGradient(0, 0, 512, 384);
  g.addColorStop(0, `hsl(${h} 70% 45%)`); g.addColorStop(1, `hsl(${(h + 60) % 360} 70% 35%)`);
  x.fillStyle = g; x.fillRect(0, 0, 512, 384);
  x.fillStyle = 'rgba(255,255,255,.95)'; x.font = '900 150px system-ui, sans-serif'; x.textAlign = 'center'; x.textBaseline = 'middle';
  x.fillText((title.trim()[0] || '?').toUpperCase(), 256, 200);
  return new Promise((r) => c.toBlob(r, 'image/jpeg', 0.85));
}
