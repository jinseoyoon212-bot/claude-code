// Google Material Symbols (Rounded, 채움) SVG에서 쓰는 아이콘만 골라 src/icons.js 로 만듭니다.
// 실행: node scripts/gen-icons.mjs
import { readFileSync, writeFileSync, existsSync } from 'node:fs';

const DIR = 'node_modules/@material-symbols/svg-400/rounded';
const NAMES = `home search bookmarks leaderboard person play_arrow favorite chevron_right chevron_left close arrow_back
fullscreen fullscreen_exit upload download trophy casino share restart_alt create_new_folder thumb_up thumb_down
local_fire_department notifications settings bolt timer sports_esports calendar_month flag kid_star new_label
workspace_premium category tag inventory_2 public history folder delete palette tune cloud database refresh save
info lock logout check add edit wifi_off wifi celebration bar_chart military_tech keyboard volume_up mobile_vibrate login mail
star rocket_launch extension videogame_asset toys checkroom sports_motorsports explore target swords
sports_basketball touch_app sports_mma groups accessibility_new view_in_ar skillet sports_soccer child_care diamond
stadia_controller language smart_toy link content_copy check_circle error waving_hand visibility sentiment_satisfied
grid_view keyboard_arrow_down hourglass_top cards photo_library
mobile_rotate open_in_new folder_open html content_paste speed description block
menu left_panel_close left_panel_open verified devices`.split(/\s+/);

const out = {};
for (const n of NAMES) {
  const file = [`${DIR}/${n}-fill.svg`, `${DIR}/${n}.svg`].find(existsSync);
  if (!file) { console.warn('없음:', n); continue; }
  const d = [...readFileSync(file, 'utf8').matchAll(/ d="([^"]+)"/g)].map((m) => m[1]).join(' ');
  out[n] = d;
}
writeFileSync('src/icons.js', `// 자동 생성 파일 (scripts/gen-icons.mjs) — Google Material Symbols Rounded, Apache License 2.0
const D = ${JSON.stringify(out, null, 0).replace(/","/g, '",\n  "')};
export const icon = (name, cls = '') => D[name] ? \`<svg class="ms \${cls}" viewBox="0 -960 960 960" aria-hidden="true"><path d="\${D[name]}"/></svg>\` : '';
export const hasIcon = (name) => name in D;
`);
console.log(Object.keys(out).length, 'icons');
