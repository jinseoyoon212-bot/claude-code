# Astra Games — HTML5 게임 런처 (Windows EXE / Android APK)

게임 **38,822개**가 들어 있는 게임 런처입니다.

- **로고 (v3.0)**: Astra Games 삼각형 A 마크. 모바일 상단·접힌 사이드바는 마크만, 펼친 사이드바는 마크 + "Astra Games"
- **로고 글자 (v3.2)**: 펼친 사이드바와 시작 화면은 "(마크) Games". 글꼴은 느림보 고딕(SlowGothic, 눈누 무료 폰트)이며 앱에 내장(`src/fonts/SlowGothic.woff2`)해서 오프라인에서도 표시
- **시작 화면 (v3.3)**: 약 2.7초. 검은 배경 뒤로 형태 없는 초록 빛(크게 흐린 빛 3겹)이 은은하게 번지며 천천히 움직이고, 로고는 흐릿함→선명하게, "Games"는 넓은 글자 간격이 천천히 좁혀지며 나타난 뒤 옅은 광택이 지나감. 필름 입자·가장자리 어둡게 처리, 머리카락처럼 가는 로딩 줄. 화면을 누르면 건너뜀
- **디자인 (v3.0)**: 게임 콘솔 대시보드 스타일. 네모난 타일(모서리 4px), 평면 단색 패널, 마우스·키보드 포커스 시 흰 테두리 + 살짝 확대, 사이드바 왼쪽 강조 막대, 화면 폭 전체의 하단 탭바, 기본 포인트 색 그린
- **폰트**: Windows 는 Segoe UI, 그 외(Android 등)와 한글은 Pretendard
- **이름이 바뀌어도 그대로인 것**: 앱 ID `com.playnest.launcher`, 백업 파일 형식 → 기존 저장 기록·업데이트 설치가 그대로 이어짐
- **아이콘**: Google Material Symbols **Rounded**(둥근 모서리, 채움 스타일)
- **애니메이션**: 튕김 없이 부드럽게 나타나는 페이드 + 살짝 위로 이동. 버튼과 카드는 누르면 살짝 들어감(96%)
- **게임 실행 최적화 (v3.4)**: 게임 페이지를 여는 순간 게임 서버에 미리 연결(preconnect)·게임 첫 페이지를 미리 받아 둠(prefetch). 게임 창은 지연 없이 최우선 순위로 로딩, 플레이어 열림 애니메이션 0.22초로 단축. Windows는 디스크 캐시 2GB(두 번째 실행부터 훨씬 빠름), 창이 가려져도 게임 속도 저하 없음, GPU 래스터 기능 켬
- **광고 완전 삭제 (v3.4)**: 게임이 불러오는 GameMonetize 광고 SDK 자체를 앱에 들어 있는 빈 SDK(`public/gm-sdk-stub.js`)로 바꿔 끼움 → 광고 화면, "5초 뒤 건너뛰기" 카운트다운, 광고 대기 시간이 모두 사라지고 게임이 바로 시작. 보상형 광고는 시청 완료로 처리돼 보상도 그대로 받음
- **가로 화면 고정 (v3.4)**: 데스크톱과 태블릿(화면 짧은 변 600dp 이상)은 세로 게임도 항상 가로 화면으로 실행. 휴대폰은 기존처럼 게임 방향을 따름
- **검색 (v3.4.4)**: 한글을 조합하는 중(띄어쓰기·엔터 전)에도 바로 결과가 바뀜. 조합 중 입력 이벤트를 안 보내는 키보드도 지원. 검색창은 일반 글자 입력칸으로 키보드에 알려서 Gboard 등에서 한/영 전환이 막히지 않음(v3.4.3). v3.4.4: Android 앱이 키보드 입력을 가로채던 설정(Capacitor `captureInput`)을 꺼서 Gboard 한글 전환, 네이버 스마트보드 등에서 조합 중인 글자가 바로 보임 한글 검색어(자동차, 좀비, 공주, 축구 …)는 영어 제목에서도 찾고, 카테고리 한글 이름(퍼즐, 레이싱 …)으로도 검색됨
- **게임 화면**: 게임을 누르면 팝업이 아니라 독립된 페이지(`#/game?k=…`)로 이동. 뒤로가기 버튼, 브라우저/안드로이드 뒤로가기 모두 지원

