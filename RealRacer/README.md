# Real Racer — 언리얼 엔진 5 사실적 레이싱 게임

에셋 파일(.uasset/.umap)이 **하나도 없는** 순수 C++ 프로젝트입니다. 실행하면 서킷·하늘·태양·자동차 6대가 코드로 생성됩니다.

## 게임 내용
- 약 3 km 서킷, 3랩 레이스, AI 상대 5명 (플레이어는 맨 뒤 그리드에서 출발)
- 3-2-1 카운트다운, 순위, 랩타임/베스트랩, 결승 화면, 재시작
- 엔진 사운드·타이어 스키드음 실시간 합성 (사운드 파일 없음)
- Lumen GI, 가상 섀도우 맵, 물리 기반 하늘(SkyAtmosphere), 모션 블러

## 물리 (현실성의 핵심)
| 요소 | 구현 |
|---|---|
| 타이어 | Pacejka Magic Formula(종·횡), 마찰 타원(복합 슬립), 바퀴 회전 적분 |
| 서스펜션 | 바퀴별 레이캐스트 스프링/댐퍼(압축·반발 분리), 앤티롤바, 범프스톱 |
| 엔진 | 토크 커브(최대 520 Nm @5000rpm), 레드라인 7600, 리미터, 엔진 브레이크, 출발 클러치 슬립 |
| 변속기 | 6단 자동, 변속 시 토크 차단 0.18초, 후진 |
| 구동 | 후륜구동(RWD) |
| 공기역학 | 공기저항(CdA 0.68), 다운포스 |
| 보조장치 | ABS, 트랙션 컨트롤(T 키로 끄기) |
| 노면 | 아스팔트 그립 100%, 자갈/잔디 60% + 저항 |

검증 결과(60fps): 0→100 km/h 5.7초, 최고속도 276 km/h, 30/60/120fps 모두 안정.

## 조작
| 동작 | PC | 모바일 |
|---|---|---|
| 가속 | W / ↑ | GAS 버튼 (오른쪽) |
| 브레이크·후진 | S / ↓ (정지 상태에서 계속 누르면 후진) | BRAKE 버튼 |
| 조향 | A·D / ←·→ | `<` `>` 버튼 (왼쪽) |
| 핸드브레이크 | Space | E-BRAKE 버튼 |
| 카메라 전환 | C | CAM |
| 트랙 복귀 | R | RESET |
| 재시작(결승 후) | Enter | RESTART |
| 종료 | Esc | 뒤로가기 |

게임패드(트리거·스틱)도 지원합니다. 모바일 버튼은 멀티터치라서 가속과 조향을 동시에 누를 수 있습니다.

## 빌드 방법

### 공통 준비 (Windows PC)
1. Epic Games Launcher에서 **Unreal Engine 5.6** 설치. 다른 5.x 버전이면 `RealRacer.uproject` 우클릭 → *Switch Unreal Engine version*
2. **Visual Studio 2022** 설치, 워크로드 "C++를 사용한 게임 개발" 선택
3. `RealRacer.uproject` 더블클릭 → 모듈 빌드 묻는 창에서 **Yes**. 에디터가 뜨면 ▶ Play로 바로 테스트할 수 있습니다

### EXE (Windows)
```
Build_Windows_EXE.bat "C:\Program Files\Epic Games\UE_5.6"
```
결과물: `Dist\Windows\Windows\RealRacer.exe` (폴더째로 배포)

### APK (Android)
1. Android Studio 설치 후, UE 문서 "Setting Up Android SDK and NDK"대로 `Engine\Extras\Android\SetupAndroid.bat` 실행
2. 에디터 → Project Settings → Platforms → Android에서 **Accept SDK License** 한 번 클릭
3. 실행:
```
Build_Android_APK.bat "C:\Program Files\Epic Games\UE_5.6"
```
결과물: `Dist\Android\Android_ASTC\RealRacer-Android-Shipping-arm64.apk`
(Play 스토어 배포용은 Project Settings → Android → Distribution Signing에 키스토어를 등록하세요.)

## 파일 구조
```
Source/RealRacer/
  RacingCar.*            차량 물리 + 입력 + AI 운전
  RaceTrack.*            서킷/연석/방호벽/나무/관중석 절차 생성
  RacingGameMode.*       레이스 규칙, 하늘/조명, 차량 스폰
  RacingHUD.*            계기판, 순위, 모바일 터치 버튼
  EngineSound.*          V8 엔진 사운드 합성
  RacingPlayerController.*
Config/                  렌더링(Lumen), 물리 서브스텝, Android 설정
```

## 튜닝
`RacingCar.h`의 `Car|...` 값(질량, 스프링, 타이어 계수, 기어비 등)만 바꾸면 차 성격이 바뀝니다. 예를 들어:
- `TireGrip` 1.15 → 1.4: 레이싱 슬릭 타이어처럼 접지력 증가
- `bTCS` false: 기본값에서 트랙션 컨트롤 끄기 → 드리프트하기 쉬워짐
- `NumAICars` (RacingGameMode.h): AI 수 (최대 7)
