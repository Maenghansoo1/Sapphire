# 블록체인 디지털 배지 (업적) — 구현 기준

작성: 2026-11-09. 상태 (2026-12-17): **서버·컨트랙트·로컬 리허설까지 구현됨(TODO_3, 기본 꺼짐).** 테스트넷 실제 배포·E2E(TODO_3 D2)와 앱 업적 화면(Android `TODO_4/A1`, iOS `TODO_4/I4`)은 남았다. 작업 계획은 [`docs/TODO/TODO_3/`](../TODO/TODO_3/00-README.md), 남은 앱 작업은 [`docs/TODO/TODO_4/`](../TODO/TODO_4/00-README.md). 신규 기능 6~7개 중 하나. AI 기능은 [AI_FEATURES.md](AI_FEATURES.md).
§11 결정은 2026-11-23 에 모두 확정됐다.

## 1. 목표와 범위

- 앱에 **업적** 화면을 만들고, 조건을 달성하면 **서버가 판정**해 **블록체인에 디지털 배지를 발급**한다.
- 판정·발급·검증은 전부 서버사이드다. 앱은 목록/진행도를 보여 주고 "블록체인에서 확인" 링크를 연다. 사용자에게 **지갑·코인·가스비를 요구하지 않는다**.
- 배지는 **양도 불가(Soulbound)** 이고 금전적 가치가 없다. 판매·거래·교환 기능은 만들지 않는다.
- 범위 밖(1차): 사용자 본인 지갑으로 내보내기, 마켓/전송, 메인넷 운영, 알림 푸시(앱 안 알림만).

## 2. 블록체인의 역할과 한계

| 제공하는 것 | 보증하지 않는 것 |
|---|---|
| 서버가 발급한 기록의 공개 확인·변조 탐지 | 서버의 업적 판정 정확성·탈중앙 판정 |
| 토큰·이벤트를 탐색기에서 확인하는 수단 | 영구 보관·서비스 종료 이후 접근·테스트넷 존속 |
| 양도 불가 업적 시연 | 금전적 가치·판매·거래 기능 |

판정·발급 주체는 서버다. 테스트넷은 중단·초기화될 수 있다. 구현에서 변경: 초안의 영속 증명 표현을 보장으로 읽지 않도록 한계를 명시했다.

## 3. 체인 선택

| 안 | 내용 | 장점 | 단점 |
|---|---|---|---|
| **A. 퍼블릭 EVM 테스트넷** (Base Sepolia / Polygon Amoy 등) | ERC-721 SBT 컨트랙트를 테스트넷에 배포 | 무료, 탐색기 공개 검증, 구현 자료 풍부, web3j 사용 | 테스트넷은 초기화·중단 가능(영속성 보장 없음) |
| B. 퍼블릭 EVM L2 메인넷 | 같은 컨트랙트를 메인넷에 | 영속적, 건당 비용 소액 | 지갑 자금 관리·법적/스토어 검토 필요 |
| C. 사설/허가형 체인 (Besu 등) | 자체 노드 운영 | 비용·프라이버시 통제 | 운영 부담 큼, "공개 검증" 가치 약함 |
| D. 해시 체인 + 앵커링 | 서버 DB 의 append-only 해시 체인, 주기적으로 머클 루트만 퍼블릭 체인에 기록 | 건수와 무관하게 비용 거의 0, 개인정보 노출 최소 | "디지털 배지(토큰)" 느낌 약함, 사용자별 소유 증명 불가 |

**권장: A 로 시작, 컨트랙트·서버 코드는 체인 ID/RPC 만 바꾸면 B 로 옮길 수 있게 설계.** D 는 폴백/보강안(§12). 결정 1 에서 확정.

## 4. 아키텍처 (구현)

```
SubmissionRecordedEvent AFTER_COMMIT → badgeExecutor → BadgeEvaluationService
예약 BadgeSweepJob → BadgeSweepService ────────────────┘
  → BadgeAwardService → user_badges + (chain ON일 때) badge_mint_jobs
badgeMintScheduler 단일 스레드 → OFFCHAIN 스위퍼 → SENT 확인 → PENDING 민팅 → ChainBurnWorker
  → RPC(트랜잭션 밖) → BadgeMintRecorder(CAS 트랜잭션) → CONFIRMED
```

