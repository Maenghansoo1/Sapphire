# HA'WE 문서 안내

HA'WE(하웨, "하루, 날것 그대로")는 그룹마다 매일 미션이 열리고, 내가 먼저 답해야 그룹원들의 답을 볼 수 있는 모바일 그룹 앱이다.
처음 보는 사람은 **[`FEATURE/PROJECT_OVERVIEW.md`](FEATURE/PROJECT_OVERVIEW.md) → [`BACKEND/API_DESIGN.md`](BACKEND/API_DESIGN.md) → [`TODO/README.md`](TODO/README.md)** 순서로 읽으면 된다.
실행 방법은 저장소 루트의 [`README.md`](../README.md) 에 있다.

최종 정리: 2026-12-17.

## 폴더 구조

```
docs/
├── README.md            이 문서 (문서 지도)
├── FEATURE/             기획 — 서비스 소개, 미션 틀, 신규 기능 설계, 개선 과제
├── BACKEND/             서버 설계 — API, DB, 미션·제출, AI 기능별 상세, 리팩터링, Postman
├── FRONTEND/            앱 — Android 이식 기록, 앱 화면·정책 결정
├── INFRA/               배포 — AWS 배포 절차, RDS(MySQL) 접속 설정, 배지 체인 운영
├── TEST/                테스트 중 발견한 문제점과 해결 기록
├── TODO/                작업 계획과 최종 상태 (1차·2차 AI·블록체인 배지·앱 남은 작업)
├── PAPER/               논문·발표 자료
├── GIT_GUIDE/           커밋 메시지 규칙
└── ARCHIVE/             끝났거나 대체된 작업의 지난 기록
```

## 문서 목록

### FEATURE — 기획

| 문서 | 내용 | 상태 |
|---|---|---|
| [`PROJECT_OVERVIEW.md`](FEATURE/PROJECT_OVERVIEW.md) | 서비스 소개, 핵심 규칙, AI 역할, 기술 구성, 진행 상태 | 기준 문서 |
| [`MISSIONS.md`](FEATURE/MISSIONS.md) | 미션 틀(템플릿) 목록과 매체별 설명 | 기준 문서 |
| [`AI_FEATURES.md`](FEATURE/AI_FEATURES.md) | 2차 AI 기능 4종 설계(실시간 그림 추측, AI 미션 검색, 얼굴 모자이크, 밴딧) | 대부분 구현 (첫머리 구현 현황) |
| [`BLOCKCHAIN_BADGES.md`](FEATURE/BLOCKCHAIN_BADGES.md) | 블록체인 디지털 배지(업적) 설계 | 서버·컨트랙트 구현 (테스트넷 배포·앱 화면 남음) |
| [`BADGE_PRIVACY_NOTICE_DRAFT.md`](FEATURE/BADGE_PRIVACY_NOTICE_DRAFT.md) | 디지털 배지 개인정보 고지·스토어 설명 문안 | 초안 |
| [`IMPROVEMENTS.md`](FEATURE/IMPROVEMENTS.md) | 아키텍처 효율화 조사, 미션 프롬프트 개선 과제 | 미착수 |

### BACKEND — 서버 설계

