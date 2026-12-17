# HA'WE — 백엔드 구성요소 설계

## 계층 구조
- **Controller** (REST API 진입점) → **Service** (비즈니스 로직) → **DAO** (MariaDB 접근, MyBatis)
- DB: 로컬 개발은 **MariaDB**, 운영은 **AWS RDS MySQL** (`docs/INFRA/RDS_MYSQL_CONFIG.md`). 마이그레이션은 Flyway `V1`~`V10`.
- 부가 저장소·외부 연결: **로컬 파일 시스템**(이미지, 개발) / **S3**(이미지, 운영 — `STORAGE_TYPE=s3`), **LLM**(미션 문장 생성·검색어 확장 전용, Anthropic Messages API 형식 — 운영은 Bedrock 게이트웨이, 기본 꺼짐), **비전 서비스**(Python FastAPI + CLIP, 사진 주제 적합도, 기본 꺼짐), **블록체인**(업적 배지 발급, EVM 테스트넷 JSON-RPC — `HAWE_CHAIN_ENABLED`, 기본 꺼짐).
- 쓰지 않는 것: Qdrant(벡터 검색 — 미도입), SNS/EventBridge(설계만 했고 실제로는 Spring `@Scheduled` 와 앱 안 알림을 쓴다).

---

## 1. 도메인 엔티티 & MariaDB 테이블

```mermaid
erDiagram
  CHARACTERS ||--o{ USERS : "selected by"
  USERS ||--o{ GROUPS : owns
  USERS ||--o{ GROUP_MEMBERS : joins
  GROUPS ||--o{ GROUP_MEMBERS : has
  GROUPS ||--o{ GROUP_MISSION_SLOTS : customizes
  GROUPS ||--o{ MISSIONS : publishes
  MISSIONS ||--o{ SUBMISSIONS : receives
  USERS ||--o{ SUBMISSIONS : writes
  SUBMISSIONS ||--o{ COMMENTS : has
  USERS ||--o{ COMMENTS : writes
  COMMENTS ||--o{ COMMENT_MENTIONS : tags
  USERS ||--o{ COMMENT_MENTIONS : "mentioned in"
  SUBMISSIONS ||--o{ REACTIONS : has
  SUBMISSIONS ||--o{ SUBMISSION_GUESSES : receives
  SUBMISSIONS ||--o{ SUBMISSION_AI_REVIEWS : "reviewed by"
  GROUPS ||--o{ GROUP_INSIGHTS : caches
  USERS ||--o{ REACTIONS : reacts
  USERS ||--o{ SUBMISSION_GUESSES : guesses
  USERS ||--o{ POKES : sends
  USERS ||--o{ POKES : receives
  GROUPS ||--o{ POKES : scopes
  MISSIONS ||--o{ POKES : scopes
  USERS ||--o{ NOTIFICATIONS : sends
  USERS ||--o{ NOTIFICATIONS : receives
  SUBMISSIONS ||--o{ SUBMISSION_AI_REVIEWS : "reviewed by AI"
  GROUPS ||--o{ GROUP_INSIGHTS : caches

  USERS {
    bigint id PK
    string email UK
    string password_hash
    string nickname
    bigint character_id FK
    string profile_image_url
    int token_version
    boolean is_ai
    string featured_badge_code
    datetime terms_agreed_at
    datetime privacy_agreed_at
    datetime created_at
  }
  GROUPS {
    bigint id PK
    string name
    bigint owner_id FK
    string invite_code UK
    string relation_type
    int daily_mission_count
    date start_date
    datetime created_at
  }
  GROUP_MISSION_SLOTS {
    bigint id PK
    bigint group_id FK
    int slot_no
    time publish_time
    time deadline_time
  }
  GROUP_MEMBERS {
    bigint id PK
    bigint group_id FK
    bigint user_id FK
    string role
    datetime joined_at
    string nickname_override
    bigint character_id_override FK
    string profile_image_url_override
  }
  MISSIONS {
    bigint id PK
    bigint group_id FK
    string content
    string category
    string template
    json params
    int slot_no
    datetime published_at
    datetime deadline_at
    date mission_date
    string generation_source
    string experiment_arm
  }
  SUBMISSIONS {
    bigint id PK
    bigint mission_id FK
    bigint user_id FK
    string media_url
    string media_type
    int number_value
    string choice_value
    json answer_data
    string answer_text
    json answer_aliases
    string caption
    datetime submitted_at
    boolean is_late
  }
  COMMENTS {
    bigint id PK
    bigint submission_id FK
    bigint user_id FK
    string content
    string image_url
    json ai_detail
    datetime created_at
  }
  COMMENT_MENTIONS {
    bigint id PK
    bigint comment_id FK
    bigint mentioned_user_id FK
  }
  REACTIONS {
    bigint id PK
    bigint submission_id FK
    bigint user_id FK
    string sticker_type
  }
  SUBMISSION_GUESSES {
    bigint id PK
    bigint submission_id FK
    bigint user_id FK
    string guess_text
    boolean is_correct
    datetime created_at
  }
  POKES {
    bigint id PK
    bigint from_user_id FK
    bigint to_user_id FK
    bigint group_id FK
    bigint mission_id FK
    string type
    datetime sent_at
  }
  NOTIFICATIONS {
    bigint id PK
    bigint from_user_id FK
    bigint to_user_id FK
    bigint group_id
    bigint mission_id
    bigint submission_id
    string type
    string payload
    boolean is_read
    datetime created_at
  }
  SUBMISSION_AI_REVIEWS {
    bigint id PK
    bigint submission_id FK
    string kind
    string status
    double fit_score
    string badge
    string comment
    string model_version
    int attempts
    datetime created_at
    datetime updated_at
  }
  GROUP_INSIGHTS {
    bigint id PK
    bigint group_id FK
    string month
    string status
    json payload
    datetime generated_at
    datetime expires_at
    int attempts
    datetime created_at
    datetime updated_at
  }
  CHARACTERS {
    bigint id PK
    string name
    string svg_key
  }
  SUBMISSION_AI_REVIEWS {
    bigint id PK
    bigint submission_id FK
    string kind
    string status
    double fit_score
    string badge
    string comment
    string model_version
    int attempts
    datetime created_at
    datetime updated_at
  }
  GROUP_INSIGHTS {
    bigint id PK
    bigint group_id FK
    string month
    string status
    json payload
    datetime generated_at
    datetime expires_at
    int attempts
    datetime created_at
    datetime updated_at
  }
```