DB가 달성과 표시의 정본이며 체인은 발급 기록이다. 수여 UNIQUE(user_id,badge_code), 잡 UNIQUE(user_badge_id), 온체인 주소/코드 중복 방지가 멱등성을 제공한다. 수여 알림은 확정 전에도 발생할 수 있다. 실제 이벤트는 BadgeAwardedEvent, 알림 type은 badge다.

체인 OFF 기본은 ISSUED_OFFCHAIN, ON 수여는 EARNED/PENDING이다. hawe.badge.enabled/dry-run은 예약 판정 설정이며 제출 이벤트 수여를 끄지 않는다. 구현에서 변경: 초안 이벤트/서비스 이름과 배지 PENDING 상태를 실제 이름으로 정정했다.

## 5. 컨트랙트 (구현)

ERC-721 Enumerable + ERC-5192, OpenZeppelin 기반이다. mint(address to,string badgeCode), burn(uint256), tokenIdOf(address,string), tokensOfOwner(address), has(address,string), locked(uint256), badgeCodeOf, issuedAtOf, tokenURI를 제공한다. seq 인자는 없다. 주소/코드당 살아 있는 토큰은 하나이며 burn 후 새 번호로 재발급 가능하다. locked는 true, 전송·승인은 Soulbound로 revert한다.

DEFAULT_ADMIN_ROLE은 별도 admin에게만, MINTER_ROLE은 admin이 발급 키에 명시적으로 부여한다. deployer는 admin으로 지정된 경우 외 자동 권한이 없고 admin도 mint/burn하려면 MINTER가 필요하다. 커스텀 에러는 AlreadyIssued(address,string), Soulbound(), InvalidBadgeCode(), ZeroAddress(); 권한/없는 토큰은 OpenZeppelin 에러다.

이벤트는 BadgeIssued(to,tokenId,badgeCode,issuedAt), Locked, BadgeBurned(tokenId), BaseURIChanged. tokenURI는 baseURI + CODE + ".json", 종류별 공개 JSON/SVG에 개인정보를 넣지 않는다. Hardhat 도구·ABI·배포/history는 [chain/README.md](../../chain/README.md) 참조. 배포 주소는 환경별 배포 기록에만 적고 이 문서에는 기입하지 않는다.

구현에서 변경: seq 제거, 조회/열거·역할 분리·실제 에러를 반영했다. 배포 기록은 생성되는 환경별 파일이며 키를 커밋하지 않는다.

## 6. 프라이버시와 탈퇴

주소는 안전한 무작위 키쌍에서 얻어 주소만 저장하며 개인키를 보관하지 않는다. HD 시드/파생 인덱스는 없다. 사용자↔주소 연결은 user_chain_accounts에만 있으며 API는 사용자 주소를 반환하지 않는다. 탐색기 링크를 열면 공개 소유 주소는 보이고 같은 주소의 배지는 연결할 수 있다.

온체인 항목은 주소·배지 코드·발급 시각·토큰 번호와 이벤트다. 이름·닉네임·이메일·그룹/미션/제출 ID·사진·글은 기록하지 않는다. 사용자 매핑 DB/백업은 개인정보와 같은 수준으로 보호한다.

탈퇴: 사용자 행을 첫 일반 읽기 전에 FOR UPDATE로 잠근다 → 기존 데이터 정리 → 주소가 있으면 chain OFF 여부와 무관하게 chain_burn_jobs 생성 → 발급 잡·배지·매핑·사용자를 같은 트랜잭션에서 삭제한다. FK 잠금이 신규 주소 INSERT를 막으며 스냅숏 이후 행/1020 문제를 피한다. 탈퇴 요청은 RPC를 호출하지 않는다.

