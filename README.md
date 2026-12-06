# PlayNest — HTML5 게임 런처 (Windows EXE / Android APK)

게임 **38,822개**가 들어 있는 게임 런처입니다.

- **로고**: 보라→핑크 그라디언트 앱 아이콘(재생 버튼 + 궤도 링 + 반짝임)과 `PLAY NEST` 워드마크
- **폰트**: 영문은 Outfit(기하학 산세리프), 한글은 Pretendard
- **아이콘**: Google Material Symbols **Rounded**(둥근 모서리, 채움 스타일)
- **애니메이션**: 튕김 없이 부드럽게 나타나는 페이드 + 살짝 위로 이동. 버튼과 카드는 누르면 살짝 들어감(96%)
- **게임 화면**: 게임을 누르면 팝업이 아니라 독립된 페이지(`#/game?k=…`)로 이동. 뒤로가기 버튼, 브라우저/안드로이드 뒤로가기 모두 지원

| 기능 | 설명 |
|---|---|
| 게임 목록 | GameMonetize 퍼블리셔 피드의 게임 38,822개 내장. 하루 한 번 새 게임을 자동으로 추가하고 NEW 배지와 🔔 알림을 띄움 |
| 홈 | 자동 슬라이드 히어로, 출석 체크, 오늘의 미션, 이어서 플레이, 맞춤 추천, 오늘의 TOP 10, 카테고리 타일, 인기 태그 |
| 맞춤 추천 | 첫 실행 때 고른 장르, 플레이 기록, 👍/👎, 즐겨찾기를 바탕으로 매일 새로 추천 |
| 게임 페이지 | 독립 화면. 큰 썸네일, 설명, 태그, 좋아요/싫어요, 즐겨찾기, 컬렉션 담기, 공유, 게임별 랭킹, 비슷한 게임 12개 |
| 플레이어 | 다시 시작, 즐겨찾기, 공유, 전체 화면(F). 창이 안 보일 때는 플레이 시간이 멈춤. 45초 이상 플레이하면 평가를 물어봄 |
| 랜덤 룰렛 | 🎲 버튼이나 R 키. 카테고리를 고르고 슬롯처럼 돌려서 게임 뽑기 |
| 컬렉션 | 나만의 게임 모음 만들기(이름·아이콘), 컬렉션 안에서 랜덤 플레이 |
| 성장 | XP/레벨, 업적 20개, 일일 미션 3개, 연속 출석 보너스. 달성하면 폭죽과 효과음 |
| 랭킹 | 전체 XP 랭킹(1~3위 시상대), 내 기록, 업적 탭 |
| 통계 | 최근 7일 플레이 시간 차트, 많이 한 카테고리 |
| 오프라인 | 업로드한 게임과 커뮤니티 게임을 기기에 저장해 인터넷 없이 실행 |
| 업로드 | `.html` 또는 `.zip` 업로드, 커뮤니티 공개, 점수 연동 API |
| 로그인 | 이메일 가입/로그인/비밀번호 재설정, 구글 로그인 |
| 꾸미기 | 다크/블랙/라이트 테마, 포인트 색 6가지, 카드 크기, 애니메이션 강도, 효과음·진동 켜고 끄기, 프로필 이모지 아바타와 닉네임 |
| 백업 | 기록·컬렉션·설정을 JSON 파일로 저장하거나 복사, 다른 기기에서 복원 |
| 화면 | 데스크톱은 사이드바(컬렉션·카테고리 바로가기), 모바일은 떠 있는 탭바. 단축키: `/` 검색, `R` 랜덤, `Esc` 닫기 |

## 게임 목록의 출처

게임은 직접 만들지 않았고, **GameMonetize 공개 퍼블리셔 피드**(`gamemonetize.com/feed.php`)에서 가져왔습니다. 이 피드는 다른 사이트·앱이 게임을 임베드해서 서비스하라고 공개된 배포 채널이라서, 런처에 넣어도 됩니다. 저장하는 건 메타데이터(제목, 카테고리, 썸네일 주소, 실행 주소)뿐이고, 게임 파일은 제공사 서버에서 실행됩니다. 게임 안에는 제공사 광고가 나올 수 있습니다.

그래서 **피드 게임은 온라인 전용**입니다. 게임 파일을 몰래 내려받아 재배포하면 제공 조건을 어기게 되기 때문입니다. 오프라인 저장은 권리가 분명한 게임(직접 업로드한 게임, 커뮤니티에 공개된 게임)에만 적용됩니다.

목록 다시 받기: `npm run catalog`

## 빌드

```bash
npm ci
npm run dev            # 브라우저에서 개발
npm run dist:win       # Windows: release/PlayNest Setup 2.1.0.exe (설치형) + PlayNest-2.1.0-portable.exe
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
src/main.js      화면(홈/검색/내 게임/컬렉션/랭킹/나/게임 페이지), 플레이어, 룰렛, 업로드, 백업
src/features.js  업적, 일일 미션, 추천, 비슷한 게임, 컬렉션, 통계
src/ui.js        아이콘, 토스트, 시트, 효과음, 진동, 폭죽, 테마
src/icons.js     Material Symbols Rounded 아이콘 (scripts/gen-icons.mjs로 생성)
src/catalog.js   게임 목록 로드·검색·추천·새 게임 갱신
src/cloud.js     로그인, 리더보드, 커뮤니티 (Firebase / 로컬 모드)
src/offline.js   업로드 .html/.zip → 오프라인 실행 문서로 변환
src/store.js     IndexedDB (기록, 즐겨찾기, 오프라인 게임 파일)
src/style.css    디자인 + 부드러운 애니메이션
electron/        Windows 앱
android/         Android 앱 (Capacitor)
scripts/fetch-catalog.mjs  게임 목록 생성
scripts/gen-icons.mjs      아이콘 모음 생성 (node scripts/gen-icons.mjs)
public/icon.svg            로고 원본
```

## 사용한 리소스

- 아이콘: [Material Symbols](https://fonts.google.com/icons) Rounded — Apache License 2.0
- 폰트: [Outfit](https://fonts.google.com/specimen/Outfit) — SIL Open Font License 1.1, [Pretendard](https://github.com/orioncactus/pretendard) — SIL OFL 1.1