> 위 기본 ER은 V1~V4 기준이다. V5~V10 배지·체인 추가 테이블/관계는 아래 별도 ER과 마이그레이션 설명을 참조한다(2026-11-30 대조).

**비고**
- `USERS.profile_image_url` — 기본 프로필 사진 파일 key(`profiles/uuid.jpg`), 없으면 NULL. API 응답에서는 공개 URL로 변환한다.
- `USERS.token_version` — `INT NOT NULL DEFAULT 0`. 비밀번호 변경 시 1 증가하며, 액세스·리프레시 JWT의 `tv`와 비교한다. 클레임이 없는 기존 토큰은 0으로 읽는다.
- `GROUP_MEMBERS.nickname_override`(`VARCHAR(50)`), `character_id_override`(`BIGINT`, `CHARACTERS.id` FK), `profile_image_url_override`(`VARCHAR(500)`) — 그룹별 닉네임과 캐릭터 또는 사진 파일 key. 모두 NULL이면 기본 프로필을 표시한다. 설정 시 닉네임과 아바타 값 중 정확히 하나를 서비스가 함께 저장한다. 그룹을 나간 작성자의 피드·댓글은 기본 프로필로 표시한다.
- `USERS.is_ai` — `TINYINT(1) NOT NULL DEFAULT 0`(V4). 마스코트 "별이" 같은 AI 계정 표시. V4가 로그인 불가 계정(`password_hash = '!'`) 한 행을 시드한다.
- `COMMENTS.ai_detail` — AI 댓글의 부가 정보(JSON, NULL 가능, V4).
- `USERS` 인증 방식 — 소셜 로그인 대신 **이메일/비밀번호 자체 로그인**(`email` + `password_hash`) 사용. 필수 약관 동의 시각을 저장
- `POKES.type` — `poke`(콕찌르기). 예전 `fling`(똥뿌리기) 행이 남아 있어도 조회에서 무시한다 (2026-10-19 삭제)
- `SUBMISSIONS.is_late` — 해당 미션의 `MISSIONS.deadline_at`과 `submitted_at`을 비교해 제출 시점에 계산·저장 (정책 확정)
- `submission_ai_reviews` — 사진 주제 적합도 비동기 결과. `(submission_id, kind)` UNIQUE, `submissions.id` FK. `fit_score`는 DB에만 저장하고, 앱에는 별이 댓글의 `aiDetail`(0~100 으로 바꾼 표시 점수)로만 보인다. 그룹 삭제·탈퇴 시 제출물보다 먼저 삭제한다 (`VISION_TOPIC_FIT.md`).
- `USERS.is_ai` (V4) — `TINYINT(1) NOT NULL DEFAULT 0`. AI 마스코트 계정 표시. V4가 마스코트 `별이`(`byeol@hawe.invalid`, 비밀번호 해시 `!`라 로그인 불가, `is_ai = 1`) 한 명을 시드한다.
- `COMMENTS.ai_detail` (V4) — `LONGTEXT`(JSON 검사), NULL 허용. 마스코트 댓글의 부가 정보(점수·추측 후보 등)이며 일반 댓글은 NULL.
- `template_bandit_stats` (V6, TODO_2/D2) — 미션 틀(팔)별 Beta 통계 `alpha_real`·`beta_real`(실측), `alpha_syn`·`beta_syn`(합성 prior, 지금은 0), `n_missions`. `(scope, group_id, template)` UNIQUE. 전역 행은 `scope='GLOBAL'`, `group_id=0`(UNIQUE 가 NULL 을 여러 개 허용해서 0 센티넬) — 그룹을 알아볼 값 없는 합계라 그룹을 지워도 남긴다. 그룹 행(`scope='GROUP'`)은 FK 없이 그룹 삭제 시 서비스가 먼저 지운다.
- `template_bandit_applied` (V6) — 보상을 이미 반영한 미션(`mission_id` PK, `missions.id` FK). 같은 미션을 두 번 반영하지 않게 한다. 그룹 삭제 시 미션보다 먼저 지운다.
- `MISSIONS.template_policy`·`selection_prob` (V6, NULL 가능) — 틀을 고른 정책(`BANDIT`/`RANDOM`/`FORCED` — 틀을 직접 지정한 발행)과 그때의 선택 확률. 선택기 연결(D4)이 채우고 D4 이전 미션은 NULL. 정책 비교 리포트(D5)가 읽는다.
- `SUBMISSIONS.media_url` — 이미지 파일 위치(음성은 2026-10-12 제거). DB 에는 저장 키만 두고, 응답할 때 개발 환경은 `/files/...` 경로, 운영 환경(S3)은 짧게 유효한 서명 URL 로 바꿔 준다. 파일이 없는 틀(글)에서는 NULL
- `COMMENTS.image_url` — 첨부 이미지의 저장 키. API에는 공개 파일 URL을 내려준다. 이미지만 있는 댓글은 `content = ''`로 저장한다.
- `REACTIONS` — `(submission_id, user_id, sticker_type)` 유니크 키로 같은 멤버의 같은 스티커 중복을 막는다. 서로 다른 스티커는 각각 누를 수 있다.
- `MISSIONS.template` / `MISSIONS.params` — 미션 틀(예: `TEXT_ACROSTIC`)과 그 빈칸 값(JSON). 틀 목록과 `params` 모양은 `docs/BACKEND/MISSIONS_API.md` §1이 기준
- 제출 답은 **하이브리드 방식**으로 저장한다 (아래 "제출 답 저장 방식"). 집계하는 값은 컬럼(`number_value`, `choice_value`), 그 밖의 답은 JSON(`answer_data`)이다. 사진·그림=`media_*`, 별점=`number_value`, 밸런스 게임=`choice_value`, 글=`answer_data.text`. (2026-10-19 삭제한 슬라이더의 예전 제출은 위치가 `number_value`, 다수결 예측값이 `answer_data.guess`에 남아 있다.) 쓰지 않는 컬럼은 NULL이며, 틀별 필수 여부는 DB가 아니라 서비스가 검증한다
- `SUBMISSIONS.answer_text` / `answer_aliases`, `SUBMISSION_GUESSES` — **미사용(잔재).** 정답 맞히기(G 유형) 용도였으나 2026-10-12 음성 제거로 G 유형 틀이 없어졌다. 스키마는 지우지 않고 유지한다(나중에 서버 기반 맞히기 게임이 생기면 재사용, 탈퇴·그룹 삭제 쿼리가 아직 참조)
- 하루 미션 수 — `GROUPS.daily_mission_count`(1~5, 기본 1)만큼 슬롯(`MISSIONS.slot_no` 1, 2, …)이 열린다. 슬롯별 발행·마감 시각은 `GROUP_MISSION_SLOTS`가 전담하며, **행이 없거나 값이 NULL이면 설정 파일의 기본 시각**(발행 09:00, 마감 23:00 — 초안)을 쓴다. `GROUPS`에는 시각 컬럼이 없다
- 미션 문장 출처·실험 군 — `MISSIONS.generation_source`(`AI`/`AI_FALLBACK`/`PLACEHOLDER`)와 `MISSIONS.experiment_arm`(`AI`/`RANDOM`, 실험 밖이면 NULL). 앱 응답에는 내보내지 않고 비교 리포트에만 쓴다 (B9, `EXPERIMENT_TOPIC.md`)
- `MISSIONS.published_at` / `deadline_at` — 발행 시점의 실제 발행·마감 시각을 고정 저장. 이후 그룹 설정이 바뀌어도 이미 열린 미션의 시각과 지각 판정(`SUBMISSIONS.is_late`)은 바뀌지 않는다
- 유일성 제약 — `GROUP_MISSION_SLOTS (group_id, slot_no)`: 슬롯 재정의는 슬롯당 1행, `MISSIONS (group_id, mission_date, slot_no)`: 그룹·날짜·슬롯당 미션 1개(중복 발행 방지), `SUBMISSIONS (mission_id, user_id)`: 미션당 1인 1회 제출(`ALREADY_SUBMITTED`)
- `NOTIFICATIONS`는 `from_user_id`(발신자, 시스템 알림은 NULL) / `to_user_id`(수신자)로 분리한다. V3에서 알림의 `group_id`, `mission_id`, `submission_id`(NULL 가능, FK 없음)와 목록·미읽음 인덱스를 추가했다. `payload`는 새 앱 안 알림에서 사용하지 않는다.
- `group_insights` — 그룹·월(`month`, `YYYY-MM`)당 1행(`(group_id, month)` UNIQUE)의 월간 요약 캐시. 상세는 아래 "Group insights cache"와 `GROUP_INSIGHTS.md`.
- 도장(참잘했어요/지각/벌점)은 별도 테이블 없이 `SUBMISSIONS` 존재 여부와 `is_late`, 미션 마감·발행 당시 멤버 여부로 계산한다 (`Stamp.of`). 하루 미션이 여러 개면 **미션별 도장**이다 (B7 결정, `MISSIONS_API.md` §11-8)