소각은 기본 10분 뒤 현재 토큰 전부를 MINTER로 처리한다. 이후 빈 열거 2회를 10분 간격으로 확인해 DONE; 토큰이 있으면 소각 후 empty_checks=0, 1분 뒤 재열거한다. 늦은 민팅 대비는 이 유한한 확인 창 안에서만 가능하다. 과거 이벤트는 남는다. 연결 삭제 후 서비스 매핑에 의한 식별은 제거되지만 외부 정보와 결합한 재식별까지 불가능하다고 보장하지 않는다.

구현에서 변경: 요청 내 선소각 대신 주소만 가진 outbox/선잠금/지연 확인으로 외부 장애와 탈퇴를 분리했다. [개인정보 고지 초안](BADGE_PRIVACY_NOTICE_DRAFT.md)은 팀/법무 확정이 필요하다.

## 7. 업적 정의와 판정

업적 종류(`badge_type`)는 **코드/설정 파일 카탈로그**로 관리한다(DB ENUM 사용 안 함 — 틀과 같은 이유로 추가 시 마이그레이션 불필요). 카탈로그 항목: `code`, 한국어 이름·설명, 조건 파라미터, 등급(`COMMON/RARE/EPIC`), 이미지 키, 반복 가능 여부(기본: 사용자당 1회).

초안 목록 (모두 **서버 DB 의 기존 데이터만으로 판정**; 출처 컬럼 참고):

| 코드 | 조건 | 판정 근거 | 시점 |
|---|---|---|---|
| `FIRST_SUBMISSION` | 첫 제출 | `submissions` | 제출 직후 |
| `SUBMISSIONS_10/50/100` | 누적 제출 N회 | `submissions` | 제출 직후 |
| `STREAK_7/30` | 연속 N일 제출 | 제때 제출한 날 집합 (하루 여러 미션이면 "하루에 1개라도", **지각 제출은 제외** — 결정 3) | 매일 스케줄러 |
| `PERFECT_MONTH` | 한 달 모든 미션 제출 | 닫힌 미션 전체 대비 제출 | 월 확정 후 |
| `EARLY_BIRD_10` | 마감 전·발행 후 1시간 내 제출 10회 | `is_late`, `published_at` | 제출 직후 |
| `PHOTO_PERFECT_5` | 찰떡 배지 5회 | `submission_ai_reviews` (B10, 점수는 비노출 유지: 개수만 사용) | 예약 판정 |
| `CROWD_FAVORITE` | 한 글이 반응+댓글 20개 이상 | `reactions`, `comments` | 일 1회 |
| `GROUP_100_DAYS`, `GROUP_1_YEAR` | 그룹 결성·COUPLE 시작일 기념 | `groups.created_at`/`start_date` | 매일 |
| `ALL_TEMPLATES` | 서로 다른 틀 6종 모두 제출 | `missions.template` | 제출 직후 |

- **멱등**: `UNIQUE (user_id, badge_code)`. 같은 이벤트가 두 번 와도 한 번만 발급(`INSERT IGNORE`, B10 리뷰와 같은 방식).
- **도장 기준과 일치**: 도장은 제출 존재 여부와 지각 여부(`is_late`)로 계산하므로 스트릭도 "제때 낸 날"(지각 제외)만 센다(결정 3 확정).
- **어뷰징 방지**: 업적 판정에서 "혼자 있는 그룹" 제출은 제외(그룹 멤버 ≥ 2 일 때 센다 — 결정 4). 서버 데이터만 쓰므로 클라이언트가 보낸 값은 신뢰하지 않는다. 그룹을 나가거나 지워도 이미 받은 배지는 유지.
- **과거 데이터 소급**: 기능 출시 시 기존 기록을 한 번 스캔해 소급 발급(관리 잡, 한 번에 대량 민팅하지 않고 큐로 천천히). 소급 여부는 결정 5.
- 진행도(`progress/target`)는 앱 표시용으로 서버가 계산해 내려준다(예: 연속 5/7일).

## 8. 데이터 모델 (V5~V10 구현)

정확한 타입·NULL·키는 [BACKEND_DB.md](../BACKEND/BACKEND_DB.md)의 배지 테이블 절과 마이그레이션이 기준이다.

