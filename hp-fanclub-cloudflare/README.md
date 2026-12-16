# Harry Potter 팬클럽 대시보드 — Cloudflare Pages 버전

화이트보드 대시보드 + 일정/규칙/배역 편집 + 캐릭터 로그인 채팅 + HPFT 시험이 **전부 Cloudflare 안에서** 돌아가요.
(Pages 정적 파일 + Pages Functions(API) + D1(데이터베이스))

```
hp-fanclub-cloudflare/
├─ public/index.html            화면 (프런트엔드)
├─ functions/api/[[path]].js    서버 API (로그인, 채팅, 편집, 시험 채점)
├─ schema.sql                   D1 테이블 + 샘플 일정/규칙
└─ wrangler.toml                Cloudflare 설정
```

## 배포 (처음 한 번, 약 10분)

필요한 것: Cloudflare 계정(무료), Node.js 18 이상.

```bash
cd hp-fanclub-cloudflare

# 1) Cloudflare 로그인
npx wrangler login

# 2) 데이터베이스 만들기 → 출력된 database_id 를 wrangler.toml 의 database_id 에 붙여넣기
npx wrangler d1 create hp-fanclub-db

# 3) 테이블과 샘플 데이터 넣기
npx wrangler d1 execute hp-fanclub-db --remote --file=schema.sql

# 4) Pages 프로젝트 만들기
npx wrangler pages project create hp-fanclub --production-branch main

# 5) 관리자 비밀번호 저장 (물어보면 입력. 길고 어려운 것으로!)
npx wrangler pages secret put ADMIN_PASSWORD --project-name hp-fanclub

# 6) 배포
npx wrangler pages deploy public --project-name hp-fanclub --branch main
```

끝나면 `https://hp-fanclub.pages.dev` 주소가 나와요.
코드를 고친 뒤에는 **6번만** 다시 실행하면 돼요. 데이터(채팅, 배역, 비밀번호)는 D1에 있어서 그대로 남아요.

> 6번 후에 DB 연결 오류(`D1 ... "DB" is missing`)가 나오면: 대시보드 → Workers & Pages → hp-fanclub →
> Settings → Bindings → **D1 database** 에서 변수명 `DB`, 데이터베이스 `hp-fanclub-db` 를 추가하고 다시 배포하세요.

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