ERD와 컬럼 변경 상세는 이 문서의 위 ERD와 아래 "스키마 변경 상세"를 참고.

### 미션/제출/그룹 스케줄 스키마 상세 (현재 V1에 통합됨)

근거: `docs/BACKEND/MISSIONS_API.md` §2 (그룹 설정 연동), §9. 아래 컬럼·테이블은 모두 **`V1__initial_schema.sql`에 이미 합쳐져 있다** (개발 DB를 재초기화하는 방식으로 통합). 표의 "추가/삭제/이름 변경"은 설계 당시의 변경 이력이다. `V2`는 캐릭터 시드, `V3`는 알림 참조 컬럼, `V4`는 AI 마스코트, `V5`는 배지(`user_badges`), `V6`는 미션 틀 선택 밴딧(`template_bandit_stats`, `template_bandit_applied`, `missions.template_policy`·`selection_prob`), `V7`은 사용자 주소, `V8`은 발급 잡, `V9`는 배포 주소·DEAD 재시도, `V10`은 소각 잡이다.

**`groups`**

현재 1차 Group 계약에서 `invite_code CHAR(6) NOT NULL UNIQUE`(전체 그룹 유일)와 `start_date DATE NULL`(COUPLE 전용)를 추가했다. 기존 개발 DB는 통합 V1 마이그레이션에 맞춰 재초기화한다.

| 컬럼 | 변경 | 타입 | NULL | 설명 |
|---|---|---|---|---|
| `relation_type` | 추가 | `VARCHAR(20)` | NOT NULL, DEFAULT 'CASUAL' | 그룹 관계 코드 `COUPLE`/`FAMILY`/`FRIEND`/`RIVAL`/`CASUAL`. 유효한 코드인지는 서비스에서 검증 (ENUM 대신 VARCHAR — 코드 추가 시 마이그레이션 불필요). 미션 생성 AI에게 톤·금지 주제를 알려주는 입력으로만 쓰이고 틀 선택에는 쓰지 않는다 |
| `daily_mission_count` | 추가 | `TINYINT UNSIGNED` | NOT NULL, DEFAULT 1 | 하루에 열 미션 수. 허용 범위 1~5는 서비스에서 검증 (상한은 초안). DEFAULT 1이라 기존 그룹은 동작이 그대로다 |
| `mission_publish_time` | 없음 (V1에 존재하지 않음) | `TIME` | - | 슬롯 테이블로 대체 |
| `mission_deadline_time` | 없음 (V1에 존재하지 않음) | `TIME` | - | 위와 같음 |

**`group_mission_slots` (신규 테이블)** — 슬롯별 시각 재정의. 재정의하지 않은 슬롯은 행이 없다.

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| `id` | `BIGINT AUTO_INCREMENT` | PK | |
| `group_id` | `BIGINT` | NOT NULL | FK → `groups.id` (제약명 제안: `fk_group_mission_slots_group`) |
| `slot_no` | `TINYINT UNSIGNED` | NOT NULL | 1~`daily_mission_count`. 범위 검증은 서비스에서 수행 |
| `publish_time` | `TIME` | NULL | NULL이면 설정 파일의 기본 발행 시각 사용 |
| `deadline_time` | `TIME` | NULL | NULL이면 설정 파일의 기본 마감 시각 사용 |
| `(group_id, slot_no)` | UNIQUE | - | 슬롯당 1행. 제약명 제안: `uk_group_mission_slots_group_slot` |

- 실제 적용 시각은 `COALESCE(slot.publish_time, 설정 파일의 기본 발행 시각)` 방식으로 계산한다(마감도 동일). 슬롯 1~N 전체의 유효 시각은 행이 없는 슬롯까지 서비스가 펼쳐서 만든다. 기본 시각은 DB가 아니라 설정 파일(`hawe.mission.*`)에 있으므로, 값을 바꾸고 재시작하면 지정하지 않은 모든 그룹에 적용된다.
- 설정 API에서 `missionSlots`를 보내면 전체 교체이므로, 서비스는 해당 그룹의 행을 지우고 다시 넣는다. `daily_mission_count`를 줄이면 범위 밖 `slot_no` 행은 함께 지운다.