| 테이블 | 실제 컬럼·상태 요약 |
|---|---|
| user_badges | id,user_id,badge_code,status,earned_at,token_id,tx_hash,chain_id,confirmed_at,created_at,contract_address. EARNED/MINTING/CONFIRMED/FAILED/ISSUED_OFFCHAIN; UNIQUE(user_id,badge_code) |
| users | featured_badge_code NULL 가능 |
| user_chain_accounts | user_id PK/FK, address UNIQUE, created_at; 키/시드 없음 |
| badge_mint_jobs | id,user_badge_id UNIQUE/FK,status,attempts,next_attempt_at,last_error,tx_hash,sent_at,created_at,updated_at,dead_retries. PENDING/SENT/DONE/DEAD |
| chain_burn_jobs | id,address,status,attempts,empty_checks,next_attempt_at,last_error,created_at,updated_at. PENDING/DONE/DEAD; 사용자 식별 컬럼·FK·해시 없음 |

V5 배지, V7 주소, V8 발급 outbox, V9 배포/DEAD 재시도, V10 소각 outbox를 추가 적용한다. FK CASCADE 없음; 삭제 순서는 §6. 그룹 삭제는 사용자 배지를 삭제하지 않는다. 구현에서 변경: V1 직접 변경 제안을 추가 마이그레이션 방식으로 교체했다.

## 9. 발급·소각 워커 (구현)

- badgeMintScheduler 단일 badge-mint- 스레드, processOnce synchronized, NOT_SUPPORTED. CAS 기록만 짧은 트랜잭션이며 SKIP LOCKED를 쓰지 않는다. 단일 애플리케이션/발급 키 워커 가정이다.
- 틱: enabled 확인 → RATE_LIMITED 대기 확인 → 잔액 캐시 갱신 → 최근 CONFIRMED 배포 비교 → 오프체인 스위퍼 → SENT 확인 → 필요시 DEAD revival → PENDING 순차 민팅 → 소각. 일반 mint Transient는 남은 민팅만 중단하고 소각은 진행, RATE_LIMITED는 전체 틱/스위퍼를 60초 정지한다.
- tokenIdOf 선확인 → sendMint → SENT/hash 저장 → 짧은 영수증 대기. 정상 확정 수 충족 뒤 CONFIRMED, 기록된 contract_address 저장. 재시작 SENT는 먼저 영수증 확인이다.
- 영수증이 없고 sent_at이 10분 이상이면 tokenIdOf: 있으면 기존 hash로 확정; 없으면 잡 SENT→PENDING/attempts+1/hash·sent_at NULL과 배지 MINTING→EARNED를 원자적으로 수행한다. maxAttempts 도달은 DEAD/FAILED. Transient 조회는 그대로 둔다.
- 재전송은 새 pending nonce이며 같은 nonce 수수료 교체가 아니다. 원 tx가 늦게 확정되면 새 tx의 REVERTED와 tokenIdOf로 수렴하지만 앞 nonce가 mempool에서 막히면 새 tx도 기다린다.
- 백오프 30s,2m,10m,1h; maxAttempts=8. RATE_LIMITED 자체로 attempts를 늘리지 않으며 가능한 전송 hash가 있으면 SENT를 보존한다.
- 잔액 5분 주기, 1e15 wei 미만 중단/2e15 이상 재개. INSUFFICIENT_FUNDS는 즉시 paused 및 다음 틱 강제 확인. paused에서도 SENT 확인/빈 소각 확인은 진행한다.
- dead-retry-after 기본 미설정(off). 설정하면 오래된 DEAD 중 dead_retries=0만 한 번 PENDING/attempts=0/dead_retries=1 및 FAILED→EARNED로 되살린다.
- 최신 CONFIRMED의 chain_id/contract_address가 설정과 다르면 chainMismatch로 신규 민팅·정체 재전송·DEAD revival·소각을 막는다. 과거 NULL contract는 chain_id만 비교. reissue-mode=true는 이 보호를 우회할 뿐 기존 CONFIRMED 재발급을 자동 실행하지 않는다. reorg 보정 스윕도 없다.
- C1은 web3j crypto 6.1.0(ABI/서명) + Spring RestClient HTTP/1.1 JSON-RPC. Java 25 확인, blob/KZG 의존 제외. 사용자 요청에서 체인 호출하지 않는다.