| 기능 | 설명 |
|---|---|
| 게임 목록 | GameMonetize 퍼블리셔 피드의 게임 38,822개 내장. 하루 한 번 새 게임을 자동으로 추가하고 NEW 배지와 🔔 알림을 띄움 |
| 홈 | 자동 슬라이드 히어로, 이어서 플레이, 맞춤 추천, 오늘의 TOP 10, 카테고리 타일, 인기 태그 |
| 맞춤 추천 | 첫 실행 때 고른 장르, 플레이 기록, 👍/👎, 즐겨찾기를 바탕으로 매일 새로 추천 |
| 게임 페이지 | 독립 화면. 큰 썸네일, 설명, 태그, 좋아요/싫어요, 즐겨찾기, 컬렉션 담기, 공유, 내 플레이 기록, 비슷한 게임 12개 |
| 플레이어 | 다시 시작, 즐겨찾기, 공유, **전체 화면**(F / Esc로 해제). Android는 상태바·내비게이션 바까지 숨기고 게임 방향(가로/세로)으로 자동 회전, 회전 버튼 제공. 플레이 중 화면 꺼짐 방지. 45초 이상 플레이하면 평가를 물어봄 |
| 광고 차단 | Windows·Android 앱에서 광고 SDK를 빈 SDK로 바꾸고 나머지 광고 서버 요청도 막음 (기본 켜짐, '나 → 게임 실행'에서 끄기). 광고 SDK가 "광고 없음"으로 처리해서 게임이 바로 이어짐. 목록: `electron/adblock.cjs`, `android/.../AdBlock.java` |
| Unity·3D 최적화 | Windows: GPU 차단 목록 무시, GPU가 없으면 소프트웨어 WebGL로 대신 실행, 노트북은 고성능 GPU 사용. Android: 하드웨어 가속·큰 메모리·웹뷰 렌더러 우선순위, 게임 안 전체 화면 지원. 공통: 플레이 중에는 뒤 화면을 그리지 않음, **그래픽 품질**(자동/고화질/균형/성능) 설정 |
| 랜덤 룰렛 | 🎲 버튼이나 R 키. 카테고리를 고르고 슬롯처럼 돌려서 게임 뽑기 |
| 컬렉션 | 나만의 게임 모음 만들기(이름·아이콘), 컬렉션 안에서 랜덤 플레이 |
| 랭킹 | 내가 많이 한 게임 순위(플레이 시간 / 플레이 횟수), 많이 한 카테고리 순위. 점수·XP·출석·미션·업적 같은 보상 제도는 v3.1에서 모두 뺌 |
| 통계 | 최근 7일 플레이 시간 차트, 많이 한 카테고리 |
| 게임 추가 | ① **웹 주소** 붙여넣기 (제목·설명·썸네일 자동 읽기) ② **.html / .zip 파일** ③ **게임 폴더** (Unity WebGL 빌드 폴더 그대로). 커뮤니티 공개 |
| 오프라인 | 파일·폴더로 올린 게임과 커뮤니티 게임을 기기에 저장해 인터넷 없이 실행. Unity의 `.br`/`.gz` 압축 파일은 올릴 때 미리 풀어 둠. 게임의 localStorage 저장도 유지 |
| 로그인 | 이메일 가입/로그인/비밀번호 재설정, 구글 로그인 |
| 꾸미기 | 다크/블랙/라이트 테마, 포인트 색 6가지, 카드 크기, 애니메이션 강도, 효과음·진동 켜고 끄기, 프로필 이모지 아바타와 닉네임 |
| 백업 | 기록·컬렉션·설정을 JSON 파일로 저장하거나 복사, 다른 기기에서 복원 |
| 화면 | 데스크톱은 사이드바: 펼치면 로고+Astra Games·메뉴·컬렉션·카테고리, 아래 '접기' 버튼으로 접으면 로고 마크와 메뉴 아이콘 5개만 (상태 저장). 모바일은 하단 탭바. 단축키: `/` 검색, `R` 랜덤, `Esc` 닫기 |

## 게임 목록의 출처

게임은 직접 만들지 않았고, **GameMonetize 공개 퍼블리셔 피드**(`gamemonetize.com/feed.php`)에서 가져왔습니다. 이 피드는 다른 사이트·앱이 게임을 임베드해서 서비스하라고 공개된 배포 채널이라서, 런처에 넣어도 됩니다. 저장하는 건 메타데이터(제목, 카테고리, 썸네일 주소, 실행 주소)뿐이고, 게임 파일은 제공사 서버에서 실행됩니다. 게임 안에는 제공사 광고가 나올 수 있습니다.