**`missions`**

| 컬럼 | 변경 | 타입 | NULL | 설명 |
|---|---|---|---|---|
| `template` | 추가 | `VARCHAR(40)` | NOT NULL | 틀 코드 (`PHOTO_NOW`, `TEXT_ACROSTIC` 등). 코드값 검증은 서비스에서 수행 (DB ENUM/CHECK 사용 안 함 — 틀이 늘 때마다 마이그레이션이 필요해지므로) |
| `params` | 추가 | `JSON` | NOT NULL | 틀별 빈칸 값. 빈칸이 없는 틀은 `{}`. 대상 지정 틀은 `targetUserId` 포함 |
| `slot_no` | 추가 | `TINYINT UNSIGNED` | NOT NULL, DEFAULT 1 | 그날 몇 번째 미션인지 (1부터) |
| `published_at` | 추가 | `DATETIME` | NOT NULL | 실제 발행 시각 (발행 시점의 유효 시각을 고정) |
| `deadline_at` | 추가 | `DATETIME` | NOT NULL | 마감 시각. `is_late` 판정 기준 |
| `(group_id, mission_date, slot_no)` | UNIQUE 추가 | - | - | 그룹·날짜·슬롯당 미션 1개 (중복 발행 방지). 제약명 제안: `uk_missions_group_date_slot` |

- `mission_date`는 `published_at`의 날짜다. 마감이 자정을 넘기는 경우는 미정이다 (`MISSIONS_API.md` §11).

**`submissions`**

| 컬럼 | 변경 | 타입 | NULL | 설명 |
|---|---|---|---|---|
| `media_url` | 처음부터 `media_url`로 정의, NULL 허용 | `VARCHAR(500)` | NULL | 글 제출은 파일이 없음 |
| `media_type` | 추가 | `VARCHAR(10)` | NULL | `IMAGE` (음성 제거로 `AUDIO`는 더 이상 저장하지 않음). `media_url`이 있을 때만 값이 있음 |
| `number_value` | 추가 | `TINYINT UNSIGNED` | NULL | 별점(1~5). 집계할 수 있게 컬럼으로 둔다 (슬라이더 위치 0~100은 2026-10-19 슬라이더 삭제로 새로 쓰지 않음) |
| `choice_value` | 추가 | `CHAR(1)` | NULL | 밸런스 게임 선택 `A` / `B`. 비율을 집계하므로 컬럼으로 둔다 |
| `answer_data` | 추가 | `JSON` | NULL | 집계하지 않는 나머지 답. 글 본문(`{"text":"..."}`: 삼행시 3줄, 한 단어, 한 줄 후기, 빈칸 채우기), 다수결 예측의 예측값(`{"guess":70}`), 2차 틀의 구조적인 답. 모양은 틀마다 `MISSIONS_API.md`에서 정의하고 서비스가 검증한다 |
| `answer_text` | 추가 | `VARCHAR(100)` | NULL | **미사용(잔재).** 정답 맞히기의 대표 정답 용도였으나 음성 제거로 쓰는 틀이 없음 |
| `answer_aliases` | 추가 | `JSON` | NULL | **미사용(잔재).** 정답 맞히기의 별칭 배열 용도였으나 음성 제거로 쓰는 틀이 없음 |
| `caption` | 변경 없음 | `TEXT` | NULL | 보조 설명. 길이 제한(200자)은 서비스에서 수행 |
| `(mission_id, user_id)` | UNIQUE 추가 | - | - | 미션당 1인 1회. 제약명 제안: `uk_submissions_mission_user` |

**제출 답 저장 방식 (하이브리드)** — V1에 반영된 결정.

기존 설계의 `text_value`, `guess_value` 컬럼은 만들지 않고 `answer_data JSON` 하나로 합친다. `number_value`, `choice_value`는 컬럼으로 둔다.

| 구분 | 저장 위치 | 기준 |
|---|---|---|
| 집계·필터에 쓰는 값 | 컬럼 (`number_value`, `choice_value`) | `AVG`, `GROUP BY`, `WHERE`가 SQL 한 줄로 끝나고 DB가 타입을 보장 |
| 보여주기만 하는 값, 틀마다 모양이 다른 값 | JSON (`answer_data`) | 새 틀이 생겨도 마이그레이션이 필요 없음 |

- **`answer_data` 예시:** 글 틀 `{"text":"퇴근길
..."}` (예전 다수결 예측 `{"guess":70}` 행이 남아 있을 수 있다 — 슬라이더는 2026-10-19 삭제). 키 이름과 필수 여부는 틀별로 정하고 서비스(`MissionTemplateValidator`)가 검증한다. DB는 JSON 유효성만 보장한다.
- **글 길이 제한(500자)** 은 컬럼 길이가 아니라 서비스 검증으로 한다.
- **승격 규칙:** `answer_data` 안의 키를 집계하거나 검색해야 하게 되면 그 키를 컬럼으로 승격하는 마이그레이션을 새로 만든다. 처음부터 집계 대상인 값은 JSON에 넣지 않는다.
- **MyBatis:** JSON 컬럼은 문자열로 읽고 쓰며(`missions.params`, `answer_aliases`와 같은 방식), 서비스에서 Jackson으로 변환하거나 공용 `JsonTypeHandler`를 쓴다.
- **`answer_text`, `answer_aliases`는 이 방식과 별개다.** 정답 맞히기(G 유형)의 정답용 별도 컬럼이었으나, 음성 제거로 현재는 쓰지 않는 잔재다.
- **API와의 관계:** 제출 요청 필드(`text`, `number`, `guess`, `choice`)는 `MISSIONS_API.md` 그대로이고 저장 위치만 다르다. `number`→`number_value`, `choice`→`choice_value`, `text`→`answer_data.text`, `guess`→`answer_data.guess`. 응답도 기존 필드명(`text`, `guess`)으로 내려주며, 서비스가 JSON에서 꺼내 채운다.

**`submission_guesses` (신규 테이블)** — 정답 시도 기록. **미사용(잔재):** 2026-10-12 음성 제거로 정답 맞히기가 폐기되어 쓰지 않지만 테이블은 유지한다.

