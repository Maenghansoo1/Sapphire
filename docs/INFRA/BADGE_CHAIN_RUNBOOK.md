# 배지 체인 운영 런북

> 서버 단일 인스턴스·단일 발급 워커 기준. 배포·권한 변경·수동 SQL은 담당자의 환경/대상 확인 후 실행한다. 이 문서는 실제 키·RPC URL·사용자 주소·비밀번호·배포 주소를 보관하지 않는다. 개인정보 고지는 [별도 초안](../FEATURE/BADGE_PRIVACY_NOTICE_DRAFT.md)이며 팀/법무 확정 전이다.

## 1. 설정과 시작·중지

**언제:** 최초 롤아웃/배포 변경/긴급 중단. **확인:** [롤아웃 다섯 단계](BADGE_ROLLOUT.md) 및 [배포 도구](../../chain/README.md). **조치:** 아래 이름을 시크릿 저장소/외부 설정으로 공급하고 재기동한다. **확인 후:** 첫 한 건이 CONFIRMED이고 DEAD가 증가하지 않을 때만 확대한다.

| 구분 | 이름(값은 환경에서만 관리) |
|---|---|
| 서버 | HAWE_CHAIN_ENABLED, HAWE_CHAIN_RPC_URL, HAWE_CHAIN_CHAIN_ID, HAWE_CHAIN_CONTRACT_ADDRESS, HAWE_CHAIN_EXPLORER_BASE_URL, HAWE_CHAIN_METADATA_BASE_URL, HAWE_CHAIN_MINTER_KEY, HAWE_ADMIN_TOKEN |
| Hardhat/keystore | CHAIN_BASE_SEPOLIA_RPC_URL, CHAIN_DEPLOYER_PRIVATE_KEY, CHAIN_ETHERSCAN_API_KEY |
| 배포/교체 도구 | CHAIN_MINTER_ADDRESS, CHAIN_BASE_URI, CHAIN_TOKEN_NAME, CHAIN_TOKEN_SYMBOL, CHAIN_EXISTING_ADDRESS, CHAIN_NEW_MINTER_ADDRESS, CHAIN_OLD_MINTER_ADDRESS |

`hawe.chain.enabled`는 HAWE_CHAIN_ENABLED에 연결된다. false 후 재기동하면 큐는 보존되고 스위퍼·민팅·탈퇴 소각이 모두 대기한다. true여도 RPC/chain ID/contract/유효한 키가 없으면 enabled가 false일 수 있다. usable은 설정만 확인하며 네트워크 도달성 검사가 아니다.

다른 서버 설정은 `hawe.chain.confirmations`, `gas-limit-cap`, `max-fee-per-gas-gwei`, `connect-timeout`, `read-timeout`, `address-allocator`, `hawe.chain.worker.*`. 실제 기본값 목록은 [롤아웃 설정표](BADGE_ROLLOUT.md). `hawe.badge.enabled/dry-run`은 예약 판정용이며 제출 이벤트 수여 중지 스위치가 아니다. 소급은 반드시 체인 OFF에서 `POST /internal/badges/backfill?batch=200&from=0&dryRun=true`와 X-Admin-Token으로 예측부터 한다. 알림은 hawe.badge.backfill.notify 기본 false를 유지한다. 요청의 batch 범위 1~500, 기본 dryRun=true이며 응답 lastUserId로 다음 from을 정한다.

환경별 배포 기록: local `[배포 후 기입: 보안 운영 기록 위치]`, Base Sepolia `[배포 후 기입: 보안 운영 기록 위치]`. 이 문서에는 실제 주소를 넣지 않는다. 테스트넷 배포는 사용자 ops 키/RPC/faucet와 공개 HTTPS 메타데이터 준비 후에만 한다. 메인넷 실행 절차는 제공하지 않는다.

## 2. 모니터링

**언제:** 배포 직후/큐 지연/경고. **확인:** `GET /internal/badges/chain-status` + X-Admin-Token(미설정/없음/틀림 404). **조치:** 아래 지표와 DB/로그를 함께 확인한다. **확인 후:** 중단 원인이 해소되고 큐 나이가 줄어드는지 본다. 요청은 RPC를 호출하지 않아 캐시가 오래됐을 수 있다.

