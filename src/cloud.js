// 로그인 + 리더보드 + 커뮤니티 업로드
// Firebase 설정이 있으면 "클라우드 모드", 없으면 이 기기에만 저장되는 "로컬 모드".
import { firebaseConfig, googleWebClientId, cloudEnabled } from './config.js';
import { kvGet, kvSet } from './store.js';

export const mode = cloudEnabled ? 'cloud' : 'local';
const listeners = new Set();
export let user = null; // { uid, name, email, photo, provider }
const emit = () => listeners.forEach((fn) => fn(user));
export const onUser = (fn) => { listeners.add(fn); fn(user); return () => listeners.delete(fn); };

const isNative = () => Boolean(window.Capacitor?.isNativePlatform?.());

// ───────────── Firebase (필요할 때만 불러옴) ─────────────
let fb;
async function firebase() {
  if (fb) return fb;
  const [{ initializeApp }, authM, fsM, stM] = await Promise.all([
    import('firebase/app'), import('firebase/auth'), import('firebase/firestore'), import('firebase/storage'),
  ]);
  const app = initializeApp(firebaseConfig);
  const auth = authM.initializeAuth(app, {
    persistence: [authM.indexedDBLocalPersistence, authM.browserLocalPersistence],
    popupRedirectResolver: authM.browserPopupRedirectResolver,
  });
  fb = { app, auth, a: authM, db: fsM.getFirestore(app), f: fsM, st: stM.getStorage(app), s: stM };
  return fb;
}

// ───────────── 로컬 모드 계정 ─────────────
async function sha(text) {
  const buf = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(text));
  return [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');
}
const nameFromEmail = (e) => e.split('@')[0];

export async function initAuth() {
  if (mode === 'local') {
    const email = await kvGet('session', null);
    const accounts = await kvGet('accounts', {});
    if (email && accounts[email]) user = publicUser(accounts[email]);
    emit();
    return;
  }
  const { auth, a } = await firebase();
  a.onAuthStateChanged(auth, (u) => {
    user = u ? { uid: u.uid, name: u.displayName || nameFromEmail(u.email || 'player'), email: u.email, photo: u.photoURL, provider: u.providerData[0]?.providerId } : null;
    emit();
  });
}
const publicUser = (acc) => ({ uid: acc.uid, name: acc.name, email: acc.email, photo: null, provider: 'local' });

function friendly(err) {
  const code = err?.code || '';
  const map = {
    'auth/invalid-email': '이메일 형식이 올바르지 않아요.',
    'auth/missing-password': '비밀번호를 입력해 주세요.',
    'auth/weak-password': '비밀번호는 6자 이상이어야 해요.',
    'auth/email-already-in-use': '이미 가입된 이메일이에요. 로그인해 주세요.',
    'auth/invalid-credential': '이메일 또는 비밀번호가 맞지 않아요.',
    'auth/wrong-password': '이메일 또는 비밀번호가 맞지 않아요.',
    'auth/user-not-found': '가입되지 않은 이메일이에요.',
    'auth/popup-closed-by-user': '로그인 창이 닫혔어요.',
    'auth/network-request-failed': '인터넷 연결을 확인해 주세요.',
    'auth/too-many-requests': '시도가 너무 많아요. 잠시 후 다시 해주세요.',
  };
  return new Error(map[code] || err?.message || '알 수 없는 오류');
}

