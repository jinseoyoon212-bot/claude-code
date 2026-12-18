# Harry Potter 팬클럽 대시보드 — Cloudflare Pages 버전

화이트보드 대시보드 + 일정/규칙/배역 편집 + 캐릭터 로그인 채팅 + HPFT 시험이 **전부 Cloudflare 안에서** 돌아가요.
(Pages 정적 파일 + Pages Functions(API) + D1(데이터베이스))

```
hp-fanclub-cloudflare/
├─ public/index.html            화면 (프런트엔드)
├─ functions/api/[[path]].js    서버 API (로그인, 채팅, 편집, 시험 채점)
├─ schema.sql                   D1 테이블 + 샘플 일정/규칙
└─ wrangler.toml.example        (명령어 배포용 설정 예시)
```

## 배포 — 대시보드만으로 (명령어 없음)

드래그앤드롭 업로드는 서버 API(Functions)를 지원하지 않아요. **GitHub 연결 방식**으로 하세요.
(`wrangler.toml` 파일이 없어야 대시보드 설정이 적용돼요. 그래서 `wrangler.toml.example`로 이름을 바꿔 뒀어요.)

1. **데이터베이스 만들기** — dash.cloudflare.com → 왼쪽 *Storage & Databases* → *D1 SQL Database* → *Create Database* → 이름 `hp-fanclub-db`.
2. **테이블 만들기** — 방금 만든 DB → *Console* 탭 → `schema.sql` 내용 전체를 붙여넣고 *Execute*.
   (오류가 나면 문장을 `;` 단위로 하나씩 나눠 실행하세요.)
3. **Pages 프로젝트 만들기** — *Workers & Pages* → *Create application* → *Pages* → *Connect to Git* → GitHub 연결 →
   저장소 `claude-code` 선택 → *Begin setup*:
   - Project name: `hp-fanclub`
   - Production branch: `claude/friendly-clarke-6z22kz` (main에 합쳤다면 `main`)
   - Framework preset: *None* / Build command: 비워 둠
   - Build output directory: `public`
   - Root directory (Advanced): `hp-fanclub-cloudflare`
   - *Save and Deploy*
4. **DB 연결** — 프로젝트 → *Settings* → *Bindings* → *Add* → *D1 database* → Variable name `DB`, 데이터베이스 `hp-fanclub-db` → Save.
5. **관리자 비밀번호** — *Settings* → *Variables and Secrets* → *Add* → Type *Secret*, 이름 `ADMIN_PASSWORD`, 값은 길고 어려운 비밀번호 → Save.
6. **다시 배포** — *Deployments* → 맨 위 배포의 `⋯` → *Retry deployment*. (4·5번 설정은 새 배포부터 적용돼요.)
7. `https://hp-fanclub.pages.dev/api/board` 를 열어 JSON이 보이면 성공이에요.

이후에는 브랜치에 코드가 푸시될 때마다 자동으로 다시 배포돼요. 데이터(채팅, 배역, 비밀번호)는 D1에 있어서 그대로 남아요.

### (참고) 명령어로 배포하고 싶을 때
`wrangler.toml.example`을 `wrangler.toml`로 바꾸고 `database_id`를 채운 뒤:
```bash
npx wrangler login
npx wrangler d1 create hp-fanclub-db
npx wrangler d1 execute hp-fanclub-db --remote --file=schema.sql
npx wrangler pages project create hp-fanclub --production-branch main
npx wrangler pages secret put ADMIN_PASSWORD --project-name hp-fanclub
npx wrangler pages deploy public --project-name hp-fanclub --branch main
```

## 처음 사용하는 순서

1. 사이트 맨 위 **Admin login** → 5번에서 정한 관리자 비밀번호 입력.
2. **Edit board** → *Who's who* 에서 각 캐릭터에 멤버 본명을 지정 (예: Harry Potter → 김철수).
3. 멤버에게 주소를 알려 주기. 멤버는 **Chat room** 탭에서 캐릭터 선택 → 본명 → 비밀번호(처음엔 새로 정하기).
4. **일정, 규칙, 배역 지정, 비밀번호 초기화는 모두 관리자만** 할 수 있어요. 멤버는 채팅과 시험만 쓸 수 있어요.

비밀번호를 잊은 멤버: 관리자가 Who's who → *Change member* → **Reset password**.

## 누가 무엇을 할 수 있나

| 기능 | 로그인 안 함 | 멤버 | 관리자 |
|---|---|---|---|
| 보드 보기, HPFT 시험 | O | O | O |
| 일정/규칙 편집 | X | X | O |
| 채팅 읽기/쓰기 | X | O | X (멤버로 따로 로그인) |
| 배역 지정, 비밀번호 초기화 | X | X | O |

## 채팅 기능 (텔레그램 스타일)

- **사진·파일 보내기:** 클립 버튼, 이미지 붙여넣기(Ctrl+V), 파일 끌어다 놓기 모두 가능해요.
  사진은 자동으로 줄여서(가로 최대 1280px) 올리고, 그 밖의 파일은 **1.2MB까지** 보낼 수 있어요.
  이미지를 누르면 크게 보이고, 일반 파일은 눌러서 내려받아요. 올라가는 동안 진행률이 보여요.