| 문서 | 내용 |
|---|---|
| [`API_DESIGN.md`](BACKEND/API_DESIGN.md) | 전체 REST API 계약(인증·그룹·댓글·반응·콕·알림·달력·캐릭터·인사이트·검색·개발자 도구) |
| [`MISSIONS_API.md`](BACKEND/MISSIONS_API.md) | 미션·제출·피드·집계 API, 틀 선택 규칙, AI 미션 생성 계약, 주제 실험 |
| [`BACKEND_DB.md`](BACKEND/BACKEND_DB.md) | ERD, 테이블·컬럼, 서비스 구성요소, 비동기·스케줄 처리 |
| [`VISION_TOPIC_FIT.md`](BACKEND/VISION_TOPIC_FIT.md) | 사진-주제 적합도(CLIP 비전 서비스) 연동과 AI 마스코트 "별이" 댓글 |
| [`GROUP_INSIGHTS.md`](BACKEND/GROUP_INSIGHTS.md) | 그룹 월간 인사이트(활동 지수·형태소 분석·캐시) |
| [`EXPERIMENT_TOPIC.md`](BACKEND/EXPERIMENT_TOPIC.md) | AI 주제 vs 랜덤 주제 참여율 A/B 실험과 리포트 |
| [`EXPERIMENT_TEMPLATE_POLICY.md`](BACKEND/EXPERIMENT_TEMPLATE_POLICY.md) | 틀 선택 정책 비교(무작위 vs 밴딧) 리포트 |
| [`BEGINNER_GUIDE.md`](BACKEND/BEGINNER_GUIDE.md) | DB·서버·테스트·AI 를 처음 보는 사람용 안내서 |
| [`REFACTORING_PLAN.md`](BACKEND/REFACTORING_PLAN.md) | 백엔드 리팩터링 계획과 결과(권한 검사 공통화, `GroupService` 분리) |
| [`postman/`](BACKEND/postman) | 기능별 Postman 컬렉션(수동 API 테스트용) |

### FRONTEND · INFRA · TEST

| 문서 | 내용 |
|---|---|
| [`FRONTEND/APP_DECISIONS.md`](FRONTEND/APP_DECISIONS.md) | iOS·Android 앱의 화면·정책 결정, 체험용 초대 코드 |
| [`FRONTEND/ANDROID.md`](FRONTEND/ANDROID.md) | iOS → Android 이식 계획과 단계별 서버 연결 기록 |
| [`INFRA/DEPLOY_RUNBOOK.md`](INFRA/DEPLOY_RUNBOOK.md) | AWS(EC2·RDS·S3) 배포를 다시 따라 하는 절차 |
| [`INFRA/RDS_MYSQL_CONFIG.md`](INFRA/RDS_MYSQL_CONFIG.md) | 로컬 MariaDB / 운영 RDS MySQL 접속 설정 |
| [`INFRA/BADGE_ROLLOUT.md`](INFRA/BADGE_ROLLOUT.md) · [`INFRA/BADGE_CHAIN_RUNBOOK.md`](INFRA/BADGE_CHAIN_RUNBOOK.md) | 디지털 배지 롤아웃·로컬 E2E 리허설, 체인 운영 런북 |
| [`TEST/문제점.md`](TEST/문제점.md) · [`TEST/문제점_해결.md`](TEST/문제점_해결.md) | 실기기 테스트에서 찾은 문제와 해결 내용 |

### TODO · PAPER · 기타

| 문서 | 내용 |
|---|---|
| [`TODO/README.md`](TODO/README.md) | 모든 작업 계획의 최종 상태 현황판과 향후 과제 |
| [`PAPER/`](PAPER) | 논문 자료집(`PAPER_MATERIALS.md`), 기술 분석(`PROJECT_ANALYSIS.md`), 초안 작성 프롬프트, 발표 자료 요약 |
| [`GIT_GUIDE/GIT_COMMIT_GUIDE.md`](GIT_GUIDE/GIT_COMMIT_GUIDE.md) | 커밋 메시지 규칙 `type(scope): 작업 내용` |
| [`ARCHIVE/README.md`](ARCHIVE/README.md) | 앱-서버 계약 점검·결정 기록 등 지난 문서 |

## 코드 쪽 문서

문서 폴더 밖에도 각 모듈의 설명서가 있다.

| 위치 | 내용 |
|---|---|
| `ml/quickdraw/README.md`, `REPORT.md`, `EVAL.md`, `PREPROCESS_SPEC.md` | 그림 인식 모델 학습·평가 보고서와 앱 전처리 규격 |
| `ml/vision-service/README.md`, `EVAL.md` | 사진-주제 적합도 비전 서비스 실행법과 임계값 평가 |
| `ml/bandit-sim/README.md`, `REPORT.md` | 틀 선택 밴딧 시뮬레이터와 정책 비교 결과 |
| `chain/README.md` | 배지 스마트 컨트랙트(Hardhat) 빌드·테스트·배포 |
| `src/main/resources/prompts/` | 미션 생성·검색어 확장 AI 프롬프트 |
