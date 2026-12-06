// 업로드한 게임(.html / .zip / 폴더)을 인터넷 없이 실행합니다.
//
// 방식: 게임 파일을 "가상 파일 시스템"으로 만들어 sandbox iframe 안에서 실행
//  1) 업로드할 때 한 번만 압축을 풀고(.zip), Unity의 .br/.gz 압축 파일도 미리 풀어 둠 → 실행이 빠름
//  2) 실행할 때 파일(Blob)을 iframe 으로 넘기면, iframe 안의 작은 스크립트가 fetch / XHR / <script src> /
//     <img src> / new Audio() 같은 요청을 가로채서 해당 파일로 연결
//     → Unity 처럼 코드에서 "Build/" + 파일명 으로 경로를 만드는 엔진도 그대로 동작
//  3) iframe 은 런처와 다른 origin(sandbox, allow-same-origin 없음)이라 게임 코드가 로그인 정보나 기록에 접근할 수 없음
//  4) 게임의 localStorage 저장은 런처가 대신 보관해서, 다시 실행해도 진행 상황이 남음
import { unzipSync, zipSync } from 'fflate';

const MIME = {
  html: 'text/html', htm: 'text/html', js: 'text/javascript', mjs: 'text/javascript', css: 'text/css', json: 'application/json',
  wasm: 'application/wasm', png: 'image/png', jpg: 'image/jpeg', jpeg: 'image/jpeg', gif: 'image/gif', webp: 'image/webp', avif: 'image/avif',
  svg: 'image/svg+xml', ico: 'image/x-icon', mp3: 'audio/mpeg', ogg: 'audio/ogg', wav: 'audio/wav', m4a: 'audio/mp4', aac: 'audio/aac',
  mp4: 'video/mp4', webm: 'video/webm', woff: 'font/woff', woff2: 'font/woff2', ttf: 'font/ttf', otf: 'font/otf', txt: 'text/plain', xml: 'text/xml',
};
// "game.wasm.br" → wasm, "game.framework.js.gz" → js
export const mimeOf = (p) => MIME[p.replace(/\.(br|gz)$/i, '').split('.').pop().toLowerCase()] || 'application/octet-stream';
const JUNK = /(^|\/)(__MACOSX|\.DS_Store|Thumbs\.db|\.git)(\/|$)/;

export function findEntry(names) {
  const htmls = names.filter((n) => /\.html?$/i.test(n) && !JUNK.test(n));
  const depth = (n) => n.split('/').length;
  return htmls.filter((n) => /(^|\/)index\.html?$/i.test(n)).sort((a, b) => depth(a) - depth(b))[0]
    || htmls.sort((a, b) => depth(a) - depth(b))[0];
}

// ───── 압축 해제 (Unity 빌드의 .br / .gz) ─────
async function streamDecode(u8, format) {
  const ds = new DecompressionStream(format);
  return new Uint8Array(await new Response(new Blob([u8]).stream().pipeThrough(ds)).arrayBuffer());
}
async function decompress(path, u8) {
  try {
    if (/\.gz$/i.test(path) && u8[0] === 0x1f && u8[1] === 0x8b) return { data: await streamDecode(u8, 'gzip'), unpacked: true };
    if (/\.br$/i.test(path)) {
      try { return { data: await streamDecode(u8, 'brotli'), unpacked: true }; } catch {
        const { default: dec } = await import('brotli/decompress.js');
        return { data: dec(u8), unpacked: true };
      }
    }
  } catch { /* 압축이 아니었으면 그대로 사용 */ }
  return { data: u8, unpacked: false };
}

// 게임 엔진 추정 (화면 안내용)
export function detectEngine(paths, html = '') {
  if (paths.some((p) => /\.loader\.js$|UnityLoader\.js$|\.unityweb$/i.test(p)) || /createUnityInstance|UnityLoader/.test(html)) return 'Unity';
  if (paths.some((p) => /c3runtime\.js$|c2runtime\.js$/i.test(p))) return 'Construct';
  if (paths.some((p) => /\.pck$/i.test(p))) return 'Godot';
  if (/phaser/i.test(html) || paths.some((p) => /phaser/i.test(p))) return 'Phaser';
  if (/_CCSettings|cocos/i.test(html)) return 'Cocos';
  return 'HTML5';
}