- **보내기 애니메이션:** 보내는 순간 말풍선이 입력창에서 날아와 올라가고, 이전 메시지들이 위로 밀려 올라가요.
  상대 메시지는 옆에서 부드럽게 나타나요. 보내는 중에는 시계, 보내지면 ✓ 표시가 떠요.
- **답장, 이모지 반응(6종), 내 메시지 삭제, 이모지 입력 패널:** 메시지를 한 번 누르면 메뉴가 나와요.
- 날짜 구분선, 연속 메시지 묶기, 스크롤을 올려 둔 동안 새 메시지가 오면 `↓` 버튼에 개수 표시.
- 데스크톱은 Enter로 전송, Shift+Enter로 줄바꿈. 터치 기기는 Enter가 줄바꿈이고 보내기 버튼으로 전송해요.
- 사진·파일은 D1 데이터베이스에 저장해요(별도 서비스 불필요). 사진·파일도 지우지 않고 보관하다가, 파일 저장 공간이 약 280MB(무료 DB 500MB의 안전선)에 닿으면 새 업로드만 멈춰요(글 메시지는 계속 가능).
- **이미 배포한 DB는 자동으로 업그레이드돼요.** 새 코드가 처음 실행될 때 필요한 테이블/칸을 스스로 추가하므로
  콘솔에서 SQL을 따로 실행할 필요가 없어요.

## 1:1 메시지(DM)와 음성·영상 통화
- 채팅 맨 위 칩에서 **멤버를 고르면** 둘만 보는 비공개 대화가 열려요(사진·파일·답장·리액션 모두 가능). 새 DM이 오면 그 멤버 칩에 빨간 점이 떠요. 어드민 화면에서도 DM 내용은 볼 수 없어요.
- DM 화면에서 **🎤 Voice call / 🎥 Video call**을 누르면 상대 화면에 벨소리와 함께 수락/거절 창이 떠요. 알림을 켜 둔 상대에게는 사이트가 닫혀 있어도 푸시로 "전화 왔어요"가 가요.
- 통화는 1:1이고, 영상·음성 자체는 두 사람 기기끼리 직접 오가요(서버를 거치지 않음, 추가 비용 없음).
- **연결이 안 되는 네트워크**(회사·일부 통신사 망)가 약 10~20% 있어요. 이때는 중계(TURN) 서버가 필요해요. 설정하려면(선택):
  1. Cloudflare 대시보드 → **Calls**(또는 Realtime) → **TURN** → *Create TURN key* 로 키를 만들어요.
  2. Pages 프로젝트 → Settings → Variables and Secrets 에 `CF_TURN_KEY_ID`(키 ID)와 `CF_TURN_API_TOKEN`(토큰, Secret)을 추가하고 다시 배포해요.
  - 다른 TURN 서비스를 쓰려면 `TURN_URLS`(쉼표로 구분), `TURN_USER`, `TURN_PASS`를 넣으면 돼요.

## 기기 알림 (푸시)
- 보드 위쪽 **🔔 Notifications** 버튼을 누르고 "허용"하면, 사이트를 닫아 둬도 **공지 · 새 모임 · 새 채팅 메시지**가 기기에 알림으로 와요. (채팅 알림은 채팅방에 로그인한 기기만, 내가 보낸 메시지는 제외)
- 설정은 따로 필요 없어요. 알림용 키는 처음 쓸 때 자동으로 만들어져 DB에 저장돼요.
- **아이폰**: iOS 16.4 이상에서 Safari 공유 버튼 → *홈 화면에 추가* 한 뒤, 홈 화면 아이콘으로 열어서 버튼을 눌러야 해요.
- 한 번에 최대 40대에게 보내고(무료 플랜 한도 보호), 등록 기기는 최대 500대예요.

## 알아 둘 점

- **사이트 주소를 아는 누구나 보드를 볼 수 있어요.** Who's who 에 멤버 본명이 보이므로, 외부 공개가 싫으면
  Cloudflare Zero Trust → Access 로 이 사이트를 멤버 이메일만 들어오게 막으세요 (50명까지 무료).
- 비밀번호는 서버에서 PBKDF2(소금 포함)로 저장하고, 로그인 5회 실패 시 10분간 잠겨요.
- HPFT 정답은 서버에만 있고 채점도 서버에서 해요. 불합격하면 정답은 알려 주지 않고, 틀린 문제 번호만 보여 줘요.
- 채팅은 2.5초마다 새 글을 확인해요(실시간 연결 아님). 메시지는 **지우지 않고 전부 영구 보관**해요. 처음엔 최근 150개를 보여주고, 위쪽 **Load older messages** 버튼으로 100개씩 과거 대화를 불러와요.
- 무료 요금제는 Functions 요청이 하루 10만 건이에요. 채팅 탭을 켜 둔 사람 1명이 1시간에 약 1,800건을 써요.
  멤버 수십 명이 하루 종일 켜 두면 부족할 수 있어요. 그때는 Workers 유료($5/월)로 올리면 돼요.

## 내 컴퓨터에서 테스트

```bash
echo 'ADMIN_PASSWORD=test1234' > .dev.vars
npx wrangler d1 execute hp-fanclub-db --local --file=schema.sql
npx wrangler pages dev public        # http://localhost:8788
```