구현에서 변경: 전용 스케줄러/CAS·복구·게이트를 실제 코드로 명시했고 FAILED 자동 무제한 재처리와 동일 nonce 교체 제안을 제거했다. 자세한 대응은 [런북](../INFRA/BADGE_CHAIN_RUNBOOK.md).

## 10. API / 앱

실제 경로·권한·필드는 [API_DESIGN.md](../BACKEND/API_DESIGN.md)의 디지털 배지 절이 기준이다. 본인 GET /api/me/badges, GET /api/badges/catalog, PUT /api/me/badges/featured, 공개 /badges/meta/{CODE}.json 및 /badges/img/{imageKey}.svg, 내부 backfill·chain-status가 구현됐다. POST /api/me/badges/{code}/retry와 단일 소각 관리 API는 미구현이다.

API는 ISSUED_OFFCHAIN/EARNED/MINTING을 RECORDING, CONFIRMED를 ON_CHAIN, FAILED를 FAILED로 정규화한다. CONFIRMED 링크만 기록된 contract_address(과거 NULL은 설정 폴백)로 생성하며 사용자 주소는 응답에 없다. 그룹 멤버는 대표 배지 1개만(code,name,tier,imageKey) 노출한다.

알림 설계명 BADGE_EARNED의 실제 구현은 BadgeAwardedEvent → type=badge, payload=코드, 응답 badgeCode다. 알림 includeBadge 기본 false. 푸시는 미구현. 구현에서 변경: 실제 알림 타입과 미구현 API를 구분했다.

A6 Android / A7 iOS 업적 화면은 TODO 파일이 남아 있고 현재 앱 소스에서 전용 업적 화면은 확인되지 않았다. 서버/컨트랙트 검증을 앱 버튼·스토어 검증 완료로 간주하지 않는다. 앱 변경은 이번 범위 밖이다.

## 11. 결정 (2026-11-23 확정)

| # | 질문 | 확정 |
|---|---|---|
| 1 | 체인/네트워크 | **Base Sepolia 테스트넷.** 메인넷은 별도 결정(§17) |
| 2 | 사용자별 주소 방식 | **무작위 주소 + 키 폐기.** 시드·HD 파생은 쓰지 않음, 주소는 API 에 비노출 |
| 3 | 스트릭 기준 | **하루 1개라도 제때 제출, 지각 제출은 제외** (제안은 지각 포함이었음) |
| 4 | 어뷰징: 멤버 1명 그룹 제외 기준 | 멤버 ≥ 2 인 그룹의 제출만 카운트 |
| 5 | 기존 사용자 소급 발급 | 소급한다(출시 시 1회 잡). 소급 배지에 `earned_at` 은 실제 달성일 |
| 6 | 메타데이터/이미지 호스팅 | 우리 서버 정적 경로(IPFS 제외). 영속성이 필요해지면 IPFS 고정 |
| 7 | 컨트랙트 툴체인 | **Hardhat** |
| 8 | 다른 멤버에게 내 배지 공개 | **멤버 프로필/목록에 대표 배지 1개 노출.** 사용자가 선택, 없으면 최고 등급(동점 시 최근) 자동. 전체 목록·진행도는 본인만. 상태·체인 정보는 비노출 |
| 9 | 반복 가능 배지(월간 개근 등) | 1차는 1회성만. 월별 배지는 이후 `(user, code, period)` 유니크로 확장 |
| 10 | 온체인 민팅 ON 시점 | 처음엔 `ISSUED_OFFCHAIN` 으로 업적 기능만 배포 → 체인 연동은 다음 배포 |
| 11 | web3j 와 Java 25 호환 | web3j crypto 6.1.0 + Spring RestClient로 Java 25 호환 확인. blob/KZG 제외 |

## 12. 폴백: 해시 체인 + 앵커링 (D안)