// 파일 목록 → 실행 패키지 { entry, files: [{ p, blob }], engine, size, count }
async function makePackage(list) {
  const names = list.map((f) => f.p).filter((p) => !JUNK.test(p));
  const entry = findEntry(names);
  if (!entry) throw new Error('index.html 을 찾지 못했어요. 게임의 시작 HTML 파일이 들어 있어야 해요.');
  const base = entry.includes('/') ? entry.slice(0, entry.lastIndexOf('/') + 1) : '';
  const files = []; let size = 0, unpacked = 0;
  for (const f of list) {
    if (JUNK.test(f.p) || !f.p.startsWith(base) || f.p.endsWith('/')) continue;
    const p = f.p.slice(base.length);
    let u8 = f.u8 || new Uint8Array(await f.blob.arrayBuffer());
    if (/\.(br|gz)$/i.test(p)) { const r = await decompress(p, u8); u8 = r.data; if (r.unpacked) unpacked++; }
    const blob = new Blob([u8], { type: mimeOf(p) });
    files.push({ p, blob }); size += blob.size;
  }
  const html = await files.find((f) => f.p === entry.slice(base.length)).blob.text();
  return { entry: entry.slice(base.length), files, size, count: files.length, unpacked, engine: detectEngine(files.map((f) => f.p), html) };
}

export async function packFromZip(blob) {
  let raw;
  try { raw = unzipSync(new Uint8Array(await blob.arrayBuffer())); } catch { throw new Error('zip 파일을 열 수 없어요. 손상되었거나 지원하지 않는 압축 방식이에요.'); }
  return makePackage(Object.entries(raw).map(([p, u8]) => ({ p, u8 })));
}
export async function packFromFiles(fileList) {
  // <input webkitdirectory> 또는 드래그한 폴더: "폴더명/하위경로" 형태
  const list = [...fileList].map((f) => ({ p: f.webkitRelativePath || f.relPath || f.name, blob: f }));
  return makePackage(list);
}
export async function packFromHtml(file) {
  return makePackage([{ p: 'index.html', blob: file }]);
}
// 커뮤니티 공개용: 패키지를 다시 zip 으로 (압축 없이 빠르게)
export async function packToZip(pkg) {
  const obj = {};
  for (const f of pkg.files) obj[f.p] = [new Uint8Array(await f.blob.arrayBuffer()), { level: 0 }];
  return new Blob([zipSync(obj)], { type: 'application/zip' });
}

// 예전 버전(데이터 URL 방식)으로 저장된 게임 → 새 패키지로 변환
export async function packFromRecord(rec) {
  if (rec.kind === 'pkg') return { entry: rec.entry, files: rec.data };
  if (rec.kind === 'zip') return packFromZip(rec.data);
  return packFromHtml(rec.data);
}

