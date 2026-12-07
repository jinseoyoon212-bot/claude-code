// 웹 버전 만들기: dist/ 를 web/ 으로 복사하고, 25MB 를 넘는 파일은 조각으로 나눔.
// 나눈 파일은 브라우저의 서비스 워커(split-sw.js)가 조각을 받아 원래 파일로 이어 붙여서 돌려줌
// → 앱 코드·HTML·CSS 는 원래 파일 이름 그대로 요청하면 됨.
//
//   npm run build:web                 # vite build + web/ 만들기
//   SPLIT_LIMIT_MB=5 npm run build:web # 기준 크기 바꾸기(테스트용)
import { readdirSync, statSync, rmSync, cpSync, readFileSync, writeFileSync, openSync, readSync, closeSync, unlinkSync } from 'node:fs';
import { join, relative, extname, sep } from 'node:path';

const SRC = 'dist';
const OUT = 'web';
const LIMIT = Math.round(Number(process.env.SPLIT_LIMIT_MB || 25) * 1_000_000); // 이 크기를 넘으면 나눔 (10진 MB, 더 엄격한 쪽)
const PART = Math.min(20_000_000, Math.floor(LIMIT * 0.8)); // 조각 크기: 기준보다 넉넉히 작게

const TYPES = {
  '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.mjs': 'text/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8', '.json': 'application/json; charset=utf-8', '.svg': 'image/svg+xml',
  '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg', '.webp': 'image/webp', '.gif': 'image/gif',
  '.woff2': 'font/woff2', '.woff': 'font/woff', '.wasm': 'application/wasm', '.mp3': 'audio/mpeg', '.ogg': 'audio/ogg',
  '.mp4': 'video/mp4', '.webm': 'video/webm', '.data': 'application/octet-stream', '.txt': 'text/plain; charset=utf-8',
};

const walk = (dir) => readdirSync(dir).flatMap((n) => { const p = join(dir, n); return statSync(p).isDirectory() ? walk(p) : [p]; });

rmSync(OUT, { recursive: true, force: true });
cpSync(SRC, OUT, { recursive: true });

const manifest = {};
for (const file of walk(OUT)) {
  const size = statSync(file).size;
  if (size <= LIMIT) continue;
  const rel = relative(OUT, file).split(sep).join('/');
  const parts = [];
  const fd = openSync(file, 'r');
  const buf = Buffer.alloc(PART);
  for (let off = 0, i = 1; off < size; off += PART, i++) {
    const n = readSync(fd, buf, 0, PART, off);
    const name = `${rel}.part${String(i).padStart(3, '0')}`;
    writeFileSync(join(OUT, name), buf.subarray(0, n));
    parts.push(name);
  }
  closeSync(fd);
  unlinkSync(file);
  manifest[rel] = { size, type: TYPES[extname(file).toLowerCase()] || 'application/octet-stream', parts };
  console.log(`나눔: ${rel} (${(size / 1e6).toFixed(1)}MB → ${parts.length}조각)`);
}

const split = Object.keys(manifest);
if (split.length) {
  writeFileSync(join(OUT, 'split-manifest.json'), JSON.stringify(manifest));
  writeFileSync(join(OUT, 'split-sw.js'), `self.__SPLIT_MANIFEST__ = ${JSON.stringify(manifest)};\n` + readFileSync('scripts/split-sw.js', 'utf8'));
  // index.html: 서비스 워커가 페이지를 맡은 다음에 앱을 시작하도록 스크립트·나뉜 파일 링크를 미룸
  const idx = join(OUT, 'index.html');
  let html = readFileSync(idx, 'utf8');
  const isSplit = (url) => split.includes(url.replace(/^\.?\//, '').split(/[?#]/)[0]);
  html = html.replace(/<script\b([^>]*?)\btype="module"([^>]*)><\/script>/g, '<script$1type="x-deferred-module"$2></script>');
  html = html.replace(/<script\b([^>]*?)\bsrc="([^"]+)"([^>]*)><\/script>/g, (m, a, src, b) => (isSplit(src) && !/x-deferred/.test(m) ? `<script${a}data-deferred-src="${src}"${b}></script>` : m));
  html = html.replace(/<link\b([^>]*?)\brel="stylesheet"([^>]*?)\bhref="([^"]+)"([^>]*)>/g, (m, a, b, href, c) => (isSplit(href) ? `<link${a}rel="x-deferred-stylesheet"${b}href="${href}"${c}>` : m));
  const boot = `<script>(function(){
  function start(){
    document.querySelectorAll('link[rel="x-deferred-stylesheet"]').forEach(function(l){l.rel='stylesheet';});
    document.querySelectorAll('script[type="x-deferred-module"],script[data-deferred-src]').forEach(function(o){
      var s=document.createElement('script');
      for(var i=0;i<o.attributes.length;i++){var at=o.attributes[i];if(at.name!=='type'&&at.name!=='data-deferred-src')s.setAttribute(at.name,at.value);}
      if(o.type==='x-deferred-module')s.type='module';
      if(o.dataset.deferredSrc)s.src=o.dataset.deferredSrc;
      o.replaceWith(s);
    });
  }
  if(!('serviceWorker' in navigator)){document.body.insertAdjacentHTML('afterbegin','<p style="padding:24px;color:#fff;font:16px sans-serif">이 브라우저는 서비스 워커를 지원하지 않아서 실행할 수 없어요. 최신 Chrome·Edge·Safari·Firefox에서 열어 주세요.</p>');return;}
  navigator.serviceWorker.register('./split-sw.js').then(function(){
    if(navigator.serviceWorker.controller)return start();
    navigator.serviceWorker.addEventListener('controllerchange',function(){start();},{once:true});
  }).catch(function(e){console.error(e);start();});
})();</script>`;
  html = html.replace('</body>', `${boot}\n</body>`);
  writeFileSync(idx, html);
}

const files = walk(OUT);
const biggest = Math.max(...files.map((f) => statSync(f).size));
console.log(`web/ 완성: 파일 ${files.length}개, 가장 큰 파일 ${(biggest / 1e6).toFixed(1)}MB, 나눈 파일 ${split.length}개 (기준 ${LIMIT / 1e6}MB)`);
if (biggest > LIMIT) { console.error('기준보다 큰 파일이 남아 있어요'); process.exit(1); }