체인 연동이 막히거나 비용·운영 부담이 클 때: `user_badges` 에 `prev_hash`/`hash` 를 두어 발급 기록을 해시 체인으로 연결하고, 하루 1회 마지막 해시(또는 머클 루트)만 퍼블릭 체인에 기록한다. 변조 불가성은 유지되지만 사용자별 토큰은 없다. §7~§10 의 판정·API·앱은 그대로 쓴다 — 그래서 **판정 로직과 발급 매체(체인 클라이언트)를 분리**해 두는 것이 §4 설계의 핵심이다.

## 13. 위험·엣지 케이스

- **오발급**(판정 버그): `burn` + 재판정으로 정정. 소각 기록이 체인에 남음을 감수. 그래서 출시 초기엔 **발급 전 드라이런 로그**로 판정 결과만 점검.
- **키 유출**: 발급 키는 mint 권한만(소각도 가능하므로 owner 키와 분리·최소 권한), 시크릿 매니저·환경변수, `.env.example` 에는 이름만. 유출 시 `MINTER` 회수·교체 절차 문서화.
- **RPC 사업자 의존**(Alchemy/Infura 등): 키 과금·속도 제한 → 재시도/백오프, 두 번째 RPC 폴백은 2차.
- **테스트넷 초기화/폐쇄**: 배지 증명이 사라질 수 있다. 1차 목적(시연·학습)임을 명시하고, 메인넷 이전 경로를 컨트랙트 재배포 + 재발급 잡으로 열어 둔다.
- **동시성**: 같은 제출에서 여러 업적이 동시에 달성 — 업적마다 개별 잡, 단일 워커가 순차 처리.
- **시간대**: 스트릭·"하루" 는 기존 `mission_date` 기준(서버 시간대 일관).
- **규제/법적 검토**: 무가치·양도 불가·판매 없음으로 설계했지만 가상자산 관련 해석은 팀 책임으로 별도 검토.
- **서버 시간/재시작 중복 이벤트**: `UNIQUE` 와 온체인 멱등이 이중 방어.

## 14. 테스트·검증

D2 및 리뷰 재검증: 기본 Maven 561개, chain-it 3개 통과. 로컬 Hardhat에서 실제 제출/피드 → 업적 → 민팅·API 링크 → Soulbound revert → 탈퇴·소각까지 확인했다. 잘못된 RPC, 잔액 임계, SENT 워커 교체 모의도 통과했다.

실제 프로세스 강제 종료·테스트넷 배포·공개 HTTPS 이미지 표시·앱 버튼·성능 OFF/ON 비교는 미수행이다. D2 리뷰는 일반 로컬 테스트 DB 및 자기 픽스처 정리를 확인했다. 재현·근거는 [롤아웃 결과](../INFRA/BADGE_ROLLOUT.md). D3는 문서 대조만 수행하며 기존 테스트 통과를 신규 실행으로 주장하지 않는다.

## 15. 구현 상태

| 항목 | 상태 |
|---|---|
| A1~A5 서버 카탈로그·판정·수여·API·소급 | 구현됨, 로컬 검증 |
| A6 Android / A7 iOS 업적 화면 | 미완료; 앱 작업·기기 검증 필요 |
| B1/B2 컨트랙트·배포/교체 도구 | 구현됨, 로컬 검증; Base Sepolia 미배포 |
| C1~C4 RPC·주소·직렬 워커·복구/모니터 | 구현됨, Java 25·로컬 장애 테스트 |
| D1 탈퇴 연동 | 구현됨, 로컬 mint→withdraw→burn 확인 |
| D2 롤아웃·리허설 | 서버/로컬 완료, 테스트넷·앱·성능은 미수행 |
| D3 문서·고지·운영 절차 | 문서 정리; 고지/스토어 설명은 팀 확정 전 초안 |

TODO 파일명과 완료 표시는 사용자가 관리한다. 코드·컨트랙트 완료를 실제 배포 승인으로 해석하지 않는다.

## 16. 사용자가 직접 해야 하는 일 (코드 밖)

