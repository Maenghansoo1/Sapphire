# 디지털 배지 롤아웃·E2E 리허설

> TODO_3/D2. 실제 운영/테스트넷 실행 전 담당자가 단계별 통과 여부를 기록한다. 리허설은 로컬 Hardhat + 로컬 테스트 DB를 사용하며 자기 픽스처만 만들고 정리한다. 키·RPC 인증정보는 문서/로그에 적지 않는다.

## 1. 설정과 관찰 지점

Spring 설정은 배포 환경의 외부 설정/명령행으로 주입한다. 아래 환경변수는 application.properties에서 명시적으로 연결한 이름이다. 키의 실제 값은 기록하지 않는다.

| 설정 키 | 환경변수 / 용도 |
|---|---|
| hawe.badge.enabled | 예약 판정 스위치. 기본 false. **제출 이벤트 리스너를 끄는 스위치가 아님** |
| hawe.badge.dry-run | 예약 판정의 기록 없는 예측. 제출 이벤트/관리자 backfill dryRun과 별개 |
| hawe.badge.sweep-cron | 예약 판정 시각 |
| hawe.badge.lookback-days / crowd-window-days / perfect-month-days / perfect-month-min-missions / batch-size | 판정 범위·배치 설정 |
| hawe.badge.backfill.notify | 기본 false. 소급 알림 없음. true로 덮어쓰지 않는다 |
| hawe.admin.token | HAWE_ADMIN_TOKEN. 미설정/잘못된 헤더는 내부 API 404 |
| hawe.chain.enabled | HAWE_CHAIN_ENABLED. 기본 false |
| hawe.chain.rpc-url | HAWE_CHAIN_RPC_URL |
| hawe.chain.chain-id | HAWE_CHAIN_CHAIN_ID |
| hawe.chain.contract-address | HAWE_CHAIN_CONTRACT_ADDRESS |
| hawe.chain.explorer-base-url | HAWE_CHAIN_EXPLORER_BASE_URL |
| hawe.chain.metadata-base-url | HAWE_CHAIN_METADATA_BASE_URL. 서버 원점, /badges/meta/ 접미사는 배포 CHAIN_BASE_URI 쪽에 붙인다 |
| 발급 키(환경 전용) | HAWE_CHAIN_MINTER_KEY. 설정 파일에 저장하지 않는다 |
| hawe.chain.address-allocator | random (사용자 개인키 없음) |
| hawe.chain.confirmations / gas-limit-cap / max-fee-per-gas-gwei | 기본 2 / 500000 / 1 |
| hawe.chain.connect-timeout / read-timeout | 기본 3s / 10s |

worker 키는 `hawe.chain.worker.` 접두사다. poll-interval=15s, initial-delay=30s, batch-size=10, max-attempts=8, backoff=30s,2m,10m,1h, confirm-wait=30s, receipt-poll-interval=2s, sweep-batch-size=200. stuck-after=10m, rate-limit-pause=60s, balance-check-interval=5m, min-balance-wei=1000000000000000, resume-balance-wei=2000000000000000. dead-retry-after는 미설정(off), reissue-mode=false. burn-start-delay=10m, burn-recheck-delay=10m, burn-resend-delay=1m, required-empty-checks=2.

`GET /internal/badges/chain-status`에 `X-Admin-Token` 헤더를 전달한다. enabled, usable, paused, chainMismatch, rateLimitedUntil, jobs, burnJobs, lastErrorCodes를 본다. 잔액은 캐시이며 이 요청은 RPC를 호출하지 않는다. 주소/키는 응답에 없다.

## 2. 다섯 단계

| 단계 | 설정·실행 | 통과 기준·확인 | 되돌리기·주의 |
|---|---|---|---|
| 1 오프체인 출시 | chain.enabled=false, badge.enabled=true | 제출 성공, /api/me/badges RECORDING, DB ISSUED_OFFCHAIN | 예약 판정만 끄려면 badge.enabled=false. 제출 리스너는 계속 동작한다. 완전 수여 중지는 별도 제품 조치 필요 |
| 2 드라이런 | 체인 OFF 유지, 예약 badge.dry-run=true; 관리자 backfill dryRun=true 별도 | 샘플 20명 수동 규칙 대조; Badge backfill dry-run 요약과 기대 수 동일; DB 무변경 | 불일치하면 다음 단계 금지. dry-run은 제출 이벤트를 중단하지 않는다 |
| 3 소급 | 체인 OFF에서만 관리자 backfill dryRun=false, backfill.notify=false | 예측=실제, 2회차 0건, 알림 0, mint job 0 | 잘못된 오프체인 결과는 백업/개별 검토 후 정정. 무조건 행 삭제 금지. 실행 중 신규 활동은 비교에서 구분 |
| 4 체인 연동 | 아래 B2 준비 후 테스트넷 chain.enabled=true | 신규 첫 1건 CONFIRMED, API ON_CHAIN/tokenId/explorerUrl, 메타데이터 확인, DEAD=0 | HAWE_CHAIN_ENABLED=false 후 재기동. 큐 보존. 소각도 OFF 중 대기. 첫 1건 통과 후 확대 |
| 5 기존분 온체인화 | 같은 워커의 스위퍼가 ISSUED_OFFCHAIN→EARNED 전환 | DONE 증가, DEAD 0, paused=false, chainMismatch=false | 별도 스위퍼 ON 스위치는 없다. chain OFF로 민팅/스위퍼/소각 모두 중단. 배치 크기로 속도 조절 |