| 필드 | 해석 |
|---|---|
| enabled / usable | 클라이언트 로컬 가용성(키 포함) / 설정 완비; 실 RPC 성공을 보장하지 않음 |
| chainId / contractAddress | 현재 설정 공개 네트워크·컨트랙트 |
| minterBalanceWei / balanceCheckedAt / paused | 마지막 잔액 문자열/null, 확인 시각, 잔액 게이트 |
| rateLimitedUntil | 인메모리 전체 틱 정지 종료 시각; 재시작 시 초기화 |
| chainMismatch / reissueMode | 최근 확정 배포와 다름 / 명시적 보호 우회 |
| jobs / burnJobs | 각각 PENDING/SENT/DONE/DEAD, PENDING/DONE/DEAD 건수 |
| oldestPendingAgeSeconds / oldestSentAgeSeconds | 민팅 생성/전송 후 가장 긴 대기; 빈 큐는 0 |
| lastErrorCodes | 민팅 PENDING/SENT/DEAD의 상위 5 사유·건수. 소각 오류는 별도 SQL 필요 |

읽기 전용 SQL(사용자↔주소 매핑을 출력하거나 외부 로그에 복사하지 않는다):

```sql
SELECT status,COUNT(*) FROM user_badges GROUP BY status;
SELECT status,COUNT(*) FROM badge_mint_jobs GROUP BY status;
SELECT status,COUNT(*) FROM chain_burn_jobs GROUP BY status;
SELECT id,user_badge_id,status,attempts,dead_retries,last_error,next_attempt_at
FROM badge_mint_jobs WHERE status IN ('PENDING','SENT','DEAD') ORDER BY next_attempt_at,id LIMIT 50;
SELECT id,status,attempts,empty_checks,last_error,next_attempt_at
FROM chain_burn_jobs WHERE status IN ('PENDING','DEAD') ORDER BY next_attempt_at,id LIMIT 50;
```

| 실제 로그 문자열 패턴 | 의미 |
|---|---|
| `Mint job … retry …` | 민팅 백오프 |
| `Mint job … receipt …` | 영수증 조회 Transient |
| `Mint job … REVERTED` / `RECEIPT_MISMATCH` | 영수증/토큰 재조정 경로 |
| `Mint worker RATE_LIMITED` | 전체 틱 정지 |
| `Mint deployment mismatch chainId=… contract changed` | 배포 불일치 보호 |
| `Mint balance low wei=…` / `Mint balance INSUFFICIENT_FUNDS` | 전송 중단 |
| `Mint balance recovered wei=…` (INFO) | 잔액 회복 |
| `Mint balance check …` | 잔액 조회 실패, 이전 상태 유지 |
| `Burn job … DEAD …` | 소각 영구 실패/재시도 소진 |
| `Mint tick error: …` / `Badge mint scheduler error: …` | 예상 밖 틱/스케줄 예외 |
| `Badge queue full; evaluation discarded` | 판정 큐 포화; 예약 판정/소급으로 누락 확인 |

## 3. 발급 키 교체

**언제:** 정기 교체 또는 노출 의심. **확인:** 체인·컨트랙트·admin/MINTER 역할·이전 키의 미확정 nonce. **조치(정기):**