- RPC 제공자 계정/키 발급, 테스트넷 faucet 충전, 시크릿 매니저/환경변수에 발급 키 등록(사용자 시드 없음) (저장소 비커밋).
- 배지 이미지/이름 디자인(Figma 확정 전엔 임시 에셋).
- 개인정보 처리방침에 "배지 발급 기록이 공개 블록체인에 익명으로 남으며 탈퇴 시 소각·연결 정보 삭제" 취지 문구 확정.
- 스토어 심사 정책(블록체인 관련 표기) 사전 확인, 법적 검토 여부 결정.

## 17. 메인넷 이전 (후속 과제 — 현재 범위 밖)

1차 목표는 테스트넷에서 시연·검증하는 것이다(§1, §3). 아래는 **나중에 메인넷으로 올릴 때** 필요한 판단과 절차를 미리 정리한 것으로, 구현 계획이나 실행 승인이 아니다. 현재 배포 도구는 localhost/Base Sepolia만 지원한다. 메인넷에서는 기록 삭제가 어렵고 실제 비용이 발생하므로 별도 검토한다. 영구 보관을 약속하지 않는다.

### 17.1 이전을 시작하기 전 조건 (모두 충족)

- 테스트넷에서 D2 롤아웃 단계(오프체인 → 드라이런 → 소급 → 체인 연동 → 장애 주입)를 끝내고, 오발급 0건·`DEAD` 잡 0건 상태로 일정 기간(예: 4주) 안정 운영했다.
- 개인정보 처리방침(익명 주소가 공개 체인에 남고 탈퇴 시 소각·연결 삭제됨)이 **팀 확정**됐다. 공개 기록을 서비스가 지울 수 없으므로 문구 재검토가 필수다.
- 스토어 심사 정책과 법적 검토(무가치·양도 불가·판매 없음 유지)를 마쳤다.
- 월 수수료 예산과 지불 주체가 정해졌다.
- 메인넷으로 가야 하는 이유가 있다(실제 사용자에게 영속적인 증명이 필요하다 등). 시연·학습 목적이면 테스트넷으로 충분하다.

### 17.2 네트워크 선택

| 안 | 특징 |
|---|---|
| **EVM L2 메인넷**(Base, Optimism, Arbitrum, Polygon PoS 등) — 권장 | 건당 수수료가 작고 컨트랙트·서버 코드를 그대로 쓴다. 체인 ID·RPC·탐색기 URL 설정만 바꾼다 |
| 이더리움 L1 | 가장 오래 남을 가능성이 높지만 건당 수수료가 크고 변동이 심하다 |
| 해시 체인 + 앵커링(§12, D안) | 토큰 없이 머클 루트만 메인넷에 기록. 비용이 거의 0이라 "배지 토큰"이 꼭 필요하지 않다면 대안 |

수수료는 시점에 따라 크게 변하므로 이 문서에 금액을 적지 않는다. 이전 직전에 **테스트넷 가스 사용량 × 현재 가스 가격 × 예상 발급 건수**로 월 비용을 다시 계산한다.

### 17.3 코드·컨트랙트 변경

- 컨트랙트 로직은 그대로 쓴다(ERC-721 + ERC-5192). 서버는 `hawe.chain.chain-id`, `rpc-url`, `contract-address`, `explorer-base-url`, `metadata-base-url` 값만 바꾼다(§3 "설정만 바꾸면 이전" 설계 원칙).
- 배포 스크립트는 메인넷에서 **명시적 확인 플래그 없이는 실행되지 않게** 가드를 둔다(실수 배포 방지). 테스트넷용 스크립트 경로와 분리한다.
- **컨트랙트는 업그레이드할 수 없으므로 배포 전에 검토한다**: 정적 분석(Slither 등), 테스트 커버리지 확인, 가능하면 외부 리뷰/감사. OpenZeppelin 외 직접 짠 로직(중복 방지·양도 차단·소각 권한)을 중점 점검한다.
- 메타데이터·이미지: 테스트넷에서는 서버 정적 경로(§5, 결정 6)로 충분하지만, 메인넷에서는 **서버가 사라져도 토큰의 이미지가 깨지지 않게** IPFS 등 영속 저장소 고정을 검토한다. 이미 발급된 토큰의 `tokenURI` 규칙(`baseURI + 코드 + ".json"`)을 바꿔야 하면 `setBaseURI` 로 처리한다.

