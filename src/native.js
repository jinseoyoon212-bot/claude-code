// 플랫폼별 기능 연결: Android(Capacitor 네이티브 플러그인), Windows(Electron preload), 그 외(브라우저 기본 기능)
import { Capacitor, registerPlugin, CapacitorHttp } from '@capacitor/core';

export const isAndroid = Capacitor.getPlatform() === 'android';
export const desktop = window.playnestDesktop || null; // electron/preload.cjs
export const isDesktopApp = Boolean(desktop);
const GameView = isAndroid ? registerPlugin('GameView') : null;
const safe = (p) => Promise.resolve(p).catch(() => {});

// 상태 표시줄·내비게이션 바 숨기기 (Android 몰입 모드)
export const setImmersive = (on) => GameView && safe(GameView.setImmersive({ on }));
// 화면 방향: 'landscape' | 'portrait' | 'auto'
export const setOrientation = (mode) => {
  if (GameView) return safe(GameView.setOrientation({ mode }));
  if (mode === 'auto') return safe(screen.orientation?.unlock?.());
  return safe(screen.orientation?.lock?.(mode));
};
// 플레이 중 화면 꺼짐 방지
let wakeLock = null;
export async function keepAwake(on) {
  if (GameView) return safe(GameView.keepAwake({ on }));
  try {
    if (on && 'wakeLock' in navigator) wakeLock = await navigator.wakeLock.request('screen');
    else { await wakeLock?.release(); wakeLock = null; }
  } catch {}
}
// 광고 차단 (Windows 앱·Android 앱에서만 가능: 게임 안 광고 서버 요청을 막음)
export const adBlockSupported = Boolean(desktop || GameView);
export const setAdBlock = (on) => {
  if (desktop?.setAdBlock) return safe(desktop.setAdBlock(on));
  if (GameView) return safe(GameView.setAdBlock({ on }));
};
// 외부 브라우저로 열기
export function openExternal(url) {
  if (desktop) return desktop.openExternal(url);
  if (GameView) return safe(GameView.openExternal({ url }));
  window.open(url, '_blank', 'noopener');
}
// 다른 사이트 HTML 가져오기 (CORS 제한을 피해서: 앱에서는 네이티브로 요청)
export async function fetchText(url) {
  if (desktop) return desktop.fetchText(url);
  if (isAndroid) { const r = await CapacitorHttp.get({ url, responseType: 'text', headers: { Accept: 'text/html' } }); return typeof r.data === 'string' ? r.data : ''; }
  const r = await fetch(url); return r.text();
}

// WebGL 지원 여부 (Unity·3D 게임에 필요)
let glCache;
export function webglInfo() {
  if (glCache) return glCache;
  const c = document.createElement('canvas');
  const gl = c.getContext('webgl2') || c.getContext('webgl');
  let renderer = '';
  try { const ext = gl?.getExtension('WEBGL_debug_renderer_info'); renderer = ext ? gl.getParameter(ext.UNMASKED_RENDERER_WEBGL) : ''; } catch {}
  glCache = { ok: Boolean(gl), v2: Boolean(c.getContext && gl && 'drawBuffers' in gl), software: /swiftshader|llvmpipe|software/i.test(renderer), renderer };
  gl?.getExtension('WEBGL_lose_context')?.loseContext();
  return glCache;
}

// 게임 서버에 미리 연결 (게임 화면을 열 때·앱 시작 때) → '플레이'를 누르면 연결 시간 없이 바로 받기 시작
const warmed = new Set();
export function preconnect(url, prefetch = false) {
  let u; try { u = new URL(url, location.href); } catch { return; }
  if (!/^https?:$/.test(u.protocol)) return;
  if (desktop?.preconnect) desktop.preconnect(u.href);
  const add = (rel, href) => { if (warmed.has(rel + href)) return; warmed.add(rel + href); const l = document.createElement('link'); l.rel = rel; l.href = href; if (rel === 'preconnect') l.crossOrigin = ''; document.head.append(l); };
  add('preconnect', u.origin);
  if (prefetch) add('prefetch', u.href);
}

// ───── 공식 PC·모바일 게임 (각 회사 공식 런처·앱으로 실행)
// 설치 상태: { fortnite: 'Epic Games 런처' | null, ... }
export async function officialStatus(list) {
  if (desktop?.officialStatus) return desktop.officialStatus().catch(() => ({}));
  if (GameView) {
    const out = {};
    for (const g of list) if (g.android) { try { out[g.id] = (await GameView.appInstalled({ pkg: g.android.pkg })).installed ? '설치된 앱' : null; } catch { out[g.id] = null; } }
    return out;
  }
  return {};
}
// 결과: 'launched' | 'not-installed' | 'unsupported'
export async function officialLaunch(g) {
  if (desktop?.officialLaunch) return desktop.officialLaunch(g.id);
  if (GameView && g.android) { try { return (await GameView.launchApp({ pkg: g.android.pkg })).launched ? 'launched' : 'not-installed'; } catch { return 'not-installed'; } }
  return 'unsupported';
}
// 공식 클라우드 게임: Windows 앱은 앱 안의 새 창, 그 외는 브라우저
export function officialCloud(g) {
  if (desktop?.officialCloud) return desktop.officialCloud(g.id);
  return openExternal(g.cloud.url);
}
