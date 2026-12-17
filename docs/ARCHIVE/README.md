# ARCHIVE — 지난 기록

이미 끝났거나 다른 방식으로 대체된 작업의 기록이다. **현재 동작의 기준 문서가 아니다.** 지금의 API·DB·기능은 `docs/BACKEND/`, `docs/FEATURE/` 문서를 본다.
개발 과정(앱과 서버를 어떻게 맞춰 왔는지)을 보여 주는 자료로 남겨 둔다.

| 문서 | 내용 | 결과 |
|---|---|---|
| [`CONTRACT_AUDIT.md`](CONTRACT_AUDIT.md) | 2026-10-12 시점 백엔드 ↔ Android·iOS 계약 점검(앱이 서버에 연결되기 전의 차이 목록) | 점검 기록 |
| [`CONTRACT_DECISIONS.md`](CONTRACT_DECISIONS.md) | 점검 결과에 대한 API 단위 결정 기록(§0 공통 ~ §9 달력) | 모두 코드와 `API_DESIGN.md`·`MISSIONS_API.md` 에 반영됨 (푸시·알림 설정은 미구현) |
| [`CONTRACT_WORK_PLAN.md`](CONTRACT_WORK_PLAN.md) | 계약 반영 작업 순서(1차 로그인·그룹·미션 수행 → 2차 나머지) | 완료 |
| [`CONTRACT_PHASE1_PLAN.md`](CONTRACT_PHASE1_PLAN.md) | 계약 반영 1차의 단계별 마스터 계획 | 완료 |
| [`MISSION_AI_SPRING_AI_BEDROCK.md`](MISSION_AI_SPRING_AI_BEDROCK.md) | 미션 AI 를 Spring AI + AWS Bedrock 으로 바꾸는 설계(TODO_1 B12) | **대체** — Spring AI 를 쓰지 않고 LLM 게이트웨이 설정으로 Bedrock 연결(커밋 `0ee13e2`) |

- 옛 경로: 계약 문서 3개는 `docs/BACKEND/`, 1차 마스터 계획은 `docs/superpowers/plans/2026-10-12-contract-phase1.md`, Bedrock 설계는 `docs/BACKEND/` 에 있었다. 코드 주석(예: `V1__initial_schema.sql` 첫 줄)에 옛 경로가 남아 있으면 이 폴더를 본다. 적용된 마이그레이션 파일은 체크섬 때문에 고치지 않는다.
- 이 문서들 안의 "현재 상태"·"앱은 서버 연결 없음" 같은 표현은 작성 당시 기준이다.
