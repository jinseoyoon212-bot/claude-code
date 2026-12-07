// 공식 PC·모바일 게임: Astra Games 안에서 직접 돌리는 게 아니라, 각 회사의 공식 런처·앱·클라우드 서비스로 실행
// (이 게임들은 전용 클라이언트와 안티치트가 필요해서 웹뷰 안에서 실행할 수 없고, 파일을 받아 배포할 수도 없음)

// 카드에 쓰는 그림: 회사 공식 이미지를 가져오지 않고 앱에서 직접 그린 제목 타일
function tile(title, sub, [a, b]) {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 640 360"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="${a}"/><stop offset="1" stop-color="${b}"/></linearGradient><radialGradient id="l" cx=".85" cy=".1" r=".9"><stop offset="0" stop-color="#fff" stop-opacity=".28"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></radialGradient></defs><rect width="640" height="360" fill="url(#g)"/><rect width="640" height="360" fill="url(#l)"/><rect x="272" y="96" width="96" height="30" rx="4" fill="#000" fill-opacity=".35"/><text x="320" y="117" text-anchor="middle" font-family="Segoe UI,Arial,sans-serif" font-weight="700" font-size="16" letter-spacing="1.5" fill="#fff">OFFICIAL</text><text x="320" y="200" text-anchor="middle" font-family="Segoe UI,Arial,sans-serif" font-weight="800" font-size="${title.length > 10 ? 46 : 62}" fill="#fff">${title}</text><text x="320" y="244" text-anchor="middle" font-family="Segoe UI,Arial,sans-serif" font-weight="600" font-size="22" fill="#fff" fill-opacity=".8">${sub}</text></svg>`;
  return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg);
}

export const OFFICIAL = [
  {
    id: 'fortnite', title: 'Fortnite', ko: '포트나이트', aliases: ['fortnite', '포트나이트', '포나'], dev: 'Epic Games', genre: '배틀로얄 · 무료',
    desc: '100명이 한 섬에 떨어져 마지막 1인(1팀)을 가리는 배틀로얄. 건축, 제로 빌드, 레고 포트나이트 같은 여러 모드가 있어요.',
    colors: ['#1e40af', '#7c3aed'],
    pc: { via: 'Epic Games 런처', install: 'https://www.fortnite.com/download' },
    android: { pkg: 'com.epicgames.fortnite', install: 'https://www.fortnite.com/mobile' },
    cloud: { name: 'Xbox 클라우드 게이밍', url: 'https://www.xbox.com/play/games/fortnite/BT5P2X999VH2', note: '무료 · Microsoft 계정 필요 · 설치 없이 바로' },
  },
  {
    id: 'valorant', title: 'VALORANT', ko: '발로란트', aliases: ['valorant', '발로란트', '발로'], dev: 'Riot Games', genre: '5대5 전술 FPS · 무료',
    desc: '요원마다 다른 스킬을 쓰는 5대5 전술 슈팅 게임. 정확한 사격과 팀 전략이 중요해요.',
    colors: ['#b91c1c', '#111827'],
    pc: { via: 'Riot 클라이언트', install: 'https://playvalorant.com/download/' },
    android: null,
    cloud: null,
    note: 'Windows PC 전용이에요. 안티치트(Riot Vanguard) 때문에 클라우드나 모바일로는 공식 지원하지 않아요.',
  },
  {
    id: 'cyberpunk', title: 'Cyberpunk 2077', ko: '사이버펑크 2077', aliases: ['cyberpunk', '사이버펑크', '사펑'], dev: 'CD PROJEKT RED', genre: '오픈월드 RPG · 유료',
    desc: '거대 도시 나이트 시티를 무대로 한 오픈월드 액션 RPG. 구매한 플랫폼(Steam·GOG)의 공식 런처로 실행돼요.',
    colors: ['#facc15', '#0e7490'],
    pc: { via: 'Steam 또는 GOG GALAXY', install: 'https://store.steampowered.com/app/1091500/', install2: ['GOG에서 보기', 'https://www.gog.com/game/cyberpunk_2077'] },
    android: null,
    cloud: { name: 'GeForce NOW', url: 'https://play.geforcenow.com/', note: 'Steam·GOG·Epic에서 구매한 경우 · NVIDIA 계정 필요' },
  },
  {
    id: 'roblox', title: 'Roblox', ko: '로블록스', aliases: ['roblox', '로블록스', '로블'], dev: 'Roblox Corporation', genre: '샌드박스 · 무료',
    desc: '사용자들이 만든 수백만 개의 게임을 골라 즐기는 플랫폼. 로블록스 홈에서 게임을 고르고 \'플레이\'를 누르면 설치된 로블록스 앱이 열려요.',
    colors: ['#334155', '#0ea5e9'],
    pc: { via: 'Roblox 앱', install: 'https://www.roblox.com/download' },
    android: { pkg: 'com.roblox.client', install: 'https://play.google.com/store/apps/details?id=com.roblox.client' },
    cloud: null,
  },
].map((g) => ({ ...g, key: 'pc:' + g.id, official: true, online: true, category: 'Official', tags: '', thumb: tile(g.title, g.dev, g.colors), search: [g.title, g.ko, ...g.aliases].join(' ').toLowerCase() }));

export const officialByKey = new Map(OFFICIAL.map((g) => [g.key, g]));
export const searchOfficial = (q) => { const w = q.trim().toLowerCase(); return w ? OFFICIAL.filter((g) => g.search.includes(w)) : []; };