| 컬럼 | 타입 | NULL | 설명 |
|---|---|---|---|
| `id` | `BIGINT AUTO_INCREMENT` | PK | |
| `submission_id` | `BIGINT` | NOT NULL | 대상 제출물. FK → `submissions.id` (제약명 제안: `fk_submission_guesses_submission`) |
| `user_id` | `BIGINT` | NOT NULL | 시도한 멤버. FK → `users.id` (제약명 제안: `fk_submission_guesses_user`) |
| `guess_text` | `VARCHAR(100)` | NOT NULL | 입력한 정답 원문 |
| `is_correct` | `BOOLEAN` | NOT NULL | 정답 여부 (서비스가 비교해서 저장) |
| `created_at` | `DATETIME` | NOT NULL, DEFAULT CURRENT_TIMESTAMP | 시도 시각 |
| `(submission_id, user_id)` | INDEX | - | 사용자별 시도 횟수 조회용. UNIQUE가 아님. 이름 제안: `idx_submission_guesses_submission_user` |

- 정답을 맞혔는지는 `is_correct = TRUE`인 행이 있는지로 판단한다.
- 시도 횟수 상한은 설정 `hawe.mission.guess-max-attempts`(초안 3)로 서비스가 검사한다 (DB 제약 아님). 동시에 겹친 요청이 상한을 한 번 더 넘길 수 있으나 영향이 작아 허용한다 (초안).

**마이그레이션 규칙**
- 이미 공유 DB(서버 등)에 적용된 `V*` 파일은 수정하지 않는다 (Flyway 체크섬 불일치). 변경은 새 `V5` 이후 파일로 한다. 초기 개발 단계에서 V1을 직접 고치고 DB를 재생성한 적이 있으므로, 공유 DB에는 baseline 정리 후 적용한다.
- 추가 인덱스는 필요 없다. `missions`의 UNIQUE 제약이 그룹별 날짜 조회의 인덱스 역할을 하고, `submissions`의 UNIQUE 제약이 피드 조회(`mission_id`)의 인덱스 역할을 하며, `user_id`와 `group_mission_slots.group_id`는 FK 인덱스가 있다.

---

### 디지털 배지·체인 테이블 (V5, V7~V10)

V5는 `user_badges`와 `users.featured_badge_code`, V6는 미션 밴딧, V7은 주소 매핑, V8은 발급 outbox, V9는 재시도·배포 추적, V10은 탈퇴 소각 outbox를 추가한다. 기존 적용 마이그레이션을 수정하지 않는다.

```mermaid
erDiagram
  USERS ||--o{ USER_BADGES : earns
  USERS ||--o| USER_CHAIN_ACCOUNTS : maps
  USER_BADGES ||--o| BADGE_MINT_JOBS : queues
  USER_BADGES {
    bigint id PK
    bigint user_id FK
    varchar badge_code
    varchar status
    datetime earned_at
    varchar token_id
    char tx_hash
    int chain_id
    datetime confirmed_at
    datetime created_at
    char contract_address
  }
  USER_CHAIN_ACCOUNTS {
    bigint user_id PK,FK
    char address UK
    datetime created_at
  }
  BADGE_MINT_JOBS {
    bigint id PK
    bigint user_badge_id FK,UK
    varchar status
    int attempts
    datetime next_attempt_at
    varchar last_error
    char tx_hash
    datetime sent_at
    datetime created_at
    datetime updated_at
    int dead_retries
  }
  CHAIN_BURN_JOBS {
    bigint id PK
    char address
    varchar status
    int attempts
    int empty_checks
    datetime next_attempt_at
    varchar last_error
    datetime created_at
    datetime updated_at
  }
```

| 테이블 | 컬럼·기본값·키 (마이그레이션 기준) |
|---|---|
| `user_badges` | id BIGINT AUTO_INCREMENT PK; user_id BIGINT NOT NULL FK users.id; badge_code VARCHAR(40), status VARCHAR(20), earned_at DATETIME 모두 NOT NULL. token_id VARCHAR(80), tx_hash CHAR(66), chain_id INT, confirmed_at DATETIME, contract_address CHAR(42)는 NULL 가능. created_at DATETIME NOT NULL DEFAULT current_timestamp(). UNIQUE(user_id,badge_code), INDEX(user_id,earned_at) |
| `users` 추가 컬럼 | featured_badge_code VARCHAR(40) NULL; 카탈로그 코드이며 FK 아님 |
| `user_chain_accounts` | user_id BIGINT PK/FK users.id; address CHAR(42) NOT NULL UNIQUE; created_at DATETIME NOT NULL DEFAULT current_timestamp(). 개인키·시드 없음 |
| `badge_mint_jobs` | id BIGINT AUTO_INCREMENT PK; user_badge_id BIGINT NOT NULL UNIQUE/FK user_badges.id; status VARCHAR(20) NOT NULL; attempts INT NOT NULL DEFAULT 0; next_attempt_at DATETIME NOT NULL; last_error VARCHAR(500), tx_hash CHAR(66), sent_at DATETIME는 NULL 가능; dead_retries INT NOT NULL DEFAULT 0. created_at/updated_at DATETIME NOT NULL DEFAULT current_timestamp(), updated_at ON UPDATE current_timestamp(). INDEX(status,next_attempt_at) |
| `chain_burn_jobs` | id BIGINT AUTO_INCREMENT PK; address CHAR(42), status VARCHAR(20), next_attempt_at DATETIME 모두 NOT NULL; attempts/empty_checks INT NOT NULL DEFAULT 0; last_error VARCHAR(500) NULL; created_at/updated_at는 위와 같은 기본값·자동 갱신. INDEX(status,next_attempt_at). address는 UNIQUE 아님. 사용자 식별 컬럼·FK·tx_hash 없음 |

위 테이블의 FK에는 ON DELETE CASCADE가 없다. 모두 InnoDB/utf8mb4_unicode_ci. 상태는 DB ENUM이 아닌 애플리케이션 값이다: 배지 `EARNED|MINTING|CONFIRMED|FAILED|ISSUED_OFFCHAIN`, 발급 잡 `PENDING|SENT|DONE|DEAD`, 소각 잡 `PENDING|DONE|DEAD`.

탈퇴는 `WithdrawService.withdraw`의 첫 사용자 행 `FOR UPDATE` 잠금 → 기존 그룹·제출·알림 정리 → 주소 조회 및 지연 소각 잡 생성 → badge_mint_jobs → user_badges → user_chain_accounts → users 삭제 순이다. 동일 트랜잭션이며 RPC는 없다. 사용자 X 잠금으로 새 매핑 INSERT의 FK S 잠금을 대기시키고, 첫 일반 읽기보다 먼저 잠가 기존 커밋 매핑을 스냅숏에 포함한다(MariaDB 1020 회피). 파일 삭제는 커밋 후다. 그룹 삭제는 사용자 배지에 영향 없다. 소각 잡은 체인 OFF여도 주소가 있으면 생성한다.