export async function signUpEmail(email, password, name) {
  email = email.trim().toLowerCase();
  if (password.length < 6) throw friendly({ code: 'auth/weak-password' });
  if (mode === 'local') {
    if (!/^\S+@\S+\.\S+$/.test(email)) throw friendly({ code: 'auth/invalid-email' });
    const accounts = await kvGet('accounts', {});
    if (accounts[email]) throw friendly({ code: 'auth/email-already-in-use' });
    const salt = crypto.randomUUID();
    accounts[email] = { uid: 'local-' + crypto.randomUUID(), email, name: name || nameFromEmail(email), salt, hash: await sha(salt + password) };
    await kvSet('accounts', accounts); await kvSet('session', email);
    user = publicUser(accounts[email]); emit(); return user;
  }
  const { auth, a } = await firebase();
  try {
    const cred = await a.createUserWithEmailAndPassword(auth, email, password);
    if (name) await a.updateProfile(cred.user, { displayName: name });
    user = { ...user, uid: cred.user.uid, name: name || nameFromEmail(email), email, provider: 'password' }; emit();
    a.sendEmailVerification(cred.user).catch(() => {});
    return user;
  } catch (e) { throw friendly(e); }
}

export async function signInEmail(email, password) {
  email = email.trim().toLowerCase();
  if (mode === 'local') {
    const accounts = await kvGet('accounts', {});
    const acc = accounts[email];
    if (!acc) throw friendly({ code: 'auth/user-not-found' });
    if ((await sha(acc.salt + password)) !== acc.hash) throw friendly({ code: 'auth/wrong-password' });
    await kvSet('session', email); user = publicUser(acc); emit(); return user;
  }
  const { auth, a } = await firebase();
  try { await a.signInWithEmailAndPassword(auth, email, password); return user; } catch (e) { throw friendly(e); }
}

export async function resetPassword(email) {
  if (mode === 'local') throw new Error('로컬 모드에서는 비밀번호 재설정 메일을 보낼 수 없어요.');
  const { auth, a } = await firebase();
  try { await a.sendPasswordResetEmail(auth, email.trim()); } catch (e) { throw friendly(e); }
}

export async function signInGoogle() {
  if (mode === 'local') throw new Error('구글 로그인은 Firebase 설정이 필요해요. (README의 "로그인 설정" 참고)');
  const { auth, a } = await firebase();
  try {
    if (isNative()) {
      // Android: 웹뷰 팝업은 구글이 막기 때문에 네이티브 구글 로그인 → Firebase 토큰 교환
      if (!googleWebClientId) throw new Error('VITE_GOOGLE_WEB_CLIENT_ID 설정이 필요해요.');
      const { SocialLogin } = await import('@capgo/capacitor-social-login');
      await SocialLogin.initialize({ google: { webClientId: googleWebClientId } });
      const res = await SocialLogin.login({ provider: 'google', options: { scopes: ['email', 'profile'] } });
      const idToken = res.result?.idToken;
      if (!idToken) throw new Error('구글 토큰을 받지 못했어요.');
      await a.signInWithCredential(auth, a.GoogleAuthProvider.credential(idToken));
    } else {
      const provider = new a.GoogleAuthProvider();
      provider.setCustomParameters({ prompt: 'select_account' });
      await a.signInWithPopup(auth, provider);
    }
    return user;
  } catch (e) { throw friendly(e); }
}

export async function signOut() {
  if (mode === 'local') { await kvSet('session', null); user = null; emit(); return; }
  const { auth, a } = await firebase();
  await a.signOut(auth);
  if (isNative()) import('@capgo/capacitor-social-login').then(({ SocialLogin }) => SocialLogin.logout({ provider: 'google' })).catch(() => {});
}

// ───────────── 리더보드 ─────────────
// 전체 랭킹: XP (플레이 1분 = 10XP, 게임 1회 = 5XP)
export async function pushXP(xp, info = {}) {
  const me = { ...(user || { uid: 'guest', name: '게스트 (이 기기)' }), ...info };
  if (mode === 'local' || !user) {
    const board = await kvGet('localBoard', {});
    board[me.uid] = { name: me.name, photo: me.photo || null, emoji: me.emoji || null, bg: me.bg || null, xp };
    return kvSet('localBoard', board);
  }
  const { db, f } = await firebase();
  await f.setDoc(f.doc(db, 'users', me.uid), { name: me.name, photo: me.photo || null, emoji: me.emoji || null, bg: me.bg || null, xp, updatedAt: f.serverTimestamp() }, { merge: true });
}