확인 SQL(읽기 전용):

```sql
SELECT status,COUNT(*) FROM user_badges GROUP BY status;
SELECT status,COUNT(*) FROM badge_mint_jobs GROUP BY status;
SELECT status,COUNT(*) FROM chain_burn_jobs GROUP BY status;
SELECT last_error,COUNT(*) FROM badge_mint_jobs WHERE status IN ('PENDING','SENT','DEAD') GROUP BY last_error;
```

관리자 소급은 `POST /internal/badges/backfill?batch=<상한>&from=<이전 lastUserId>&dryRun=true` + `X-Admin-Token`으로 실행한다. 응답 lastUserId를 다음 from으로 사용하며 done까지 반복한다. 실제 수여는 dryRun=false로 같은 범위를 진행한다. 지원되는 파라미터는 batch/from/dryRun이며 임의의 backfill.enabled 설정은 없다. 실행 전 운영 백업·샘플 대조가 필요하다. 로컬 개발 DB 전체에 소급을 돌리지 않는다.

## 3. 테스트넷 실행 체크리스트 (이번 작업 미수행)

1. [chain/README.md](../../chain/README.md)의 B2 keystore/배포 절차로 Base Sepolia만 준비한다. 사용자 RPC·ops 키·faucet 필요. admin과 서버 발급 키를 분리하고 서버 주소에 MINTER_ROLE이 있는지 배포 결과로 확인한다.
2. 공개 HTTPS 서버에 `/badges/meta/FIRST_SUBMISSION.json`과 그 image URL이 200인지 확인한다. HAWE_CHAIN_METADATA_BASE_URL의 원점 + `/badges/meta/`가 CHAIN_BASE_URI와 일치해야 한다. 로컬 URL은 탐색기가 읽지 못한다.
3. HAWE_CHAIN_RPC_URL / CHAIN_ID / CONTRACT_ADDRESS / EXPLORER_BASE_URL / MINTER_KEY를 배포 환경에 주입하고 서버를 재기동한다. chain-status에서 enabled=true, usable=true, paused=false, chainMismatch=false를 확인한다. 잔액은 resume 임계 이상으로 준비한다.
4. 두 계정으로 그룹 생성·참여 → 공개 미션 첫 제출 → 응답 성공 및 피드 확인 → `/api/me/badges`에서 FIRST_SUBMISSION 획득 확인. 혼자 있는 그룹은 카운트하지 않는다.
5. DB EARNED→MINTING→CONFIRMED, 잡 DONE을 확인한다. API status=ON_CHAIN, tokenId와 explorerUrl을 기록하되 사용자 주소/키는 결과표에 남기지 않는다.
6. 링크 `{base}/token/{기록된 contract_address}?a={tokenId}`를 열고 이름·이미지·토큰을 확인한다. API는 사용자 주소를 직접 반환하지 않지만 공개 탐색기에서는 소유 주소가 보인다. 과거 행의 contract_address가 NULL이면 현재 설정을 사용한다.
7. 테스트넷에서는 테스트 계정의 서명 도구로 transferFrom을 eth_call/estimateGas하여 Soulbound revert를 확인한다. Hardhat 가장 RPC는 로컬 전용이며 테스트넷에 보내지 않는다.
8. 다른 멤버를 먼저 내보내거나 소유권을 이전한 뒤 A의 `DELETE /api/me` → 204. 연결 DB 행 삭제와 burnJobs 대기 확인 → 시작 지연/두 번의 빈 확인 이후 온체인 소유 토큰 0, burn job DONE을 확인한다.
9. 앱 외부 탐색기 버튼/Android·iOS 검증은 별도 앱 범위다.

## 4. 장애 주입 체크리스트

