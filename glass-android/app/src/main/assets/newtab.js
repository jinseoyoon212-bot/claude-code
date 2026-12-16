'use strict';
const SITES = [
  ['Google', 'https://www.google.com', '#4285f4'],
  ['YouTube', 'https://www.youtube.com', '#ff2d2d'],
  ['GitHub', 'https://github.com', '#6e5494'],
  ['Naver', 'https://www.naver.com', '#03c75a'],
  ['Wikipedia', 'https://ko.wikipedia.org', '#7d8590'],
  ['Gmail', 'https://mail.google.com', '#ea4335'],
  ['Maps', 'https://maps.google.com', '#34a853'],
  ['Claude', 'https://claude.ai', '#d97757'],
];

const tiles = document.getElementById('tiles');
SITES.forEach(([name, url, color], i) => {
  const a = document.createElement('a');
  a.className = 'tile glass';
  a.href = url;
  a.style.setProperty('--i', i);
  const orb = document.createElement('span');
  orb.className = 'orb';
  orb.style.setProperty('--c', color);
  orb.textContent = name[0];
  const img = new Image();
  img.onload = () => img.classList.add('ok');
  img.src = `https://www.google.com/s2/favicons?sz=64&domain=${new URL(url).hostname}`;
  orb.appendChild(img);
  const label = document.createElement('span');
  label.textContent = name;
  a.append(orb, label);
  tiles.appendChild(a);
});

// 시계
const clock = document.getElementById('clock');
const date = document.getElementById('date');
function tick() {
  const d = new Date();
  clock.textContent = d.toLocaleTimeString('ko-KR', { hour: '2-digit', minute: '2-digit', hour12: false });
  date.textContent = d.toLocaleDateString('ko-KR', { month: 'long', day: 'numeric', weekday: 'long' });
}
tick();
setInterval(tick, 1000);

// 검색
const form = document.getElementById('search');
const q = document.getElementById('q');
q.addEventListener('input', () => form.classList.toggle('has-text', !!q.value));
form.addEventListener('submit', (e) => {
  e.preventDefault();
  const s = q.value.trim();
  if (!s) return;
  const looksLikeUrl = !/\s/.test(s) && /^([a-z]+:\/\/)?[^\s/]+\.[a-z¡-￿]{2,}(:\d+)?([/?#].*)?$/i.test(s);
  location.href = looksLikeUrl
    ? (/^[a-z]+:\/\//i.test(s) ? s : 'https://' + s)
    : 'https://www.google.com/search?q=' + encodeURIComponent(s);
});

// 스페큘러 하이라이트
document.addEventListener('pointermove', (e) => {
  const el = e.target instanceof Element ? e.target.closest('.glass') : null;
  if (!el) return;
  const r = el.getBoundingClientRect();
  el.style.setProperty('--mx', `${e.clientX - r.left}px`);
  el.style.setProperty('--my', `${e.clientY - r.top}px`);
}, { passive: true });
