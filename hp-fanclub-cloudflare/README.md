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
4. 일정/규칙은 로그인한 멤버 누구나 편집, **배역 지정과 비밀번호 초기화는 관리자만** 가능해요.

비밀번호를 잊은 멤버: 관리자가 Who's who → *Change member* → **Reset password**.

## 누가 무엇을 할 수 있나

| 기능 | 로그인 안 함 | 멤버 | 관리자 |
|---|---|---|---|
| 보드 보기, HPFT 시험 | O | O | O |
| 일정/규칙 편집 | X | O | O |
| 채팅 읽기/쓰기 | X | O | X (멤버로 따로 로그인) |
| 배역 지정, 비밀번호 초기화 | X | X | O |

## 알아 둘 점

- **사이트 주소를 아는 누구나 보드를 볼 수 있어요.** Who's who 에 멤버 본명이 보이므로, 외부 공개가 싫으면
  Cloudflare Zero Trust → Access 로 이 사이트를 멤버 이메일만 들어오게 막으세요 (50명까지 무료).
- 비밀번호는 서버에서 PBKDF2(소금 포함)로 저장하고, 로그인 5회 실패 시 10분간 잠겨요.
- HPFT 정답은 서버에만 있고 채점도 서버에서 해요. 불합격하면 정답은 알려 주지 않고, 틀린 문제 번호만 보여 줘요.
- 채팅은 3초마다 새 글을 확인해요(실시간 연결 아님). 채팅은 최근 2,000개만 보관해요.
- 무료 요금제는 Functions 요청이 하루 10만 건이에요. 채팅 탭을 켜 둔 사람 1명이 1시간에 약 1,500건을 써요.
  멤버 수십 명이 하루 종일 켜 두면 부족할 수 있어요. 그때는 Workers 유료($5/월)로 올리면 돼요.

## 내 컴퓨터에서 테스트

```bash
echo 'ADMIN_PASSWORD=test1234' > .dev.vars
npx wrangler d1 execute hp-fanclub-db --local --file=schema.sql
npx wrangler pages dev public        # http://localhost:8788
```