1. 서버 체인 OFF 및 활성 틱 종료 확인. 새 발급 키를 오프라인/승인된 키 관리 도구로 생성하고 안전한 저장소에 넣는다. admin 키와 분리하고 발급 키 주소만 운영 도구에 전달한다.
2. chain/에서 ops 키를 Hardhat keystore로 준비(`npx hardhat keystore set CHAIN_DEPLOYER_PRIVATE_KEY`). CHAIN_EXISTING_ADDRESS와 CHAIN_NEW_MINTER_ADDRESS를 설정한다. 재시도에는 **CHAIN_OLD_MINTER_ADDRESS를 명시**해 배포 기록의 갱신된 minter를 이전 키로 오인하지 않게 한다.
3. `npm run rotate-minter:base-sepolia`는 새 MINTER 부여 → hasRole 확인 → 이전 역할 회수 → 회수 확인 → 배포 기록/history 갱신 순이다. 서로 다른 컨트랙트 기록이면 도구가 거부한다.
4. 새 키 잔액 준비 → 서버 HAWE_CHAIN_MINTER_KEY 교체 → 체인 ON으로 재기동. 키 값을 CLI 인자·출력·파일·문서에 쓰지 않는다.
5. **확인 후:** 이전 hasRole=false/새 hasRole=true, chain-status, 첫 신규 발급·소각 권한 확인. 이전 키 미확정 tx와 이전 주소 잔액은 별도 처리한다.

**유출 시:** 위 정기 순서보다 **이전 키 MINTER_ROLE 즉시 회수**가 우선이다. 서버 OFF만으로 유출된 키를 막지 못한다. 안전한 admin 서명 도구에서 `revokeRole(MINTER_ROLE, 이전 발급 주소)`를 실행·확정 확인하고 새 키를 준비한다. 현재 rotate 도구는 grant-first이므로 이 긴급 revoke-first 절차를 대신하지 않는다. 회수 뒤에도 이미 확정된 악성 발급은 자동 복원되지 않는다.

## 4. 잔액·RPC·속도 제한

| 언제 | 확인 | 조치 | 확인 후 |
|---|---|---|---|
| 잔액 부족 | paused, minterBalanceWei, INSUFFICIENT_FUNDS | 올바른 테스트넷 faucet/자금 담당자로 resume 이상 충전. min-balance-wei(기본 1e15)와 resume-balance-wei(2e15)의 차이를 유지 | 5분 balance-check-interval 뒤 자동 재개. funds 전송 오류는 다음 틱 강제 재조회 |
| RPC 중단·인증 교체 | RPC_UNAVAILABLE/TIMEOUT/RPC_AUTH, 공급자 상태 | HAWE_CHAIN_RPC_URL을 같은 네트워크의 검증된 제공자 주소로 교체 후 재기동. URL 인증정보는 마스킹 | C1은 처음 RPC에서 eth_chainId 대조; CHAIN_ID_MISMATCH 해소와 첫 발급 확인 |
| 속도 제한 | RATE_LIMITED, rateLimitedUntil | 기본 rate-limit-pause=60s 동안 기다리고 공급자 한도/플랜·batch-size/poll-interval 점검 | attempts를 소비하지 않고 재개; SENT hash는 보존 |
| 수수료/가스 상한 | FEE_CAP_EXCEEDED/GAS_LIMIT_CAP | 제공자 estimate와 컨트랙트 확인 후 상한을 담당자가 검토. 무제한 상향 금지 | 소량 1건 검증 후 확대 |

paused는 신규 mint/sendBurn을 막지만 기존 영수증·빈 소각 확인은 계속한다. mismatch는 소각도 막는다. 체인 OFF 동안 탈퇴 DB 삭제는 성공해도 소각은 대기한다.

## 5. DEAD·정체 잡 처리

**언제:** DEAD 증가/오래된 SENT. **확인:** 같은 네트워크에서 해당 토큰·영수증·last_error와 설정. **조치:** 원인을 고친 뒤 대상 하나씩 백업/검토한다. **확인 후:** DONE/CONFIRMED 또는 소각 후 빈 소유를 확인한다. 원인 수정 전 일괄 재시도하지 않는다.