export async function topXP() {
  if (mode === 'local') {
    const board = await kvGet('localBoard', {});
    return Object.entries(board).map(([uid, v]) => ({ uid, ...v, score: v.xp })).sort((x, y) => y.score - x.score).slice(0, 50);
  }
  const { db, f } = await firebase();
  const snap = await f.getDocs(f.query(f.collection(db, 'users'), f.orderBy('xp', 'desc'), f.limit(50)));
  return snap.docs.map((d) => ({ uid: d.id, ...d.data(), score: d.data().xp }));
}

// 게임별 랭킹: 게임이 window.parent.postMessage({ type: 'playnest:score', score }) 로 점수를 보내면 기록
export async function pushScore(gameKey, score, info = {}) {
  const me = { ...(user || { uid: 'guest', name: '게스트 (이 기기)' }), ...info };
  if (mode === 'local' || !user) {
    const k = 'scores:' + gameKey;
    const list = await kvGet(k, []);
    const prev = list.find((e) => e.uid === me.uid);
    if (prev && prev.score >= score) return;
    await kvSet(k, [...list.filter((e) => e.uid !== me.uid), { uid: me.uid, name: me.name, score }]);
    return;
  }
  const { db, f } = await firebase();
  const ref = f.doc(db, 'scores', gameKey, 'entries', me.uid);
  const cur = await f.getDoc(ref);
  if (cur.exists() && cur.data().score >= score) return;
  await f.setDoc(ref, { name: me.name, photo: me.photo || null, emoji: me.emoji || null, bg: me.bg || null, score, at: f.serverTimestamp() });
}

export async function topScores(gameKey) {
  if (mode === 'local') return (await kvGet('scores:' + gameKey, [])).sort((x, y) => y.score - x.score).slice(0, 50);
  const { db, f } = await firebase();
  const snap = await f.getDocs(f.query(f.collection(db, 'scores', gameKey, 'entries'), f.orderBy('score', 'desc'), f.limit(50)));
  return snap.docs.map((d) => ({ uid: d.id, ...d.data() }));
}

// ───────────── 커뮤니티 업로드 (클라우드 모드 전용) ─────────────
export async function publishGame(meta, file, thumb) {
  if (mode === 'local') throw new Error('커뮤니티 공개는 Firebase 설정이 필요해요.');
  if (!user) throw new Error('공개하려면 로그인해 주세요.');
  const { db, f, st, s } = await firebase();
  const ref = f.doc(f.collection(db, 'community'));
  let thumbUrl = null;
  if (thumb) { const tr = s.ref(st, `community/${ref.id}/thumb.jpg`); await s.uploadBytes(tr, thumb); thumbUrl = await s.getDownloadURL(tr); }
  // 웹 주소 게임: 파일 없이 주소만 공유
  let fileUrl = null;
  if (meta.kind !== 'url') {
    const path = `community/${ref.id}/game.${meta.kind === 'zip' ? 'zip' : 'html'}`;
    await s.uploadBytes(s.ref(st, path), file);
    fileUrl = await s.getDownloadURL(s.ref(st, path));
  }
  await f.setDoc(ref, { title: meta.title, category: meta.category, desc: meta.desc || '', kind: meta.kind, size: file?.size || 0,
    fileUrl, url: meta.kind === 'url' ? meta.url : null, thumbUrl, owner: user.uid, ownerName: user.name, createdAt: f.serverTimestamp() });
  return ref.id;
}

export async function listCommunity() {
  if (mode === 'local') return [];
  const { db, f } = await firebase();
  const snap = await f.getDocs(f.query(f.collection(db, 'community'), f.orderBy('createdAt', 'desc'), f.limit(100)));
  return snap.docs.map((d) => ({ id: d.id, ...d.data() }));
}
