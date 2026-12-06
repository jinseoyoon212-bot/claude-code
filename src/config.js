// ─────────────────────────────────────────────────────────────
// Firebase 설정 (구글/이메일 로그인, 온라인 리더보드, 커뮤니티 업로드)
// 비워두면 "로컬 모드"로 동작합니다: 이메일 계정·랭킹·업로드가 이 기기에만 저장됩니다.
// 값은 여기 직접 쓰거나, 빌드할 때 .env 파일의 VITE_FIREBASE_* 로 넣을 수 있습니다.
// ─────────────────────────────────────────────────────────────
const env = import.meta.env;

export const firebaseConfig = {
  apiKey: env.VITE_FIREBASE_API_KEY || '',
  authDomain: env.VITE_FIREBASE_AUTH_DOMAIN || '',
  projectId: env.VITE_FIREBASE_PROJECT_ID || '',
  storageBucket: env.VITE_FIREBASE_STORAGE_BUCKET || '',
  messagingSenderId: env.VITE_FIREBASE_MESSAGING_SENDER_ID || '',
  appId: env.VITE_FIREBASE_APP_ID || '',
};

// Android 앱의 구글 로그인용 "웹 클라이언트 ID" (Firebase 콘솔 > Authentication > Google 에서 확인)
export const googleWebClientId = env.VITE_GOOGLE_WEB_CLIENT_ID || '';

export const cloudEnabled = Boolean(firebaseConfig.apiKey && firebaseConfig.projectId);

// 게임 목록 출처: GameMonetize 퍼블리셔 피드 (임베드 배포가 허용된 HTML5 게임)
export const FEED_URL = 'https://gamemonetize.com/feed.php?format=0&num=100&page=1';
export const gameUrl = (hash) => `https://html5.gamemonetize.co/${hash}/`;
export const thumbUrl = (hash) => `https://img.gamemonetize.com/${hash}/512x384.jpg`;