| 사유 코드 | 의미·조치 |
|---|---|
| NOT_MINTER | 발급 키 역할/체인/컨트랙트 확인·복구 |
| INVALID_INPUT | 주소·코드·토큰 입력/카탈로그 문제. 원인 수정 전 재시도 금지 |
| GAS_LIMIT_CAP | estimate가 상한 초과; 컨트랙트/estimate 확인 |
| REVERTED | 알려진 에러 외 revert 또는 영수증 실패. 토큰 실재 여부 확인 후 원인 분석 |
| ALREADY_ISSUED | 워커는 tokenIdOf로 수렴한다. 계속 실패하면 네트워크/주소·응답 불일치 조사 |
| NONEXISTENT_TOKEN | 소각은 이미 소각됨으로 간주하고 계속. 다른 문맥이면 토큰/컨트랙트 확인 |
| STUCK | 오래된 영수증 없음; 현재 tokenIdOf·nonce 확인. 동일 nonce 교체 미구현 |
| RECEIPT_MISMATCH | 수신 주소·코드·이벤트 불일치; 임의 확정 금지, 컨트랙트/영수증 확인 |
| ADDRESS_ERROR | 주소 매핑 생성 오류·동시 탈퇴·FK/유니크/DB 상태 확인 |
| BADGE_FAILED / WORKER_ERROR | 기존 배지 실패 종결 / 사유 정규화 대체값. DB/CAS·예외 원인 확인 |
| RPC_UNAVAILABLE / TIMEOUT / RPC_AUTH / RPC_ERROR / BAD_RESPONSE | 제공자 연결/시간 초과/권한/JSON-RPC/응답 파싱 오류. 제공자/인증·네트워크 복구 후 소진 잡 재시도 |
| NONCE_CONFLICT | 다른 전송 주체·미확정 nonce 확인; 단일 워커·다른 minter 작업 직렬화 |
| INSUFFICIENT_FUNDS | 충전·히스테리시스 해소 후 재시도 |
| CHAIN_ID_MISMATCH | 제공자 네트워크/설정 ID 불일치; 올바른 설정으로 재기동 |
| FEE_CAP_EXCEEDED | 수수료 상한 초과(Transient); 한도 검토 |
| DISABLED | 설정/유효 키 부족. 큐를 건드리지 말고 구성 복구 |
| RATE_LIMITED | 전체 정지; 자체로 attempts 증가 없음. 공급자 한도 확인 |
| DEAD_RETRY | 오류가 아니라 한 번의 자동 revival 표식 |

민팅 자동 옵션 `hawe.chain.worker.dead-retry-after`는 기본 off. 원인 해결 후 제한된 운영 창에서 설정하면 오래된 DEAD 중 dead_retries=0을 **각각 한 번** 되살린다. 전체 eligible 범위에 적용되므로 일부만 원하면 아래 대상 SQL을 쓴다. 처리 후 설정을 제거한다. 소각에는 이 자동 옵션이 없다.

수동 SQL은 **실행 전 백업·체인 OFF·대상 확인**. 아래 변수 NULL은 담당자가 확인한 ID로 바꾸기 전 아무 대상도 선택하지 않도록 한 자리표시자다. DB 세션 시간대는 앱과 동일(+09:00)이어야 한다. 기본 끝은 ROLLBACK이며 검토·승인 후에만 COMMIT으로 바꾼다. 삭제된 탈퇴 배지를 복구하거나 새 사용자 매핑을 만들지 않는다.

```sql
SET @job_id = NULL; -- 검토한 민팅 잡 ID
START TRANSACTION;
SELECT j.id,j.status,j.attempts,j.last_error,b.status AS badge_status
FROM badge_mint_jobs j JOIN user_badges b ON b.id=j.user_badge_id
WHERE j.id=@job_id FOR UPDATE;
UPDATE badge_mint_jobs j JOIN user_badges b ON b.id=j.user_badge_id
SET j.status='PENDING',j.attempts=0,j.dead_retries=1,j.tx_hash=NULL,j.sent_at=NULL,
    j.next_attempt_at=NOW(),j.last_error='DEAD_RETRY',b.status='EARNED',b.tx_hash=NULL
WHERE j.id=@job_id AND j.status='DEAD' AND b.status='FAILED';
SELECT ROW_COUNT(); -- 승인된 잡·배지 쌍만 변경됐는지 확인
ROLLBACK;
```

소각 DEAD는 주소를 외부 출력하지 않고 id/원인·네트워크를 확인한 뒤 다음처럼 재시도한다. burn은 매번 재열거하므로 hash를 복구하지 않는다.