- RPC: 테스트 환경에서 HAWE_CHAIN_RPC_URL을 존재하지 않는 로컬 포트/도달 불가 테스트 주소로 바꾸고 재기동. 제출·피드 정상, EARNED/PENDING 및 RPC_UNAVAILABLE 백오프 확인. 올바른 설정으로 재기동 후 CONFIRMED 확인. 운영 RPC 인증정보를 로그에 남기지 않는다.
- 잔액: 테스트 발급 계정의 잔액을 min 미만으로 만든 뒤 paused=true, 전송 없음 확인. resume 이상으로 복구 후 balance-check-interval을 기다려 확정 확인. 로컬에서는 hardhat_setBalance 사용; 테스트넷은 자금 담당자가 소량 테스트 계정으로 수행한다.
- 종료: SENT+tx_hash 기록 직후 테스트 서버를 종료 후 재기동. 재전송 없이 영수증으로 확정, tokenId 1개 확인. 로컬 자동 테스트의 새 워커/모니터 생성은 객체 교체 모의이며 실제 프로세스 강제 종료와 구분한다.
- RATE_LIMITED/배포 불일치/소각 실패는 chain-status 및 C4/D1 회귀 테스트와 함께 본다. DEAD는 자동 삭제하지 않는다.

## 5. 로컬 재현

일반 테스트와 같은 로컬 테스트 DB 설정을 사용한다. 리허설 테스트는 자기 픽스처만 만들고 정리하며 체인 스위퍼는 mock으로 범위를 제한한다. 운영 DB에는 실행하지 않는다. DB 접속 정보는 외부 설정으로 준비하고 저장소에 기록하지 않는다.

Hardhat를 로컬 8545에 띄우고 계정 #1의 공개 주소를 CHAIN_MINTER_ADDRESS, 로컬 메타데이터 base를 CHAIN_BASE_URI로 넣어 `npm run deploy:local`을 실행한다. 키를 파일에 쓰거나 노드의 키 출력을 저장하지 않는다. 프로세스 환경으로 HAWE_CHAIN_IT_RPC_URL, HAWE_CHAIN_IT_CONTRACT, HAWE_CHAIN_IT_MINTER_KEY를 넣는다.

```powershell
.\mvnw.cmd test
.\mvnw.cmd test -Pchain-it
```

종료 후 작업 소유 PID를 확인해 작업에서 시작한 Hardhat 노드를 종료한다. 기존 DB 서비스는 종료하지 않는다. 테스트는 자기 픽스처를 정리하고 일반 소급 실행은 하지 않는다. 기본 테스트에서 chain-it 태그는 제외된다.

## 6. 결과 기록 (2026-11-30)

로컬 Hardhat + 로컬 테스트 DB에서 확인한 결과다. 리허설 테스트는 자기 픽스처만 만들고 정리한다. 실제 테스트넷 실행 결과와 구분한다.

| 항목 | 환경 | 결과 | 근거 | 후속 |
|---|---|---|---|---|
| 조회 링크/기록된 컨트랙트/폴백/비HTTP 거부 | local | 통과 | BadgeQueryServiceTests, target/d2-review-full-verified.log | 없음 |
| 드라이런=실제·멱등·알림/잡 없음·관리자 API | local | 통과 | BadgeBackfillIntegrationTests, target/d2-review-full-verified.log | 없음 |
| 제출→업적→링크→Soulbound→탈퇴→소각 | local | 통과 | BadgeRolloutRehearsalTests, target/d2-review-chain-it.log | 테스트넷은 별도 확인 |
| 잘못된 RPC·잔액·SENT 재시작 모의 | local | 통과 | BadgeRolloutRehearsalTests, target/d2-review-chain-it.log | 객체 교체 모의; 실제 프로세스 종료와 구분 |
| Base Sepolia 배포/E2E/장애 | testnet | 미수행(사용자 준비물 필요) | 사용자 RPC 키·ops 키·faucet 없음 | 담당자 준비 후 §3 실행 |
| 공개 HTTPS 이미지 렌더링 | testnet | 미수행 | 공개 도메인 없음 | 서버 공개 후 탐색기 확인 |
| 외부 탐색기 버튼 | app | 범위 밖(앱) | 앱 코드 변경 없음 | 앱 담당자 검증 |
| 성능 OFF/ON 평균·p95 | local | 미수행 | 예약 enabled는 제출 리스너 OFF가 아니므로 올바른 대조군 구성 추가 필요 | 별도 성능 실험; 지연 개선 주장 없음 |

## 7. 알려진 제한

단일 서버/단일 발급 워커가 nonce를 직렬화한다. 테스트넷은 중단·초기화 가능하며 보존을 보장하지 않는다. 공개 도메인/HTTPS가 없으면 탐색기 이미지가 표시되지 않을 수 있다. 소각은 live 소유권만 없애며 과거 BadgeIssued 이벤트는 남는다(D3 처리방침). 새 컨트랙트 재발급·reorg 보정·동일 nonce 수수료 교체는 이 롤아웃에서 수행하지 않는다. 큐가 비지 않거나 mismatch/paused이면 다음 단계로 확대하지 않는다.