> **광고 차단 주의**: GameMonetize 피드는 "광고를 붙여서 서비스한다"는 조건으로 공개된 채널입니다. 광고 차단은 개인적으로 쓰는 용도로만 켜 두세요. 앱을 다른 사람에게 배포하거나 수익을 내려면 광고 차단을 끄고 배포해야 합니다.

그래서 **피드 게임은 온라인 전용**입니다. 게임 파일을 몰래 내려받아 재배포하면 제공 조건을 어기게 되기 때문입니다. 오프라인 저장은 권리가 분명한 게임(직접 업로드한 게임, 커뮤니티에 공개된 게임)에만 적용됩니다.

목록 다시 받기: `npm run catalog`

## 빌드

```bash
npm ci
npm run dev            # 브라우저에서 개발
npm run dist:win       # Windows: release/Astra Games Setup 3.4.4.exe (설치형) + AstraGames-3.4.4-portable.exe
npm run dist:android   # Android: android/app/build/outputs/apk/release/app-release.apk  (Android SDK 필요)
```

- `.github/workflows/build.yml`: `v1.0.0` 같은 태그를 push하거나 Actions 탭에서 실행하면 Windows 설치 파일과 APK를 빌드해서 Artifacts로 올립니다.
- **APK 서명**: `android/keystore.properties`(storeFile / storePassword / keyAlias / keyPassword)가 있으면 그 키로, 없으면 디버그 키로 서명합니다. 스토어에 올리거나 업데이트를 이어서 배포하려면 본인 키를 만들어 두세요.
  ```bash
  keytool -genkeypair -keystore android/release.jks -alias playnest -keyalg RSA -keysize 2048 -validity 10000
  ```

## 웹 버전

```bash
npm run build:web   # vite build → web/ 폴더 (이 폴더를 그대로 웹 호스팅에 올리면 됨)
```

- `web/`은 앱과 같은 파일이에요. **25MB(25,000,000바이트)를 넘는 파일만** 20MB 조각(`이름.part001`, `.part002` …)으로 나눠요. 파일 하나 크기 제한이 있는 호스팅(예: Cloudflare Pages 25MB)용이에요.
- 나눈 파일이 있으면 `split-sw.js`(서비스 워커)가 같이 들어가요. 브라우저가 원래 이름(예: `catalog.json`)을 요청하면 조각을 받아 이어 붙여서 돌려줘요. 그래서 앱 코드는 바꿀 필요가 없어요. `index.html`은 서비스 워커가 준비된 다음에 앱을 시작하도록 자동으로 고쳐져요.
- 나눈 파일이 없으면 `web/`은 `dist/`와 똑같고 서비스 워커도 넣지 않아요.
- 기준 크기 바꾸기(테스트용): `SPLIT_LIMIT_MB=5 npm run build:web`
- 서비스 워커는 **https** 또는 `localhost`에서만 동작해요. 그냥 파일(`file://`)로 열면 안 돼요.
- 웹에서는 앱 전용 기능(광고 SDK 제거, 화면 방향 고정, 상태바 숨김)이 빠지고, 전체 화면과 게임 실행은 똑같이 돼요.

## 로그인 설정 (Firebase)

설정이 없으면 **로컬 모드**로 동작합니다. 이메일 계정, 랭킹, 업로드가 이 기기에만 저장되고, 구글 로그인과 커뮤니티는 꺼집니다. 온라인 모드를 쓰려면:

1. [Firebase 콘솔](https://console.firebase.google.com)에서 프로젝트를 만들고 **웹 앱**을 추가합니다.
2. Authentication → 로그인 방법에서 **이메일/비밀번호**와 **Google**을 켭니다.
3. Firestore와 Storage를 만들고, `firebase/firestore.rules`, `firebase/storage.rules`를 붙여 넣습니다.
4. 프로젝트 설정 → 내 앱 → 웹 앱의 `firebaseConfig` 코드를 통째로 복사해 `firebase-config.txt`로 저장하고 실행합니다:
   ```bash
   node scripts/firebase-setup.mjs firebase-config.txt "<웹 클라이언트 ID>"   # .env, .firebaserc 작성
   npx firebase-tools login
   npx firebase-tools deploy --only firestore:rules,storage                  # 보안 규칙 올리기
   ```
   그다음 다시 빌드합니다. (`.env.example`을 `.env`로 복사해 직접 채워도 됩니다)
5. Android 구글 로그인:
   - `VITE_GOOGLE_WEB_CLIENT_ID`에 Authentication → Google → "웹 SDK 구성"의 **웹 클라이언트 ID**를 넣습니다.
   - Firebase 프로젝트에 Android 앱(`com.playnest.launcher`)을 추가하고, APK 서명 키의 **SHA-1**을 등록합니다.
   - SHA-1 확인: `keytool -list -v -keystore android/release.jks` (현재 배포 APK의 SHA-1: `cec59dbf24253ef865453af878df3a074c65087e`)
6. Windows 앱은 `http://localhost:41730`에서 화면을 띄웁니다. `localhost`는 Firebase가 기본으로 허용하는 도메인이라서 따로 추가하지 않아도 됩니다.

## 게임 제작자용: 보안

업로드 게임은 런처와 분리된 sandbox iframe에서 실행됩니다. 그래서 게임 코드가 로그인 정보나 저장된 기록에 접근할 수 없습니다.

### 업로드 게임 실행 방식 (`src/runner.js`)

게임 파일을 iframe 안의 **가상 파일 시스템**으로 넘깁니다. iframe 안의 작은 스크립트가 `fetch`, `XMLHttpRequest`, `<script src>`, `<img src>`, `new Audio()`, CSS `url()` 요청을 가로채서 저장된 파일로 연결합니다. 그래서 Unity처럼 코드에서 `"Build/" + 파일명`으로 경로를 만드는 엔진도 그대로 동작합니다.

- 지원: Unity WebGL(2020 이후, `.br`/`.gz`/압축 없음), Construct, Phaser, Cocos, 일반 HTML5
- 한계: sandbox라서 IndexedDB를 쓸 수 없습니다. 그래서 **Unity의 PlayerPrefs 저장은 다시 실행하면 사라집니다** (localStorage를 쓰는 게임은 유지됨). 멀티스레드(SharedArrayBuffer) 빌드는 실행되지 않습니다.

### 웹 주소 게임

- Windows 앱은 사이트가 "다른 사이트 안에 넣기"를 막아 두어도(X-Frame-Options) 플레이어 안에서 엽니다.
- Android·브라우저에서 막힌 사이트는 플레이어의 **브라우저로 열기** 버튼을 쓰세요.

## 구조

```
src/main.js      화면(홈/검색/내 게임/컬렉션/랭킹/나/게임 페이지), 플레이어, 게임 추가, 플레이어, 룰렛, 업로드, 백업
src/features.js  추천, 비슷한 게임, 컬렉션, 통계
src/ui.js        아이콘, 토스트, 시트, 효과음, 진동, 폭죽, 테마
src/icons.js     Material Symbols Rounded 아이콘 (scripts/gen-icons.mjs로 생성)
src/catalog.js   게임 목록 로드·검색·추천·새 게임 갱신
src/cloud.js     로그인, 리더보드, 커뮤니티 (Firebase / 로컬 모드)
src/runner.js    업로드 게임 패키지(.html/.zip/폴더) + 가상 파일 시스템 실행기
src/native.js    Android 네이티브(몰입 모드·회전·화면 켜짐) / Windows(preload) 연결
src/store.js     IndexedDB (기록, 즐겨찾기, 오프라인 게임 파일)
src/style.css    디자인 + 부드러운 애니메이션
electron/        Windows 앱 (main.cjs: GPU 설정·로컬 서버, preload.cjs)
android/         Android 앱 (Capacitor) + GamePlugin.java(몰입 모드·회전), GameChromeClient.java(게임 안 전체 화면)
scripts/fetch-catalog.mjs  게임 목록 생성
scripts/gen-icons.mjs      아이콘 모음 생성 (node scripts/gen-icons.mjs)
public/icon.svg            로고 원본
```

## 사용한 리소스

- 아이콘: [Material Symbols](https://fonts.google.com/icons) Rounded — Apache License 2.0
- 폰트: [Outfit](https://fonts.google.com/specimen/Outfit) — SIL Open Font License 1.1, [Pretendard](https://github.com/orioncactus/pretendard) — SIL OFL 1.1