```sql
SET @burn_job_id = NULL;
START TRANSACTION;
SELECT id,status,attempts,last_error FROM chain_burn_jobs WHERE id=@burn_job_id FOR UPDATE;
UPDATE chain_burn_jobs SET status='PENDING',attempts=0,empty_checks=0,
 next_attempt_at=DATE_ADD(NOW(), INTERVAL 10 MINUTE),last_error=NULL
WHERE id=@burn_job_id AND status='DEAD';
SELECT ROW_COUNT();
ROLLBACK;
```

앞 nonce가 mempool에서 막히면 STUCK 재전송도 뒤에서 대기한다. 이 클라이언트는 같은 nonce 가스 상향/취소 기능이 없다. 체인 OFF 후 안전한 외부 서명 도구로 기존 nonce 처리 여부를 담당자가 검토한다. 자동으로 nonce를 초기화하거나 무조건 새 tx를 반복하지 않는다.

## 6. 테스트넷 초기화·컨트랙트 교체

**언제:** 테스트넷 초기화/새 컨트랙트 필요. **확인:** 기존 배포 기록/history·미확정 tx·특히 기존 소각 잡. **조치:** 아래 순서로 소량 재발급을 결정한다. **확인 후:** 새 DONE/CONFIRMED와 오류·잔액을 확인하고 reissue-mode=false로 복귀한다.

1. 체인 OFF·백업. [B2 도구](../../chain/README.md)로 명시적 Base Sepolia 재배포, history 보관, 새 서버 MINTER 역할·공개 HTTPS metadata base 확인.
2. HAWE_CHAIN_CONTRACT_ADDRESS/HAWE_CHAIN_CHAIN_ID를 새 배포로 변경하고 재기동. 최근 CONFIRMED가 이전 배포라면 chainMismatch=true로 전송 중단되는 것이 정상이다. CONFIRMED가 없으면 이 보호 비교 대상도 없다.
3. **자동 대량 재발급은 없다.** 기존 CONFIRMED를 옮길 범위·예산을 승인받고 `hawe.chain.worker.reissue-mode=true`를 명시한 별도 운영 창에서만 진행한다. 먼저 체인 OFF에서 아래 대상 SQL을 확인/적용하고 재기동 ON한다.
4. 발급/소각 잡에는 개별 배포 컬럼이 없다. 이전 배포의 SENT hash 및 소각 작업을 새 배포로 무작정 넘기지 않는다. mismatch 중에도 SENT 영수증 확인은 수행하므로 전환 준비 중에는 체인 OFF를 유지한다. 기존 소각은 이전 네트워크/컨트랙트에서 먼저 처리하거나 운영자가 별도로 해결·기록한다. reissue-mode가 이 문제를 해결하지 않는다.

```sql
SET @badge_id = NULL; -- 승인된 배지 한 건
SET @old_chain_id = NULL; -- 이전 배포 확인값
START TRANSACTION;
SELECT id,status,chain_id,contract_address FROM user_badges WHERE id=@badge_id FOR UPDATE;
UPDATE user_badges SET status='EARNED',token_id=NULL,tx_hash=NULL,chain_id=NULL,
 confirmed_at=NULL,contract_address=NULL
WHERE id=@badge_id AND status='CONFIRMED' AND chain_id=@old_chain_id;
SET @changed = ROW_COUNT();
UPDATE badge_mint_jobs SET status='PENDING',attempts=0,dead_retries=0,tx_hash=NULL,
 sent_at=NULL,next_attempt_at=NOW(),last_error=NULL
WHERE user_badge_id=@badge_id AND @changed=1;
INSERT IGNORE INTO badge_mint_jobs(user_badge_id,status,attempts,next_attempt_at)
SELECT id,'PENDING',0,NOW() FROM user_badges WHERE id=@badge_id AND @changed=1;
SELECT id,status,token_id,chain_id,contract_address FROM user_badges WHERE id=@badge_id;
ROLLBACK;
```