## 2. 서비스 컴포넌트

실제 클래스 기준(2026-12-17). 기능별 패키지 `com.sapphire.hawe.<기능>` 아래 `controller`/`service`/`dao`/`domain`/`dto` 로 나뉜다.

| 클래스 (패키지) | 책임 |
|---|---|
| `AuthService` (auth) | 회원가입·이메일 중복 확인·로그인(자체 인증), 비밀번호 해싱·변경, JWT 발급·검증(토큰 버전으로 다른 기기 로그아웃) |
| `ProfileService` (profile), `CharacterService` (character) | 기본 닉네임·프로필 사진, 프로필 캐릭터 |
| `WithdrawService` (withdraw) | 회원 탈퇴(그룹장 막기, 관련 데이터 삭제 순서, 커밋 뒤 파일 삭제) |
| `GroupService` (group) | 그룹 목록·생성·상세·설정(하루 미션 수, 슬롯별 시각) |
| `InviteService` (group) | 초대 코드 재발급(그룹장), 코드 미리보기(조회 시도 제한) |
| `MembershipService` (group) | 코드로 가입(정원 검사), 멤버 목록, 나가기(그룹장은 후임자 지정, 마지막 멤버면 그룹 삭제) |
| `GroupProfileService` (group) | 그룹 안에서만 쓰는 프로필(캐릭터·사진) |
| `GroupAccessGuard` (group) | 그룹 존재·멤버·그룹장 검사를 한 곳에서 (리팩터링 ①) |
| `MissionScheduler` · `MissionPublisher` (mission) | 매분 발행 시각이 된 슬롯을 찾아 발행: 틀 선택 → 문장 생성 → 검증 → 저장(`published_at`·`deadline_at` 고정) → 알림. 첫 미션 즉시 발행, 개발자 도구의 강제 발행·리롤 |
| `MissionTemplateSelector` (mission/domain) | 슬롯별 틀 선택(하루 내 매체 중복 방지, 하루 1개일 때 어제 매체 피하기, 후보 부족 시 완화, 관계별 선호 없음)과 대상 멤버 지정. 시드 기반 (`MISSIONS_API.md` §6-1) |
| `FallbackMissionGenerator` → `AiMissionGenerator` → `AnthropicClient` (mission) | AI 미션 문장 생성. 실패·꺼짐·실험 랜덤군이면 `PlaceholderMissionGenerator` 의 고정 문장. 입력은 `GroupContextBuilder`(관계·기념일·미션 단위 집계) |
| `GeneratedMissionValidator` (mission/domain) | AI 결과 재검증(길이·카테고리·빈칸·`[대상]`·금칙어·최근 미션과 유사도) |
| `MissionService` (mission) | 오늘 열린 미션 목록·단건·틀 목록 조회 |
| `ExperimentAssigner` · `ExperimentReportService` (mission) | AI vs 랜덤 주제 실험군 배정과 내부 리포트 (`EXPERIMENT_TOPIC.md`) |
| `SubmissionService` (submission) | 제출(틀별 필드 검증, 지각 판정, 중복 차단), 피드·상세 조회(잠금 규칙 423) |
| `MissionResultService` (submission) | 집계 틀(밸런스 게임 등)의 그룹 결과 |
| `TopicFitService` · `VisionClient` · `TopicFitJudge` (submission) | 사진-주제 적합도: 커밋 뒤 비동기로 비전 서비스 호출 → 판정 → `submission_ai_reviews` (`VISION_TOPIC_FIT.md`) |
| `MascotService` (mascot) | AI 마스코트 "별이"의 반응·댓글(사진 점수, 그림 추측). 그룹 멤버가 아니고 알림을 만들지 않는다 |
| `CommentService` · `ReactionService` (comment, reaction) | 댓글(멘션·사진 첨부·삭제), 스티커 반응 토글·집계 |
| `PokeService` (poke) | 콕찌르기(같은 미션·같은 사람에게 종류별 한 번, 이미 낸 사람에게는 불가) → 알림 |
| `NotificationService` (notification) | 앱 안 알림 생성·목록·읽음 처리. 원격 푸시 발송은 없음 |
| `CalendarService` (calendar) | 그룹별 월간 달력(도장)과 내 활동 요약(`/api/me/stats`) |
| `GroupInsightService` (insight) | 그룹 월간 인사이트 계산(Nori 형태소 분석)과 `group_insights` 캐시 (`GROUP_INSIGHTS.md`) |
| `MissionSearchService` · `QueryExpander` (search) | 지난 미션 검색(Nori 낱말 매칭 + LLM 검색어 확장, 권한 필터) |
| `FileStorage` (global/storage) | 이미지 저장·URL 만들기. `LocalFileStorage`(개발) / `S3FileStorage`(운영, 비공개 버킷 + 짧은 서명 URL). 그룹 삭제·탈퇴 때 `FileCleanup` 이 커밋 뒤 파일을 지운다 |
| `BadgeEvaluationService` · `BadgeAwardService` · `BadgeSweepJob` · `BadgeBackfillService` (badge) | 업적 판정(제출 이벤트·매일 스윕·소급)과 수여, `BADGE_EARNED` 알림 (`BLOCKCHAIN_BADGES.md`) |
| `BadgeQueryService` · `BadgeMetadataService` (badge) | 내 배지·카탈로그(진행도)·대표 배지, 멤버 목록의 대표 배지, `tokenURI` 메타데이터·이미지 |
| `BadgeMintWorker` · `BadgeChainClient` · `UserChainAccountService` · `ChainBurnWorker` (badge) | 체인 발급 outbox(재시도·복구), 사용자별 익명 온체인 주소, 탈퇴 시 소각. `hawe.chain.enabled` 가 꺼져 있으면 체인에 쓰지 않는다 |
| `BanditStatsService` · `BanditApplyJob` · `BanditSampler` · `TemplatePolicyReportService` (mission) | 틀 선택 밴딧: 닫힌 미션 보상 반영(매일 03:00), Thompson Sampling 선택(기본 `random`), 정책 비교 리포트 (`EXPERIMENT_TEMPLATE_POLICY.md`) |
| `Dev*Service` (dev) | 개발자 도구(서버 시계·강제 발행·시드) — 운영에서는 막아야 함 (`API_DESIGN.md` §11) |
| ~~`GuessService`~~ | 폐기됨 (음성 제거로 정답 맞히기 없음, `MISSIONS_API.md` §4-1) |
| ~~`RecallService`~~ | 만들지 않음 (Qdrant 미도입, §5) |

