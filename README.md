# PlayNest — HTML5 게임 런처 (Windows EXE / Android APK)

게임 **38,822개**가 들어 있는 게임 런처입니다. 어두운 보라 톤, 가로 스크롤 줄, 하단 탭바 구성이고, 누르면 납작해졌다가 스프링으로 튕기는 "쫀득한" 애니메이션이 모든 버튼·카드·시트에 들어가 있습니다.

| 기능 | 설명 |
|---|---|
| 게임 목록 | GameMonetize 퍼블리셔 피드의 게임 38,822개 내장 + 하루 한 번 새 게임 자동 추가 (새 게임이 생기면 🔔 알림) |
| 플레이 | 앱 안 전체 화면 플레이어, 플레이 시간 타이머, 전체 화면(F11) |
| 오프라인 저장 | 업로드한 게임, 커뮤니티에서 받은 게임은 기기에 저장되어 **인터넷 없이** 실행 |
| 업로드 | `.html` 한 파일 또는 `index.html`이 든 `.zip` 업로드 → 오프라인 게임으로 저장, 원하면 커뮤니티에 공개 |
| 리더보드 | 전체 XP 랭킹(1분 = 10XP, 1판 = 5XP) + 게임별 점수 랭킹 + 내 기록 |
| 로그인 | 이메일 가입/로그인/비밀번호 재설정, 구글 로그인 (Windows: 팝업, Android: 네이티브 구글 로그인) |
| 기타 | 검색(제목·태그), 22개 카테고리, 즐겨찾기, 최근 플레이, 오늘의 추천, 레벨/XP, 뒤로가기로 시트 닫기, 아래로 끌어 시트 닫기 |

## 게임 목록의 출처

게임은 직접 만들지 않았고, **GameMonetize 공개 퍼블리셔 피드**(`gamemonetize.com/feed.php`)에서 가져왔습니다. 이 피드는 다른 사이트·앱이 게임을 임베드해서 서비스하라고 공개된 배포 채널이라서, 런처에 넣어도 됩니다. 저장하는 건 메타데이터(제목, 카테고리, 썸네일 주소, 실행 주소)뿐이고, 게임 파일은 제공사 서버에서 실행됩니다. 게임 안에는 제공사 광고가 나올 수 있습니다.

그래서 **피드 게임은 온라인 전용**입니다. 게임 파일을 몰래 내려받아 재배포하면 제공 조건을 어기게 되기 때문입니다. 오프라인 저장은 권리가 분명한 게임(직접 업로드한 게임, 커뮤니티에 공개된 게임)에만 적용됩니다.

목록 다시 받기: `npm run catalog`

## 빌드

```bash
npm ci
npm run dev            # 브라우저에서 개발
npm run dist:win       # Windows: release/PlayNest Setup 1.0.0.exe (설치형) + PlayNest-1.0.0-portable.exe
npm run dist:android   # Android: android/app/build/outputs/apk/release/app-release.apk  (Android SDK 필요)
```

- `.github/workflows/build.yml`: `v1.0.0` 같은 태그를 push하거나 Actions 탭에서 실행하면 Windows 설치 파일과 APK를 빌드해서 Artifacts로 올립니다.
- **APK 서명**: `android/keystore.properties`(storeFile / storePassword / keyAlias / keyPassword)가 있으면 그 키로, 없으면 디버그 키로 서명합니다. 스토어에 올리거나 업데이트를 이어서 배포하려면 본인 키를 만들어 두세요.
  ```bash
  keytool -genkeypair -keystore android/release.jks -alias playnest -keyalg RSA -keysize 2048 -validity 10000
  ```

## 로그인 설정 (Firebase)

설정이 없으면 **로컬 모드**로 동작합니다. 이메일 계정, 랭킹, 업로드가 이 기기에만 저장되고, 구글 로그인과 커뮤니티는 꺼집니다. 온라인 모드를 쓰려면:

1. [Firebase 콘솔](https://console.firebase.google.com)에서 프로젝트를 만들고 **웹 앱**을 추가합니다.
2. Authentication → 로그인 방법에서 **이메일/비밀번호**와 **Google**을 켭니다.
3. Firestore와 Storage를 만들고, `firebase/firestore.rules`, `firebase/storage.rules`를 붙여 넣습니다.
4. `.env.example`을 `.env`로 복사하고 값을 채운 다음 다시 빌드합니다.
5. Android 구글 로그인:
   - `VITE_GOOGLE_WEB_CLIENT_ID`에 Authentication → Google → "웹 SDK 구성"의 **웹 클라이언트 ID**를 넣습니다.
   - Firebase 프로젝트에 Android 앱(`com.playnest.launcher`)을 추가하고, APK 서명 키의 **SHA-1**을 등록합니다.
   - SHA-1 확인: `keytool -list -v -keystore android/release.jks`
6. Windows 앱은 `http://localhost:41730`에서 화면을 띄웁니다. `localhost`는 Firebase가 기본으로 허용하는 도메인이라서 따로 추가하지 않아도 됩니다.

## 게임 제작자용: 점수 연동

업로드한 게임에서 아래 한 줄을 호출하면 게임별 랭킹에 점수가 올라갑니다.

```js
window.parent.postMessage({ type: 'playnest:score', score: 1234 }, '*');
```

업로드 게임은 런처와 분리된 sandbox iframe에서 실행됩니다. 그래서 게임 코드가 로그인 정보나 저장된 기록에 접근할 수 없습니다.

## 구조

```
src/main.js      화면(홈/검색/내 게임/랭킹/나), 게임 시트, 플레이어, 업로드
src/catalog.js   게임 목록 로드·검색·추천·새 게임 갱신
src/cloud.js     로그인, 리더보드, 커뮤니티 (Firebase / 로컬 모드)
src/offline.js   업로드 .html/.zip → 오프라인 실행 문서로 변환
src/store.js     IndexedDB (기록, 즐겨찾기, 오프라인 게임 파일)
src/style.css    디자인 + 스프링 애니메이션
electron/        Windows 앱
android/         Android 앱 (Capacitor)
scripts/fetch-catalog.mjs  게임 목록 생성
```
