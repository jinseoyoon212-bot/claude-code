// 공식 PC 게임 실행 (Windows): 각 게임 회사의 공식 런처/클라이언트로 실행만 해 줌.
// 게임 파일을 이 앱이 직접 실행하거나 고치지 않음. 화면(renderer)은 게임 id 만 보낼 수 있고,
// 실제로 여는 주소·프로그램은 아래 목록에 고정되어 있음.
const fs = require('node:fs');
const path = require('node:path');
const { execFileSync, spawn } = require('node:child_process');

const isWin = process.platform === 'win32';
const PD = process.env.ProgramData || 'C:\\ProgramData';
const PF86 = process.env['ProgramFiles(x86)'] || 'C:\\Program Files (x86)';
const LAD = process.env.LOCALAPPDATA || '';
const readJSON = (f) => { try { return JSON.parse(fs.readFileSync(f, 'utf8')); } catch { return null; } };

// ── 설치 확인
function epicHas(appName) {
  const d = readJSON(path.join(PD, 'Epic', 'UnrealEngineLauncher', 'LauncherInstalled.dat'));
  return Boolean(d?.InstallationList?.some((x) => x.AppName === appName));
}
function riotClientPath() {
  const d = readJSON(path.join(PD, 'Riot Games', 'RiotClientInstalls.json'));
  const p = d?.rc_default || d?.rc_live;
  return p && fs.existsSync(p) ? p : null;
}
const valorantHas = () => fs.existsSync(path.join(PD, 'Riot Games', 'Metadata', 'valorant.live', 'valorant.live.product_settings.yaml'));
function steamRoot() {
  try {
    const out = execFileSync('reg', ['query', 'HKCU\\Software\\Valve\\Steam', '/v', 'SteamPath'], { encoding: 'utf8', timeout: 3000, windowsHide: true });
    const m = /SteamPath\s+REG_SZ\s+(.+)/.exec(out); if (m) return m[1].trim().replace(/\//g, '\\');
  } catch {}
  const d = path.join(PF86, 'Steam'); return fs.existsSync(d) ? d : null;
}
function steamHas(appId) {
  const root = steamRoot(); if (!root) return false;
  const libs = new Set([root]);
  try { for (const m of fs.readFileSync(path.join(root, 'steamapps', 'libraryfolders.vdf'), 'utf8').matchAll(/"path"\s+"([^"]+)"/g)) libs.add(m[1].replace(/\\\\/g, '\\')); } catch {}
  return [...libs].some((l) => fs.existsSync(path.join(l, 'steamapps', `appmanifest_${appId}.acf`)));
}
const gogHas = (folder) => fs.existsSync(path.join(PF86, 'GOG Galaxy', 'Games', folder));
function robloxHas() {
  try { const v = path.join(LAD, 'Roblox', 'Versions'); return fs.readdirSync(v).some((d) => fs.existsSync(path.join(v, d, 'RobloxPlayerBeta.exe'))); } catch { return false; }
}

// ── 게임별 실행 방법 (공식 런처 주소·명령만)
const GAMES = {
  fortnite: {
    status: () => (epicHas('Fortnite') ? 'Epic Games 런처' : null),
    launch: (open) => open('com.epicgames.launcher://apps/fn%3A4fe75bbc5a674f4f9b356b5c90567da5%3AFortnite?action=launch&silent=true'),
  },
  valorant: {
    status: () => (riotClientPath() && valorantHas() ? 'Riot 클라이언트' : null),
    launch: () => { spawn(riotClientPath(), ['--launch-product=valorant', '--launch-patchline=live'], { detached: true, stdio: 'ignore' }).unref(); },
  },
  cyberpunk: {
    status: () => (steamHas(1091500) ? 'Steam' : gogHas('Cyberpunk 2077') ? 'GOG GALAXY' : null),
    launch: (open) => (steamHas(1091500) ? open('steam://rungameid/1091500') : open('goggalaxy://openGameView/1423049311')),
  },
  roblox: {
    // 로블록스는 웹사이트에서 원하는 게임의 '플레이'를 누르면 설치된 공식 앱이 열리는 방식
    status: () => (robloxHas() ? 'Roblox 앱' : null),
    launch: (open) => open('https://www.roblox.com/home'),
  },
};

function status() {
  const out = {};
  for (const [id, g] of Object.entries(GAMES)) { try { out[id] = isWin ? g.status() : null; } catch { out[id] = null; } }
  return out;
}
// 결과: 'launched' | 'not-installed' | 'unsupported'
async function launch(id, open) {
  const g = GAMES[id];
  if (!g) return 'unsupported';
  if (!isWin) return 'unsupported';
  if (!g.status()) return 'not-installed';
  await g.launch(open);
  return 'launched';
}

// 공식 클라우드 게임 (브라우저로 즐기는 공식 서비스)
const CLOUD = {
  fortnite: 'https://www.xbox.com/play/games/fortnite/BT5P2X999VH2',
  cyberpunk: 'https://play.geforcenow.com/',
};

module.exports = { status, launch, CLOUD };