---

### 배지 서비스 (구현됨)

| 컴포넌트 | 책임 |
|---|---|
| BadgeEvaluationService / BadgeRules | DB 활동 기준 판정·드라이런 |
| BadgeAwardService | 멱등 수여·체인 ON 시 잡 생성 |
| BadgeQueryService | 본인 목록·진행도·대표 배지·탐색기 링크 |
| BadgeMetadataService | 종류별 공개 JSON/SVG |
| BadgeBackfillService / BadgeSweepService | 소급/예약 판정, 소급 알림 기본 off |
| JsonRpcBadgeChainClient | Spring RestClient JSON-RPC, web3j crypto 서명 |
| UserChainAccountService / RandomAddressAllocator | 사용자별 무작위 주소; 개인키 보관 없음 |
| BadgeMintWorker / BadgeMintRecorder / BadgeChainEnableSweeper | 직렬 민팅·영수증·복구, 짧은 CAS 트랜잭션, 오프체인 전환 |
| BadgeBalanceMonitor | 잔액 캐시·중단/재개 히스테리시스 |
| ChainBurnWorker | 탈퇴 주소의 토큰 열거·소각·지연 빈 확인 |
| BadgeChainStatusService | RPC 없이 캐시와 DB 집계로 관리자 상태 |

## 3. API 엔드포인트

### 인증
- `POST /api/auth/register` — 회원가입 (`email`, `password`, `nickname`, `agreeTerms`, `agreePrivacy`)
- `POST /api/auth/email-check` — 이메일 중복 확인
- `POST /api/auth/login` — 로그인 (`email`, `password`) → JWT 발급
- `POST /api/auth/refresh` — 토큰 갱신
- `POST /api/auth/email-check` — 이메일 중복 확인
- `GET /api/me` — 내 계정 정보
- `GET /api/me/stats` — 활동 요약(완료 수·연속 참여·그룹 수 등)
- `PUT/PATCH /api/me/profile`, `PUT/DELETE /api/me/profile-image`, `PATCH /api/me/password`, `DELETE /api/me`(탈퇴) — 프로필·비밀번호·탈퇴

### 그룹
- `GET /api/groups` — 내 그룹 목록 (오늘 제출 여부 포함)
- `GET /api/groups/{groupId}` — 그룹 상세
- `POST /api/groups` — 그룹 생성 (`name`, 선택: `relationType`, COUPLE의 `startDate`, `dailyMissionCount`, `missionSlots`)
- `GET /api/groups/{groupId}/members` — 멤버 목록 + 이번 달 제출 횟수
- `PATCH /api/groups/{groupId}/settings` — 그룹명/관계(`relationType`)/COUPLE 시작일(`startDate`)/하루 미션 수/슬롯별 시각 변경
- `GET /api/invites/{code}` — 6자리 코드로 그룹 미리보기
- `POST /api/groups/join` — 코드로 그룹 참여
- `POST /api/groups/{groupId}/invite-code` — 초대 코드 재발급
- `GET /api/groups/{groupId}` — 그룹 상세
- `DELETE /api/groups/{groupId}/members/me` — 그룹 나가기(그룹장은 `successorUserId` 지정, 마지막 멤버는 그룹 삭제)
- `PUT /api/groups/{groupId}/members/me/profile`, `PUT /…/profile-image`, `DELETE /…/profile` — 그룹 내 닉네임·캐릭터·사진

### 미션 & 제출 (상세 명세: `docs/BACKEND/MISSIONS_API.md`)
- `GET /api/groups/{groupId}/missions/today` — 오늘 열린 미션 목록(슬롯 순서, 틀 `template` + 빈칸 `params` 포함) + 내 제출 여부 + 다음 발행 예정 시각
- `GET /api/missions/{missionId}` — 미션 단건
- `GET /api/mission-templates` — 틀 목록과 빈칸/제출 형식
- `POST /api/missions/{missionId}/submissions` — 미션 제출 (`multipart/form-data`: `file`, `text`, `number`, `choice`, `caption` 중 틀이 요구하는 필드만)
  - 개발/운영 환경 공통으로 서버가 파일을 직접 받음 (API 계약 동일)
  - 저장 위치만 환경별로 다름: 개발 환경은 로컬 디스크, 운영 환경은 서버가 S3 비공개 버킷에 올린다. 업로드는 항상 서버를 거치고(클라이언트용 업로드 서명 URL 없음), 내려받기 URL 만 짧게 유효한 서명 URL 이다
- `GET /api/missions/{missionId}/submissions` — 그룹 피드 (내가 제출했을 때만 200, 아니면 423 Locked)
- `GET /api/missions/{missionId}/result` — 집계 틀의 그룹 결과 (제출한 사람만, 집계 틀이 아니면 400)
- `GET /internal/experiments/topic` — AI 주제 vs 랜덤 주제 비교 리포트 (내부용, 헤더 `X-Admin-Token`, 틀리면 404. B9 — `EXPERIMENT_TOPIC.md`)
- ~~`POST /api/submissions/{id}/guesses`~~ — 폐기됨 (음성 제거로 정답 맞히기 틀 없음)

### 게시물 & 댓글
- `GET /api/submissions/{id}` — 게시물 상세 (미션에 제출한 사람만)
- `GET /api/submissions/{id}/comments` — 댓글 목록
- `POST /api/submissions/{id}/comments` — 댓글 작성 (`multipart/form-data`, `@멘션`, 사진 첨부)
- `DELETE /api/comments/{id}` — 댓글 삭제
- `POST /api/submissions/{id}/reactions` — 스티커 반응

### 재촉 기능
- `POST /api/groups/{groupId}/pokes` — 콕찌르기 (`toUserId`, `type`, 선택 `missionId` — 없으면 첫 슬롯의 현재 미션). 보내는 사람(`fromUserId`)은 인증 토큰에서 식별한다. `pokes.mission_id`는 현재 미션 FK이며 `(from_user_id, to_user_id, mission_id, type)`에 UNIQUE 제약을 둔다. 응답은 `missionId`를 포함하고 현재 미션의 `members[].pokedByMe`는 요청자가 보낸 종류를 표시한다.  `type`은 `poke`만 허용한다. 알림은 커밋 후 이벤트로 기록한다.

