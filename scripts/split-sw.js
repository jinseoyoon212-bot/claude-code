// 나뉜 파일 이어 붙이기 서비스 워커 (scripts/build-web.mjs 가 web/ 에 복사)
// 나뉜 파일(MANIFEST)을 요청하면 조각들을 받아 하나로 합쳐서 돌려줌
const BASE = new URL('./', self.location).href;
const MANIFEST = self.__SPLIT_MANIFEST__ || {}; // build-web.mjs 가 이 줄 위에 넣어 줌

self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()));

async function joined(entry) {
  const bufs = await Promise.all(entry.parts.map(async (p) => {
    const r = await fetch(BASE + p);
    if (!r.ok) throw new Error(`조각을 받지 못했어요: ${p} (${r.status})`);
    return r.arrayBuffer();
  }));
  const size = bufs.reduce((n, b) => n + b.byteLength, 0);
  if (size !== entry.size) throw new Error(`크기가 맞지 않아요: ${size} / ${entry.size}`);
  return new Response(new Blob(bufs, { type: entry.type }), {
    status: 200, headers: { 'Content-Type': entry.type, 'Content-Length': String(size) },
  });
}

self.addEventListener('fetch', (e) => {
  if (e.request.method !== 'GET') return;
  const url = e.request.url.split(/[?#]/)[0];
  if (!url.startsWith(BASE)) return;
  const entry = MANIFEST[decodeURIComponent(url.slice(BASE.length))];
  if (!entry) return; // 나뉘지 않은 파일은 그대로 브라우저가 받음
  e.respondWith(joined(entry).catch((err) => new Response(String(err.message || err), { status: 502 })));
});