같은 chain ID로 다른 컨트랙트가 섞이면 사전 SELECT에서 contract_address까지 별도 대조하고 승인된 ID 목록만 처리한다. 전체 UPDATE로 확장하지 않는다. reorg 자동 보정도 없다. 완료 후 reissue-mode=false로 재기동하고 mismatch 재발 여부를 확인한다.

## 7. 오발급 정정

**언제:** 잘못된 판정·발급 발견. **확인:** 원인·대상 배지/토큰·컨트랙트·정당한 달성 여부. **조치:** 원인 수정 → 체인 OFF·백업·대상 선정 → 소각 → DB 정정 → 재판정 순으로 담당자가 처리한다. **확인 후:** 실제 소각·올바른 DB 상태·재판정 결과를 확인한다. 소각도 이벤트로 남는다.

현재 단일 배지 소각 관리 API는 없다. chain_burn_jobs는 주소의 **모든 토큰**을 소각하므로 한 배지 정정용으로 넣으면 안 된다. 별도 승인된 MINTER 서명 도구 또는 Hardhat 콘솔에서 환경으로 로드한 발급 키를 사용해 대상 계약의 `burn(tokenId)`를 전송하고 receipt 및 tokenIdOf/열거로 확인한다. ops admin만으로는 burn할 수 없다. 기존 제공 스크립트에는 단일 burn 명령이 없으므로 실행 스크립트 작성/리뷰는 별도 작업이다.

DB 정정은 해당 user_badges·mint job을 짝으로 검토한다. 정당한 업적이면 §5/§6의 대상 한정 재시도 형태를 검토하고, 잘못된 달성 자체를 취소하려면 판정 원인이 먼저 수정돼 재수여되지 않는지 확인한다. earned_at은 실제 달성 시각을 유지한다. 정정 정책과 사용자 안내는 팀 확정 후 실행한다.

## 8. 백업·복구와 삭제

**언제:** DB 백업/복원·개인정보 삭제 문의. **확인:** user_chain_accounts, user_badges, 관련 잡과 백업의 접근권한·암호화·보존 기간. **조치:** 사용자↔주소를 연결할 수 있는 DB/백업을 동일 보호 수준으로 취급하고 주소를 보고서/외부 로그에 복사하지 않는다. **확인 후:** 복원된 탈퇴자 매핑·배지가 재활성화되지 않았는지 삭제 내역과 대조한다.

복구 전 체인 OFF, 스냅숏 이후 탈퇴/소각/발급 내역을 재대조한 뒤 처리한다. 체인 상태를 DB 백업으로 되돌릴 수 없다. 완료/DEAD 소각 잡 주소 자동 정리 주기는 현재 구현에 없으므로 보존·삭제 정책과 안전한 정리 작업은 팀이 별도 확정한다. 키 자료는 일반 DB 백업에 섞지 않는다.

## 9. 리허설·승인 기록

| 항목 | 상태·근거 | 미확인 범위 |
|---|---|---|
| 역할 교체 | B2 로컬 rotate-minter:local 리허설 완료(기존 B2 결과/chain README) | 테스트넷 키 교체 미수행 |
| 탈퇴·소각 | D1/D2 로컬 실제 mint→withdraw→burn 통과 | 실운영 네트워크 지연/장기 미확정 |
| API·장애·링크·Soulbound | D2 및 리뷰 기본 561개, chain-it 3개 통과; [결과](BADGE_ROLLOUT.md) | 앱/공개 HTTPS/실제 프로세스 종료 미수행 |
| 재배포→mismatch 현장 절차 | D3 추가 리허설 **미수행**. C4 BadgeRecoveryTests의 배포 불일치 회귀 테스트가 있음 | 새 로컬 노드/DB 조작 없음; 운영 절차 자체 승인 필요 |
| 수동 SQL/긴급 revoke/오발급 정정 | 문서 대조만; 실행하지 않음 | 백업·승인 대상·실제 역할 환경 준비 후 별도 리허설 |
| 고지·스토어·Base Sepolia 배포 | 초안/미수행 | 팀·법무·앱 담당자 확정 |