### 기록 (그룹별)
- `GET /api/groups/{groupId}/calendar?month=2026-09` — 그룹 달력(날짜별 미션 도장). 그룹별 달력으로 결정 (`CONTRACT_DECISIONS.md` §9)
- `GET /api/groups/{groupId}/insights?month=2026-09` — 월간 인사이트 (`202 GENERATING` / `200 READY`)

### 알림
- `GET /api/notifications` — 모든 그룹의 내 알림 목록 (`topic`의 `fromUser`는 NULL)
- `GET /api/notifications/unread-count` — 안 읽은 알림 개수
- `PATCH /api/notifications/{id}/read` — 읽음 처리
- `PATCH /api/notifications/read-all` — 전체 읽음 처리

### 캐릭터
- `GET /api/characters` — 선택 가능한 캐릭터 목록
- `PATCH /api/me/character` — 프로필 캐릭터 변경

### 그룹 월간 요약
- `GET /api/groups/{groupId}/insights?month=YYYY-MM` — 월간 요약 (캐시 생성 중이면 202). 상세는 `GROUP_INSIGHTS.md`

### 지난 미션 검색
- `GET /api/search/missions?q=&groupId=&limit=` — 내 그룹의 지난 미션 검색 (`API_DESIGN.md` §10)

### 개발자 도구
- `/api/dev/**` — 서버 시계·강제 발행·시드 등 개발·시연용 (`API_DESIGN.md` §11, 운영에서는 막아야 함)

---

### 그룹 인사이트 캐시 (`group_insights`)

`(group_id, month)` 마다 한 행이며 상태는 `GENERATING`·`READY`·`FAILED` 다. 구조화된 JSON 결과, 생성·만료 시각, 시도 횟수, 수정 시각(5분 넘게 멈춘 생성 작업을 되살리는 데 씀)을 둔다. `groups` 를 참조하고 그룹을 지울 때 먼저 지운다. 결과는 다음 달 2일까지 유효하고, 그 뒤에는 그 달의 미션이 모두 닫혔을 때만 영구 결과가 된다. 자세한 내용은 [GROUP_INSIGHTS.md](GROUP_INSIGHTS.md).

### 디지털 배지

인증 사용자: `GET /api/me/badges`, `GET /api/badges/catalog`, `PUT /api/me/badges/featured`(204). 공개: `GET /badges/meta/{CODE}.json`, `GET /badges/img/{imageKey}.svg`. 관리자 토큰: `POST /internal/badges/backfill`, `GET /internal/badges/chain-status`. 필드·상태·오류는 [API_DESIGN.md](API_DESIGN.md)의 디지털 배지 절 참조. 사용자 주소는 API에 포함하지 않는다.

## 4. 비동기·스케줄 처리
- **Spring `@Scheduled`** (`MissionScheduler`, 서울 시각 매분) → 모든 그룹에 `MissionPublisher.publishIfDue(groupId, now)` 호출. 발행 시각(지정이 없으면 설정 파일의 기본 발행 시각)이 지났고 그 슬롯의 오늘 미션이 없으면 발행한다. (처음 설계는 EventBridge Scheduler 였으나 단일 서버라 쓰지 않았다. 발행할 그룹만 고르는 개선은 `TODO_1/2번_우준/B13`, 미착수)
  - 같은 그룹·날짜·슬롯의 미션이 이미 있으면 중단 → 서버가 틀 선택 → LLM으로 `{content, category, params}` 생성 → 서버 검증(`MissionTemplateValidator`) → 대상 지정 틀이면 멤버 1명 무작위 선택 → 저장(`published_at`, `deadline_at` 고정) → `topic` 알림
  - LLM 실패/검증 실패가 반복되면 예비 미션으로 대체 (상세: `docs/BACKEND/MISSIONS_API.md` §6)
- 미션 발행/댓글/멘션/콕찌르기 커밋 뒤 `NotificationService`가 앱 안 알림을 `NOTIFICATIONS` 테이블에 기록한다. 원격 푸시(FCM·APNs) 발송은 구현하지 않았다.
- 제출 커밋 뒤(`SubmissionCreatedEvent`, AFTER_COMMIT) 비동기 실행기(`AsyncConfig`)에서 사진 적합도 판정(`TopicFitReviewListener`)과 별이 반응·댓글(`MascotListener`)이 돈다. 실패해도 제출은 영향을 받지 않는다.
- 그룹 인사이트는 요청 때 캐시가 없으면 비동기로 만들고(202), 매달 1일 00:10 에 `InsightScheduler` 가 지난달 것을 미리 만든다.
- `SubmissionRecordedEvent` AFTER_COMMIT → `badgeExecutor`(core 1/max 2/queue 100)에서 판정한다. `hawe.badge.enabled`와 `dry-run`은 제출 이벤트 수여를 끄지 않는다.
- `BadgeSweepJob`의 기본 크론은 `hawe.badge.sweep-cron=0 30 3 * * *`, Asia/Seoul. enabled/dry-run은 예약 판정용이다.
- 기본 `taskScheduler`는 단일 `scheduling-` 스레드. 발급은 별도 단일 `badgeMintScheduler`의 `badge-mint-` 스레드로 poll-interval=15s, initial-delay=30s. 동기화한 processOnce에서 스위퍼·SENT·PENDING·소각을 직렬 처리한다. RPC는 트랜잭션 밖, CAS 기록만 짧은 트랜잭션이다. 별도 소각 스케줄은 없다.
- 밴딧 통계는 `BanditApplyJob` 이 매일 03:00(`hawe.bandit.apply-cron`)에 닫힌 미션의 보상을 반영한다(`hawe.bandit.enabled`, 기본 꺼짐).

## 5. Qdrant(VectorDB) 활용 (선택 기능 — 미도입)

> 최종 상태: 도입하지 않았다. 지난 미션 검색은 벡터 DB 없이 Nori 낱말 매칭 + LLM 검색어 확장으로 구현했다(`API_DESIGN.md` §10). 아래는 처음 아이디어 기록이다.

- 제출 캡션을 임베딩하여 저장
- "1년 전 오늘과 비슷한 감정의 글" 같은 회고형 기능에 활용 가능 (마이페이지 확장 아이디어)
- 초기 MVP에는 필수 아님 — 위 API에는 포함하지 않음, 추후 `RecallService`로 별도 확장