### 17.4 키·자금 관리 강화

- **소유자(owner) 키**는 일상 서버에 두지 않고 멀티시그(예: Safe) 또는 하드웨어 지갑으로 이전한다. 역할 부여/회수·`baseURI` 변경만 이 키로 한다.
- **발급(MINTER) 키**는 시크릿 매니저/KMS 에서만 로드하고, 잔액은 **소액만** 유지한다(유출 시 피해 한도). 잔액 임계 경고와 발급 일시 중단(C4)을 실제 운영 값으로 조정한다.
- 월 예산 상한을 설정해 초과 시 발급을 멈추고 알린다(판정·수여는 계속, 체인 기록만 대기).

### 17.5 이전 절차 (제안)

1. 메인넷에 컨트랙트 배포(B2 스크립트 + 확인 플래그), 소유자/발급 키 역할 설정, 탐색기에서 검증.
2. 메타데이터 호스팅 확정(17.3), 탐색기에서 이름·이미지 표시 확인.
3. 서버 설정을 메인넷 값으로 전환. 컨트랙트 주소/체인 ID 가 기존 `user_badges.chain_id` 와 달라지므로 **재발급 모드를 명시적으로 켠 뒤에만** 대량 재발급이 시작되게 한다(C4 방어).
4. **기존 테스트넷 배지 처리 방침 선택**:
   - (a) 메인넷에 동일 업적을 재발급한다(`earned_at` 은 실제 달성일 유지). 테스트넷 토큰은 가치가 없고 사라질 수 있음을 사용자에게 알린다.
   - (b) 전환 시점 이후 달성분만 메인넷에 발급한다(비용 최소).
5. 재발급은 배치 크기·월 예산 상한을 지키며 천천히 진행한다(`PENDING` 큐 소화 속도 제한).
6. 사용자 고지(앱 공지/처리방침)와 모니터링 강화(`chain-status`, 잔액, `DEAD`).

### 17.6 되돌리기

- 문제가 생기면 `hawe.chain.enabled=false` 로 체인 기록만 멈춘다(업적 판정·표시는 계속, 큐는 보존).
- 이미 메인넷에 기록된 발급은 되돌릴 수 없고 **소각**만 가능하다(소각 기록도 남는다). 그래서 17.1 의 안정 운영 기간과 드라이런이 방어선이다.
- 메인넷을 접기로 하면 새 발급만 멈추고 기존 토큰은 그대로 둔다(양도 불가, 가치 없음 안내 유지).

### 17.7 이전 시 정할 것

| # | 질문 | 기본값 제안 |
|---|---|---|
| M1 | 어느 메인넷으로 갈까 | EVM L2 중 수수료·생태계·탐색기 지원을 비교해 선택 |
| M2 | 토큰이 꼭 필요한가, 앵커링으로 충분한가 | 사용자 가치(영속 증명)가 분명할 때만 토큰 |
| M3 | 기존 테스트넷 배지를 재발급할까 | 달성 기록은 재발급(a), 단 예산 상한 안에서 |
| M4 | 메타데이터 영속 저장소 | IPFS 고정 + 서버 게이트웨이 |
| M5 | 소유자 키 구조 | 멀티시그 |
| M6 | 월 수수료 예산과 지불 주체 | 서비스 운영 예산, 상한 초과 시 발급 일시 중단 |

### 17.8 사용자가 직접 해야 하는 일

- 17.1 조건 확인과 이전 결정, 메인넷 선택, 예산 승인.
- 소유자 멀티시그/하드웨어 지갑 준비, 발급 키 자금 충전(실제 코인), RPC 제공자 유료 플랜 검토.
- 개인정보 처리방침 최종 문구, 스토어 심사·법적 검토 결과 확인.