// ───── iframe 안에서 돌아가는 가상 파일 시스템 ─────
const SHIM = String.raw`(function(){
var V='https://game.playnest.local/',M=Object.create(null),P=parent,KEY;
function R(u){
  if(u==null)return null;
  if(typeof u!=='string'){ if(u instanceof URL)u=u.href; else if(u&&u.url)u=u.url; else u=String(u); }
  if(/^(blob|data|about|javascript|mailto):/i.test(u))return null;
  try{ var a=new URL(u,V); if(a.origin!==new URL(V).origin)return null;
    var p=decodeURIComponent(a.pathname.slice(1)); return M[p]||M[p+'/index.html']||M[p.replace(/^\.\//,'')]||null; }catch(e){return null}
}
window.__pnResolve=R;
// 문서 주소가 about:srcdoc 라서 new URL(경로, document.URL) 이 실패하는 엔진(Unity 등)을 위해 기준 주소를 가상 주소로 바꿔 줌
var OU=window.URL; window.URL=class extends OU{ constructor(u,b){ if(b!==undefined&&/^about:/i.test(String(b)))b=V; else if(b===undefined&&typeof u==='string'&&/^about:srcdoc/i.test(u))u=V; super(u,b); } };
var oF=window.fetch; window.fetch=function(i,o){ var b=R(typeof i==='string'||i instanceof URL?i:i&&i.url); return b?oF.call(window,b,o&&{method:'GET'}):oF.apply(window,arguments); };
var oO=XMLHttpRequest.prototype.open; XMLHttpRequest.prototype.open=function(m,u){ var b=R(u); if(b){arguments[1]=b;} return oO.apply(this,arguments); };
function hook(C,prop){ if(!C)return; var d=Object.getOwnPropertyDescriptor(C.prototype,prop); if(!d||!d.set)return;
  Object.defineProperty(C.prototype,prop,{configurable:true,enumerable:d.enumerable,get:d.get,set:function(v){ d.set.call(this,R(v)||v); }}); }
hook(window.HTMLScriptElement,'src');hook(window.HTMLImageElement,'src');hook(window.HTMLMediaElement,'src');hook(window.HTMLSourceElement,'src');
hook(window.HTMLLinkElement,'href');hook(window.HTMLIFrameElement,'src');hook(window.HTMLEmbedElement,'src');hook(window.HTMLObjectElement,'data');hook(window.HTMLVideoElement,'poster');
var oSA=Element.prototype.setAttribute; Element.prototype.setAttribute=function(n,v){ if(/^(src|href|data|poster)$/i.test(n)){ var b=R(v); if(b)v=b; } return oSA.call(this,n,v); };
var OA=window.Audio; if(OA){ window.Audio=function(u){ var a=new OA(); if(u!==undefined)a.src=u; return a; }; window.Audio.prototype=OA.prototype; }
var OW=window.Worker; if(OW){ window.Worker=function(u,o){ return new OW(R(u)||u,o); }; window.Worker.prototype=OW.prototype; }
var oFF=window.FontFace; if(oFF){ window.FontFace=function(f,s,d){ if(typeof s==='string')s=s.replace(/url\((['"]?)([^'")]+)\1\)/g,function(m,q,u){var b=R(u);return b?'url('+b+')':m;}); return new oFF(f,s,d); }; window.FontFace.prototype=oFF.prototype; }
// localStorage: 런처가 대신 보관 (sandbox 에서는 원래 막혀 있음)
function mkStore(init,persist){ var d=Object.assign(Object.create(null),init||{}),t;
  function save(){ if(!persist)return; clearTimeout(t); t=setTimeout(function(){ P.postMessage({type:'pn:ls',data:JSON.stringify(d)},'*'); },400); }
  var s={getItem:function(k){k=String(k);return k in d?d[k]:null},setItem:function(k,v){d[String(k)]=String(v);save()},removeItem:function(k){delete d[String(k)];save()},
    clear:function(){for(var k in d)delete d[k];save()},key:function(i){return Object.keys(d)[i]||null}};
  Object.defineProperty(s,'length',{get:function(){return Object.keys(d).length}});
  return new Proxy(s,{get:function(o,k){return k in o?o[k]:(typeof k==='string'&&k in d?d[k]:undefined)},set:function(o,k,v){if(k in o)return false;s.setItem(k,v);return true},
    deleteProperty:function(o,k){s.removeItem(k);return true},has:function(o,k){return k in o||k in d},ownKeys:function(){return Object.keys(d)},
    getOwnPropertyDescriptor:function(o,k){return k in d?{value:d[k],enumerable:true,configurable:true,writable:true}:undefined}});
}
// sandbox 에서는 caches / indexedDB 를 읽기만 해도 오류가 나서 Unity 로딩이 멈춤 → '없음'으로 보이게 해서 엔진이 알아서 건너뛰게 함
['caches','indexedDB'].forEach(function(n){ try{ window[n]; }catch(x){ try{ Object.defineProperty(window,n,{configurable:true,value:undefined}); }catch(y){} } });
var jar={}; try{ Object.defineProperty(document,'cookie',{configurable:true,get:function(){ return Object.keys(jar).map(function(k){return k+'='+jar[k]}).join('; '); },
  set:function(v){ var p=String(v).split(';')[0],i=p.indexOf('='); if(i>0)jar[p.slice(0,i).trim()]=p.slice(i+1).trim(); }}); }catch(x){}
window.PlayNest={score:function(n){P.postMessage({type:'playnest:score',score:Number(n)},'*')}};
addEventListener('message',function(e){
  if(e.source!==P||!e.data||e.data.type!=='pn:load')return;
  var m=e.data,css=[];
  try{ Object.defineProperty(window,'localStorage',{configurable:true,value:mkStore(m.ls,true)}); }catch(x){}
  try{ Object.defineProperty(window,'sessionStorage',{configurable:true,value:mkStore({},false)}); }catch(x){}
  m.files.forEach(function(f){ if(/\.css$/i.test(f[0]))css.push(f); else M[f[0]]=URL.createObjectURL(f[1]); });
  Promise.all(css.map(function(f){ return f[1].text().then(function(t){
    var dir=f[0].indexOf('/')>=0?f[0].slice(0,f[0].lastIndexOf('/')+1):'';
    t=t.replace(/url\(\s*(['"]?)([^'")]+)\1\s*\)/g,function(s,q,u){ var b=R(new URL(u,V+dir).href); return b?'url('+b+')':s; });
    M[f[0]]=URL.createObjectURL(new Blob([t],{type:'text/css'}));
  }); })).then(function(){
    var doc=new DOMParser().parseFromString(m.html,'text/html');
    var b=doc.createElement('base'); b.href=V; doc.head.insertBefore(b,doc.head.firstChild);
    doc.querySelectorAll('[src],[href],[data],[poster]').forEach(function(el){ ['src','href','data','poster'].forEach(function(a){ var v=el.getAttribute(a); if(v==null||el===b)return; var r=R(v); if(r)el.setAttribute(a,r); }); });
    var fix=function(t){ return t.replace(/url\(\s*(['"]?)([^'")]+)\1\s*\)/g,function(s,q,u){ var r=R(u); return r?'url('+r+')':s; }); };
    doc.querySelectorAll('style').forEach(function(s){ s.textContent=fix(s.textContent); });
    doc.querySelectorAll('[style]').forEach(function(el){ el.setAttribute('style',fix(el.getAttribute('style'))); });
    var html='<!DOCTYPE html>'+doc.documentElement.outerHTML;
    document.open(); document.write(html); document.close();
  });
});
P.postMessage({type:'pn:ready'},'*');
})();`;

export const SHIM_DOC = `<!DOCTYPE html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body{margin:0;height:100%;background:#000}</style><script>${SHIM}<\/script></head><body></body></html>`;

// iframe 에 패키지를 올려서 실행. 반환값: 정리 함수
export function mountPackage(frame, pkg, { ls = null, onSave } = {}) {
  const entryFile = pkg.files.find((f) => f.p === pkg.entry);
  const onMsg = async (e) => {
    if (e.source !== frame.contentWindow) return;
    if (e.data?.type === 'pn:ready') {
      const html = await entryFile.blob.text();
      frame.contentWindow.postMessage({ type: 'pn:load', html, ls, files: pkg.files.map((f) => [f.p, f.blob]) }, '*');
    } else if (e.data?.type === 'pn:ls' && typeof e.data.data === 'string' && e.data.data.length < 5e6) {
      try { ls = JSON.parse(e.data.data); onSave?.(ls); } catch {}
    }
  };
  addEventListener('message', onMsg);
  frame.srcdoc = SHIM_DOC;
  return () => removeEventListener('message', onMsg);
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
