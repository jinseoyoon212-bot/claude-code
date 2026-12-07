// Firebase 콘솔의 firebaseConfig 코드(그대로 복사한 것)를 .env 로 바꿔 줍니다.
// 사용법: 복사한 코드를 firebase-config.txt 로 저장한 뒤
//   node scripts/firebase-setup.mjs firebase-config.txt [웹 클라이언트 ID]
import { readFileSync, writeFileSync } from 'node:fs';

const [file, webClientId = ''] = process.argv.slice(2);
if (!file) { console.error('사용법: node scripts/firebase-setup.mjs <firebaseConfig 파일> [웹 클라이언트 ID]'); process.exit(1); }
const text = readFileSync(file, 'utf8');
const pick = (k) => (text.match(new RegExp(`${k}\\s*:\\s*["']([^"']+)["']`)) || [])[1] || '';
const keys = { apiKey: 'API_KEY', authDomain: 'AUTH_DOMAIN', projectId: 'PROJECT_ID', storageBucket: 'STORAGE_BUCKET', messagingSenderId: 'MESSAGING_SENDER_ID', appId: 'APP_ID' };
const lines = Object.entries(keys).map(([k, e]) => `VITE_FIREBASE_${e}=${pick(k)}`);
lines.push(`VITE_GOOGLE_WEB_CLIENT_ID=${webClientId}`);
const missing = Object.keys(keys).filter((k) => !pick(k));
if (missing.includes('apiKey') || missing.includes('projectId')) { console.error('apiKey / projectId 를 찾지 못했어요. firebaseConfig 코드 전체를 복사했는지 확인해 주세요.'); process.exit(1); }
writeFileSync('.env', lines.join('\n') + '\n');
writeFileSync('.firebaserc', JSON.stringify({ projects: { default: pick('projectId') } }, null, 2) + '\n');
console.log(`.env 작성 완료 (프로젝트: ${pick('projectId')})${missing.length ? ' · 비어 있는 값: ' + missing.join(', ') : ''}`);
console.log('다음: npx firebase-tools login → npx firebase-tools deploy --only firestore:rules,storage → npm run build');
