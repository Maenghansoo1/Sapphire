# HA'WE 가이드 — DB · 서버 · 테스트 · AI 한 번에 이해하기

작성 2026-11-30. 이 저장소의 **실제 코드와 문서**(`src/`, `ml/`, `docs/`)를 읽고 정리했습니다.
처음 보는 사람이 "이 프로젝트가 어떻게 돌아가는지" 감을 잡는 것이 목표입니다. 세부 규칙은 각 절 끝의 원문 문서를 보세요.

> 💡 **용어 표시 규칙**: 처음 나오는 어려운 말은 `용어(설명)` 처럼 괄호로 풀어 쓰고, 맨 끝 [§6 용어 사전](#6-용어-사전)에도 모아 두었습니다.

---

## 0. 한눈에 보는 전체 그림

**HA'WE(하위)** = 그룹마다 매일 미션이 열리고, **내가 먼저 답해야 그룹원들의 답을 볼 수 있는** 모바일 앱.

```
 ┌──────────────┐   HTTP + JSON    ┌─────────────────────────────┐    SQL    ┌──────────┐
 │ 앱 (Android/  │ ───────────────▶ │  Spring Boot 서버 (Java 25)   │ ────────▶ │ MariaDB  │
 │  iOS)         │ ◀─────────────── │  src/main/java/.../hawe      │ ◀──────── │ (DB)     │
 │ · 그림 AI(CNN)│                   └──┬──────────┬──────────┬────┘           └──────────┘
 │ · 얼굴 블러   │                      │          │          │
 └──────────────┘          사진 파일 저장 │  미션 문장 │  사진 점수 │
                          (로컬 디스크/S3)│  생성      │  계산      │
                                         ▼          ▼          ▼
                                    ┌────────┐ ┌──────────┐ ┌──────────────────┐
                                    │ 파일    │ │Claude API│ │ 비전 서비스(Python)│
                                    │ 저장소  │ │(외부 LLM)│ │ ml/vision-service │
                                    └────────┘ └──────────┘ └──────────────────┘
```


| 조각     | 위치                                                   | 한 줄 설명                        |
| ------ | ---------------------------------------------------- | ----------------------------- |
| 서버     | `src/main/java/com/sapphire/hawe/`                   | 모든 규칙(잠금·도장·발행)을 판정하는 두뇌      |
| DB 스키마 | `src/main/resources/db/migration/V1~V6__*.sql`       | 테이블 정의. Flyway가 순서대로 실행       |
| 서버 테스트 | `src/test/java/...`                                  | JUnit 테스트 약 490개              |
| AI/ML  | `ml/quickdraw`, `ml/vision-service`, `ml/bandit-sim` | 그림 모델 학습, 사진 점수 서비스, 밴딧 시뮬레이터 |
| 앱      | `android/`, `ios/`                                   | 화면 (이 문서 범위 밖)                |


**핵심 규칙 4개** (서버 코드 곳곳에 나옵니다)

1. **잠금**: 그 미션에 내가 제출하지 않았으면 그룹원 답을 못 본다 → `423 Locked`(`FEED_LOCKED`).
2. **도장**: "참잘했어요/지각/벌점"은 DB에 저장하지 않고, 볼 때마다 제출 기록으로 **계산**한다.
3. **발행**: 그룹이 정한 시각에 스케줄러가 미션을 자동으로 연다. 문장은 AI가 만들고, 실패하면 고정 문장을 쓴다.
4. **AI는 사용자 내용을 외부로 보내지 않는다**: 이름·글·사진·댓글은 Claude API에 보내지 않는다.

---

## 1. DB (데이터베이스)

### 1.1 먼저 알아둘 개념


| 용어                        | 쉬운 설명                                                           | 이 프로젝트 예                                 |
| ------------------------- | --------------------------------------------------------------- | ---------------------------------------- |
| **테이블**                   | 엑셀 시트 한 장. 행(row) = 데이터 한 건, 열(column) = 항목                     | `users` 한 행 = 회원 한 명                     |
| **PK**(Primary Key, 기본 키) | 행마다 겹치지 않는 번호표                                                  | 모든 테이블의 `id` (자동 증가)                     |
| **FK**(Foreign Key, 외래 키) | "다른 테이블의 이 행을 가리킨다"는 연결선. 없는 대상을 가리키면 DB가 거부                    | `submissions.mission_id → missions.id`   |
| **UNIQUE 제약**             | 이 조합은 두 번 들어갈 수 없다                                              | 한 미션에 한 사람은 한 번만 제출                      |
| **인덱스**                   | 책의 색인. 검색을 빠르게                                                  | `idx_notifications_inbox`                |
| **JSON 컬럼**               | 한 칸에 `{"key":"value"}` 형식 묶음을 저장                                | `missions.params` (틀마다 다른 빈칸 값)          |
| **마이그레이션 / Flyway**       | DB 구조 변경 이력을 `V1, V2…` 파일로 남기고, 서버가 켜질 때 아직 안 한 것만 자동 실행해 주는 도구 | `V5__user_badges.sql` = 배지 테이블 추가        |
| **MariaDB**               | MySQL 계열의 무료 관계형 DB                                             | 운영은 AWS RDS(MySQL) 문서 있음 (`docs/INFRA/`) |


### 1.2 데이터의 흐름

```
users ──가입──▶ group_members ◀── groups ──(하루 N개)──▶ missions ──▶ submissions ──▶ comments / reactions
  │                                  │                     │              │
  │                                  └─ group_mission_slots │              └─ submission_ai_reviews (사진 AI 점수)
  └─ characters (프로필 캐릭터)                              └─ pokes (콕찌르기)        user_badges (배지)
                                                                notifications (알림)    group_insights (월간 통계 캐시)
```

### 1.3 테이블별 설명

**사람과 그룹**


| 테이블                   | 역할                                                                      | 기억할 컬럼                                                                                                                                                                        |
| --------------------- | ----------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `users`               | 회원                                                                      | `email`(UNIQUE), `password_hash`(비밀번호 원문이 아니라 **해시**(되돌릴 수 없게 변환한 값)), `token_version`(비밀번호 바꾸면 +1 → 옛 로그인 토큰 무효), `is_ai`(AI 마스코트 "별이" 계정이면 1), `featured_badge_code`(대표 배지) |
| `characters`          | 프로필 캐릭터 7종 (몽실이, 감자…)                                                   | `svg_key` = 앱이 그림을 찾는 이름                                                                                                                                                      |
| `groups`              | 그룹                                                                      | `invite_code`(6자리, UNIQUE), `relation_type`(연인/가족/친구/웬수/그저그런사이), `daily_mission_count`(하루 미션 수 1\~5), `start_date`(연인 시작일 → 100일 계산)                                          |
| `group_members`       | 누가 어느 그룹에 있는지 (**다대다 연결 테이블**: 한 사람이 여러 그룹, 한 그룹에 여러 사람)                | `role`(OWNER/MEMBER), `*_override`(그룹 안에서만 쓰는 닉네임·캐릭터·사진), UNIQUE(`group_id`,`user_id`)                                                                                       |
| `group_mission_slots` | 슬롯(하루 N개 중 몇 번째 미션)별 발행·마감 시각. **바꾼 슬롯만** 저장, 나머지는 설정 기본값(09:00\~23:00) |                                                                                                                                                                               |


**미션과 제출**


| 테이블                     | 역할                                       | 기억할 컬럼                                                                                                                                                                                                                                                                                                            |
| ----------------------- | ---------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `missions`              | 그날의 미션                                   | `template`(틀 코드, 예 `TEXT_ACROSTIC`=삼행시), `params`(JSON 빈칸 값, 예 `{"word":"퇴근길"}`), `slot_no`, `published_at`/`deadline_at`(열릴 때 **고정 저장** → 나중에 설정 바꿔도 안 변함), `generation_source`(AI/AI\_FALLBACK/PLACEHOLDER), `experiment_arm`(실험 군), `template_policy`·`selection_prob`(밴딧용). UNIQUE(그룹,날짜,슬롯) = 같은 슬롯 중복 발행 방지 |
| `submissions`           | 제출물                                      | 틀에 따라 필요한 칸만 채움: `media_url`(사진/그림 파일 위치), `answer_data`(JSON 글), `number_value`(별점), `choice_value`(A/B), `is_late`(지각). UNIQUE(미션,사용자) = 중복 제출 방지                                                                                                                                                               |
| `submission_ai_reviews` | 사진 AI 점수 결과                              | `status`(PENDING/DONE/FAILED/SKIPPED), `fit_score`(0\~1), `badge`(`PERFECT_FIT`)                                                                                                                                                                                                                                  |
| `submission_guesses`    | 옛 "정답 맞히기" 기록 — **지금은 안 씀**(음성 기능 제거 잔재) |                                                                                                                                                                                                                                                                                                                   |


**소통**


| 테이블                | 역할                                                                   |
| ------------------ | -------------------------------------------------------------------- |
| `comments`         | 댓글(사진 첨부 가능). `ai_detail` = 별이가 단 댓글의 추가 정보(JSON)                    |
| `comment_mentions` | 댓글 속 `@멘션` 대상                                                        |
| `reactions`        | 스티커 반응. UNIQUE(제출물,사용자,스티커) → 같은 스티커 두 번 = 토글(취소)                    |
| `pokes`            | 콕찌르기. UNIQUE(보낸이,받는이,미션,종류) → 같은 미션에 한 번만                            |
| `notifications`    | 앱 안 알림함. `type` = topic(미션 도착)/poke/comment/mention/badge, `is_read` |


**기능 확장 테이블**


| 테이블                       | 역할                                                                              |
| ------------------------- | ------------------------------------------------------------------------------- |
| `user_badges`             | 받은 업적 배지. `status`(ISSUED\_OFFCHAIN 등), 블록체인용 `token_id`·`tx_hash` 자리(아직 비어 있음) |
| `group_insights`          | 그룹 월간 통계의 **캐시**(계산 결과를 잠시 저장해 두는 것). `payload`(JSON), `expires_at`             |
| `template_bandit_stats`   | 밴딧 AI가 틀별로 쌓는 점수(`alpha_real`, `beta_real`)                                     |
| `template_bandit_applied` | 이미 점수에 반영한 미션 목록(두 번 반영 방지)                                                     |


### 1.4 DB 설계에서 배울 점

- **"규칙을 DB가 한 번 더 지킨다"**: 서버가 "이미 냈나?"를 확인해도, 동시에 두 요청이 오면 둘 다 통과할 수 있습니다(**경쟁 상태**, race condition). 그래서 UNIQUE 제약을 걸고, 서버는 `DuplicateKeyException`을 잡아 `ALREADY_SUBMITTED`로 바꿉니다 (`SubmissionService.submit`).
- **저장하지 않고 계산하기**: 도장(`calendar/domain/Stamp.java`)은 `submissions` 존재 여부·지각 여부·마감 여부·가입 시점으로 매번 계산합니다. 저장값이 없으니 "데이터가 서로 안 맞는" 문제가 생기지 않습니다.
- **시간대 통일**: DB 접속 시 `time_zone='+09:00'`, 서버도 `SeoulTime` 유틸로 한국 시간만 씁니다.

> 원문: `docs/BACKEND/BACKEND_DB.md`, `src/main/resources/db/migration/`

---

## 2. 서버

### 2.1 기술 스택 용어


| 이름                          | 무엇                                                                                        | 비유                    |
| --------------------------- | ----------------------------------------------------------------------------------------- | --------------------- |
| **Spring Boot** (4.1.1)     | Java로 웹 서버를 쉽게 만드는 프레임워크                                                                  | 가게 건물과 설비 일체          |
| **REST API**                | `GET /api/groups` 처럼 "주소 + 동사(GET 조회/POST 생성/PATCH 수정/DELETE 삭제)"로 기능을 부르는 약속             | 메뉴판                   |
| **JSON**                    | `{"email":"a@b.com"}` 같은 데이터 형식                                                           | 주문서 양식                |
| **MyBatis**                 | Java 메서드에 SQL을 직접 붙여 DB를 부르는 도구. 이 프로젝트는 `@Select("SELECT ...")` 처럼 **어노테이션에 SQL을 적는** 방식 | 창고 담당자                |
| **JWT**                     | 로그인하면 받는 "서명된 출입증" 문자열. 서버는 세션을 저장하지 않고 출입증 서명만 검사(**stateless**)                         | 놀이공원 손목밴드             |
| **Bean / 의존성 주입(DI)**       | Spring이 객체를 만들어 생성자에 꽂아 주는 것. `AuthService(UserMapper userMapper, ...)`                   | 필요한 도구를 매니저가 자리로 가져다줌 |
| **어노테이션**                   | `@Service`, `@Transactional` 처럼 코드에 붙이는 표식. Spring이 보고 동작을 추가                             | 포스트잇 지시문              |
| **트랜잭션** (`@Transactional`) | 여러 DB 작업을 "전부 성공 아니면 전부 취소"로 묶는 것                                                         | 계좌이체(빼기+더하기 동시)       |


### 2.2 요청 한 번의 여행 — 로그인 예시

```
앱: POST /api/auth/login  {"email":"a@b.com","password":"..."}
 │
 ├─▶ JwtAuthenticationFilter   (global/security) 출입증 검사. /api/auth 는 검사 생략
 ├─▶ AuthController.login      (controller) JSON → LoginRequest(dto) 로 받고 @Valid 로 빈칸 검사
 ├─▶ AuthService.login         (service) 이메일로 사용자 찾기 → 비밀번호 해시 비교 → 토큰 2개 발급
 ├─▶ UserMapper.findByEmail    (dao) SELECT ... FROM users WHERE email = ?
 │      └─ 결과를 User(domain) 객체에 담아 돌려줌
 └─◀ TokenResponse(dto)  {"accessToken":"...","refreshToken":"..."}

실패하면: service 가 throw new BusinessException(AuthErrorCode.INVALID_CREDENTIALS)
        → GlobalExceptionHandler 가 잡아서 401 {"code":"INVALID_CREDENTIALS","message":"이메일 또는 비밀번호가..."}
```

### 2.3 다섯 계층의 역할 (모든 기능 공통)

코드는 **기능별 폴더**(`auth`, `group`, `mission` …) 안에 항상 같은 5개 하위 폴더를 둡니다.


| 폴더           | 역할             | 식당 비유        | 하는 일 / 하지 않는 일                                                                                  |
| ------------ | -------------- | ------------ | ----------------------------------------------------------------------------------------------- |
| `controller` | API 주소와 메서드 연결 | 홀 직원 (주문 받기) | 주소·HTTP 메서드 정의, 요청 파싱, 로그인 사용자 ID 꺼내기, 서비스 호출. **규칙 판단은 하지 않음**                                 |
| `service`    | 업무 규칙          | 주방장 (요리 결정)  | "멤버인가? 제출했나? 마감됐나?" 판단, 트랜잭션, 이벤트 발행, 에러 코드 던지기. 기능별 `XxxErrorCode` enum도 여기                    |
| `dao`        | DB 접근          | 창고 담당        | MyBatis `XxxMapper` 인터페이스(SQL), 조회 결과를 담는 `XxxRow` 클래스. **규칙 판단 없이 SQL만**                       |
| `dto`        | 앱과 주고받는 데이터 모양 | 주문서·영수증      | `XxxRequest`(앱→서버, `@NotBlank` 같은 검증 포함), `XxxResponse`(서버→앱). 대부분 Java `record`(값만 담는 간단한 클래스) |
| `domain`     | 핵심 개념·순수 계산    | 레시피          | `User`, `Group` 같은 객체, `Stamp`·`StreakCalculator` 같은 **DB·스프링 없이 도는 계산**, 이벤트 객체(`XxxEvent`)    |


> 왜 나누나? 역할이 섞이지 않아야 고치기 쉽고 테스트하기 쉽습니다. 예를 들어 `domain`의 순수 계산은 DB 없이 1초 만에 테스트됩니다.

### 2.4 공통 인프라 `global/`

기능이 아니라 모든 기능이 같이 쓰는 도구 모음입니다.


| 폴더               | 내용                                                                                                                                                                                  |
| ---------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `security/`      | `SecurityConfig`(어떤 주소는 로그인 없이 허용할지), `JwtTokenProvider`(토큰 만들기·검사, access 30분 / refresh 14일), `JwtAuthenticationFilter`(요청마다 `Authorization: Bearer <토큰>` 검사 + `token_version` 비교) |
| `exception/`     | `BusinessException`(우리가 의도한 에러), `ErrorCode` 인터페이스, `GlobalExceptionHandler`(모든 에러를 `{code, message}` JSON으로 통일)                                                                    |
| `storage/`       | 파일 저장. `FileStorage` 인터페이스 하나에 구현 두 개: `LocalFileStorage`(개발, `./uploads`), `S3FileStorage`(운영, AWS S3). `FileTypeDetector`는 확장자가 아니라 **파일 앞부분 바이트**로 진짜 이미지인지 확인                   |
| `config/`        | `XxxProperties` = `application.properties`의 `hawe.*` 설정값을 객체로 받는 클래스. `AsyncConfig` = 백그라운드 작업용 스레드 풀 3개(vision/insight/badge)                                                      |
| `ratelimit/`     | `AttemptLimiter` — 초대 코드를 10분에 10번 넘게 틀리면 막기(무작위 대입 방지)                                                                                                                             |
| `time/`, `text/` | `SeoulTime`(한국 시간), `KoreanJosa`(받침에 따라 "이/가" 고르기)                                                                                                                                  |


### 2.5 이벤트 · 비동기 · 스케줄러 (여러 기능이 공통으로 쓰는 패턴)

이 세 가지를 알면 서버 코드 절반이 읽힙니다.

- **이벤트**: 서비스가 `events.publishEvent(new SubmissionCreatedEvent(...))` 로 "제출됐어!"라고 방송하면, 관심 있는 **리스너**(`XxxListener`)들이 각자 반응합니다. 제출 서비스는 알림·배지·AI 기능을 몰라도 됩니다 (**느슨한 결합**).
- **`@TransactionalEventListener(AFTER_COMMIT)`**: DB 저장이 **확정된 뒤에만** 리스너가 돈다. 저장이 취소되면 알림도 안 간다.
- **`@Async("visionExecutor")`**: 리스너를 **별도 스레드**에서 돌려, 느린 AI 호출이 앱 응답을 붙잡지 않게 한다.
- **`@Scheduled(cron = ...)`**: 정해진 시각에 자동 실행. cron 식 `"0 * * * * *"` = 매분 0초.


| 스케줄러               | 언제          | 하는 일                      |
| ------------------ | ----------- | ------------------------- |
| `MissionScheduler` | 매분          | 모든 그룹을 돌며 발행 시각이 된 미션을 연다 |
| `BanditApplyJob`   | 매일 03:00    | 닫힌 미션의 참여 결과를 밴딧 통계에 반영   |
| `BadgeSweepJob`    | 매일 03:30    | 연속 제출·월 개근 같은 "기간형" 배지 판정 |
| `InsightScheduler` | 매월 1일 00:10 | 지난달 그룹 인사이트 미리 계산         |


```
제출 저장(commit)
  ├─▶ BadgeEventListener      (badgeExecutor)  배지 판정
  ├─▶ TopicFitReviewListener  (visionExecutor) 사진 AI 점수 → submission_ai_reviews
  └─▶ MascotListener          (visionExecutor) 별이가 랜덤 스티커 / 점수 댓글 / 그림 추측 댓글
콕찌르기·댓글·미션 발행·배지 획득
  └─▶ NotificationListener                      notifications 행 추가
```

### 2.6 기능별 설명

각 기능에서 **controller / service / dao / dto / domain**이 실제로 무엇을 하는지 적었습니다. (`Row` = DB 조회 결과를 담는 그릇, `Event` = 이벤트 객체)

---

#### 🔐 `auth` — 회원가입·로그인·토큰

**API**: `POST /api/auth/register`, `/email-check`, `/login`, `/refresh`, `GET /api/me`, `PATCH /api/me/password`


| 계층         | 파일                                 | 역할                                                                                                  |
| ---------- | ---------------------------------- | --------------------------------------------------------------------------------------------------- |
| controller | `AuthController`                   | 가입·이메일 중복 확인·로그인·토큰 재발급 주소                                                                          |
|            | `MeController`                     | 내 정보 조회, 비밀번호 변경                                                                                    |
| service    | `AuthService`                      | 비밀번호를 BCrypt(일부러 느리게 만든 해시 방식)로 저장, 로그인 시 해시 비교, 토큰 발급. 비밀번호 변경 시 `token_version`+1 → 다른 기기 로그아웃 효과 |
|            | `AuthErrorCode`                    | `EMAIL_TAKEN`(409), `INVALID_CREDENTIALS`(401), `WRONG_CURRENT_PASSWORD`(400)                       |
| dao        | `UserMapper`                       | users 테이블 SELECT/INSERT/UPDATE                                                                      |
| dto        | `RegisterRequest`, `LoginRequest`… | 이메일은 받자마자 소문자·공백 제거(`LoginRequest` 생성자)                                                             |
| domain     | `User`                             | 회원 객체. **다른 기능도 이 `User`를 가져다 씀**(중복 정의 금지 규칙)                                                      |


> **access/refresh 토큰이 둘인 이유**: access(30분)는 매 요청에 쓰고 짧게 둬서 유출 피해를 줄입니다. 만료되면 refresh(14일)로 새 access를 받아 다시 로그인하지 않게 합니다.

#### 👤 `profile` · `character` — 내 프로필

- **profile** (`PATCH /api/me/profile`, `PUT/DELETE /api/me/profile-image`): 닉네임·프로필 사진 변경. dao가 없는 기능으로, `auth`의 `UserMapper`를 재사용합니다. 사진은 `FileStorage`로 저장하고 옛 파일은 지웁니다.
- **character** (`GET /api/characters`, `PATCH /api/me/character`): 캐릭터 목록(로그인 없이 볼 수 있음)과 내 캐릭터 선택. `domain/ProfileCharacter` = 캐릭터 한 종.

#### 👥 `group` — 그룹 만들기·초대·설정

**API**: `GET/POST /api/groups`, `GET /api/groups/{id}`, `PATCH .../settings`, `GET .../members`, `POST /api/groups/join`, `POST .../invite-code`(코드 재발급), `DELETE .../members/me`(나가기), `GET /api/invites/{code}`(가입 전 미리보기), `PUT .../members/me/profile`(그룹 안 프로필)


| 계층         | 파일                                                                                                                | 역할                                                                                                          |
| ---------- | ----------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------- |
| controller | `GroupController`, `InviteController`, `GroupProfileController`                                                   | 그룹 CRUD(생성·조회·수정·삭제), 초대 코드 미리보기, 그룹별 프로필                                                                   |
| service    | `GroupService`                                                                                                    | 정원(연인 2명, 나머지 최대 6명) 검사, 가입, 방장 나가기 시 후임자 지정, 하루 미션 수·슬롯 시각 변경, 그룹 생성 시 `GroupCreatedEvent` 발행 → 첫 미션 즉시 발행 |
|            | `GroupProfileService`                                                                                             | 그룹 안에서만 쓰는 닉네임·캐릭터·사진(`*_override` 컬럼)                                                                      |
|            | `InviteCodeGenerator`                                                                                             | 헷갈리는 글자를 뺀 6자리 코드 생성                                                                                        |
| dao        | `GroupMapper`, `GroupMemberMapper`, `GroupMissionSlotMapper` + `GroupSummaryRow` 등                                | 3개 테이블 담당                                                                                                   |
| dto        | `GroupCreateRequest`, `GroupSettingsUpdateRequest`, `MissionSlotRequest`, `JoinRequest`, `InvitePreviewResponse`… |                                                                                                             |
| domain     | `Group`, `GroupMember`, `GroupMissionSlot`, `GroupCreatedEvent`                                                   |                                                                                                             |


#### 🎯 `mission` — 미션 발행 (가장 큰 기능, AI가 가장 많이 들어감)

**API**: `GET /api/groups/{id}/missions/today`(오늘 미션들 + 멤버별 제출 여부), `GET /api/missions/{id}`, `GET /api/mission-templates`, `GET /internal/experiments/topic`(관리자 실험 리포트)

**발행 순서** (`MissionPublisher.publish`):

```
MissionScheduler(매분) ─▶ 슬롯마다 "발행 시각 지났고 아직 없나?"
   1. 틀 고르기   MissionTemplateSelector  (규칙: 같은 날 매체 겹치지 않기, 어제 매체 피하기)
                  └ 그 안에서 무작위 or 밴딧(TemplatePolicy → BanditSampler)
   2. 대상 지정   빈칸 채우기 등은 그룹원 한 명을 지목(targetUserId)
   3. 실험 군     ExperimentAssigner  (그룹,날짜)를 AI 군/랜덤 군으로 나눔
   4. 그룹 정보   GroupContextBuilder (관계, 기념일, 지난 참여율 — 숫자만)
   5. 문장 생성   FallbackMissionGenerator
                  ├ AiMissionGenerator → AnthropicClient → Claude API
                  │   └ GeneratedMissionValidator 로 재검사, 실패 시 재시도
                  └ 실패/꺼짐 → PlaceholderMissionGenerator (고정 문장)
   6. 저장        MissionMapper.insert  → MissionsPublishedEvent → 알림
```


| 계층         | 파일                                                                                                                                                                                                                      | 역할                                                                   |
| ---------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | -------------------------------------------------------------------- |
| controller | `MissionController`                                                                                                                                                                                                     | 오늘 미션·미션 상세·틀 목록                                                     |
|            | `ExperimentReportController`                                                                                                                                                                                            | `X-Admin-Token` 헤더가 맞을 때만 실험 리포트(틀리면 일부러 404)                        |
| service    | `MissionScheduler`, `MissionPublisher`, `MissionPublishListener`                                                                                                                                                        | 위 발행 흐름. 그룹 생성 직후 첫 미션 발행                                            |
|            | `MissionService`                                                                                                                                                                                                        | 오늘 미션 조회, 멤버별 제출·콕찌르기 상태 조립                                          |
|            | `MissionGenerator`(인터페이스) + `Ai…`/`Fallback…`/`Placeholder…`                                                                                                                                                            | 문장 생성기 3종 (**전략 패턴**: 같은 모양의 부품을 갈아 끼움)                              |
|            | `AnthropicClient`                                                                                                                                                                                                       | Claude API 직접 호출. "도구(tool)를 반드시 쓰게" 해서 답을 JSON으로 강제, 긴 시스템 프롬프트는 캐시 |
|            | `ExperimentAssigner`, `ExperimentReportService`                                                                                                                                                                         | B9 실험 배정·통계 리포트                                                      |
|            | `TemplatePolicy`, `BanditSampler`, `BanditStatsService`, `BanditRewardCalculator`, `BanditApplyJob`                                                                                                                     | 밴딧(§4.4)                                                             |
| dao        | `MissionMapper`, `ExperimentMapper`, `BanditMapper` + 여러 `Row`                                                                                                                                                          |                                                                      |
| dto        | `TodayMissionsResponse`, `MissionResponse`, `MissionMemberStatus`, `ExperimentReport`…                                                                                                                                  |                                                                      |
| domain     | `MissionTemplate`(틀 enum: 코드·매체·빈칸 정의), `MissionTemplateSelector`, `MissionTiming`(마감 시각 계산), `AnniversaryResolver`(D+100·주년), `GeneratedMissionValidator`, `ExperimentStats`(t분포·부트스트랩 등 통계를 직접 구현), `BanditArmStats`… | 대부분 순수 계산이라 단위 테스트가 촘촘함                                              |


#### 📮 `submission` — 제출과 피드(잠금 규칙)

**API**: `POST /api/missions/{id}/submissions`(multipart: 파일+글), `GET /api/missions/{id}/submissions`(피드), `GET /api/submissions/{id}`, `GET /api/missions/{id}/result`(밸런스 게임 집계)


| 계층         | 파일                                                                                           | 역할                                                                                                                                                                     |
| ---------- | -------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| controller | `SubmissionController`, `MissionResultController`                                            |                                                                                                                                                                        |
| service    | `SubmissionService`                                                                          | **제출**: 멤버인가 → 미션이 아직 열려 있나 → 이미 냈나 → 틀별 필드 검사(삼행시 글자 수, 별점 1\~5, 사진 10MB·진짜 이미지인지) → 파일 저장 → DB 저장(트랜잭션 실패 시 파일도 삭제) → 이벤트 2개 발행. **피드**: 내가 안 냈으면 `FEED_LOCKED`(423) |
|            | `MissionResultService`                                                                       | A/B 비율 집계(역시 제출해야 볼 수 있음)                                                                                                                                              |
|            | `TopicFitReviewListener` → `TopicFitService` → `VisionClient` → `TopicFitJudge`              | 사진 AI 점수(§4.2). 리스너가 비동기로 비전 서비스를 부르고, Judge가 임계값으로 "찰떡/칭찬/격려" 판정                                                                                                      |
| dao        | `SubmissionMapper`, `AiReviewMapper` + `SubmissionRow`, `SubmissionInsertRow`, `AiReviewRow` |                                                                                                                                                                        |
| dto        | `SubmissionResponse`, `MissionResultResponse`, `ReactionSummary`                             | AI 점수는 응답에서 **빠짐**(사용자에게 점수 비공개)                                                                                                                                       |
| domain     | `SubmissionCreatedEvent`(사진·그림 → AI용), `SubmissionRecordedEvent`(모든 제출 → 배지용)                |                                                                                                                                                                        |


#### 💬 `comment` · ❤️ `reaction` · 👉 `poke` — 소통


| 기능       | API                                                                    | 핵심 규칙 (service)                                                                                                      |
| -------- | ---------------------------------------------------------------------- | -------------------------------------------------------------------------------------------------------------------- |
| comment  | `POST/GET /api/submissions/{id}/comments`, `DELETE /api/comments/{id}` | 제출물을 볼 수 있는 사람만(잠금 규칙 재사용 `requireAccessible`). `@닉네임` → `comment_mentions`. 사진 첨부. `CommentCreatedEvent` → 댓글·멘션 알림 |
| reaction | `POST /api/submissions/{id}/reactions`                                 | 스티커 토글(있으면 지우고 없으면 추가). `domain/StickerType` = 스티커 종류 enum                                                           |
| poke     | `POST /api/groups/{id}/pokes`                                          | 같은 그룹, 아직 안 낸 사람에게만, 미션당 1번(`ALREADY_POKED` 409). `PokeSentEvent` → 알림                                               |


#### 🔔 `notification` — 알림함

**API**: `GET /api/notifications`(목록), `/unread-count`, `PATCH /{id}/read`, `/read-all`

- service: `NotificationListener`가 다른 기능의 이벤트(콕찌르기·댓글·미션 발행·배지)를 받아 `NotificationService`로 행을 저장. 자기 알림만 읽음 처리 가능.
- domain: `NotificationType` = `topic, poke, comment, mention, badge`.
- 참고: 휴대폰 **푸시**(SNS)는 설계만 있고, 지금은 앱 안 알림함입니다.

#### 📅 `calendar` — 그룹 달력과 내 통계

**API**: `GET /api/groups/{id}/calendar?month=`, `GET /api/me/stats`

- domain `Stamp.of(제출?, 지각?, 닫힘?, 열릴 때 멤버?)` → `GOOD` / `LATE` / `PENALTY` / 도장 없음. **이 한 줄 함수가 "도장 규칙" 전부**입니다.
- service `CalendarService`: 그 달 미션 목록과 내 제출을 dao로 가져와 날짜별로 도장을 계산, 마이페이지 통계(완료 수, 연속 일수, 틀별 수)도 만듦.

#### 🏅 `badge` — 업적 배지

**API**: `GET /api/me/badges`, `GET /api/badges/catalog`, `PUT /api/me/badges/featured`(대표 배지), `GET /badges/meta/{file}`·`/badges/img/{file}`(공개 메타데이터), `POST /internal/badges/backfill`(관리자)


| 계층      | 파일                                                                   | 역할                                                                                              |
| ------- | -------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------- |
| domain  | `BadgeCatalog`                                                       | 배지 13종 정의(첫 제출, 제출 10/50/100회, 7·30일 연속, 한 달 개근, 빠른 제출, 찰떡 사진 5회, 인기 게시물, 그룹 100일·1주년, 모든 틀 도전) |
|         | `BadgeRules`, `StreakCalculator`, `GroupMilestones`, `BadgeProgress` | "조건 달성했나?" 순수 계산                                                                                |
| service | `BadgeEventListener` → `BadgeEvaluationService`                      | 제출 직후 즉시 판정되는 배지(EVENT형)                                                                        |
|         | `BadgeSweepJob` → `BadgeSweepService`                                | 새벽에 판정하는 배지(SCHEDULED형: 연속, 개근…)                                                                |
|         | `BadgeAwardService`                                                  | 실제 지급(같은 배지는 UNIQUE로 한 번만), `BadgeAwardedEvent` → 알림                                            |
|         | `BadgeBackfillService`                                               | 기능 도입 전 기록까지 소급 지급                                                                              |
|         | `BadgeQueryService`, `BadgeMetadataService`                          | 조회, 블록체인 `tokenURI`용 JSON 메타데이터                                                                 |
| dao     | `BadgeMapper`, `UserActivityMapper`                                  | 배지 저장, 판정에 필요한 활동 기록 조회                                                                         |


> **블록체인 배지**: 설계(`docs/FEATURE/BLOCKCHAIN_BADGES.md`)상 배지를 양도 불가 토큰(SBT)으로 발급할 예정입니다. 현재 `hawe.chain.enabled=false`라 배지는 `ISSUED_OFFCHAIN`(DB에만 기록) 상태이고, 체인 발급 코드는 아직 없습니다(TODO_3 C단계).

#### 📊 `insight` — 그룹 월간 리포트

**API**: `GET /api/groups/{id}/insights?month=YYYY-MM`

- 처음 요청하면 **202 GENERATING**(만드는 중, 3초 뒤 다시)을 주고 `insightExecutor`에서 계산 → 다음 요청에 **200 READY**. 결과는 `group_insights`에 캐시.
- service: `InsightCalculator`(활동 지수 = 100×(0.6×참여율 + 0.2×정시율 + 0.2×상호작용)), `NoriKeywordExtractor`(한국어 글에서 명사 추출 → 자주 쓴 단어), `HighlightComposer`(칭찬 문구), `GroupInsightService`(캐시·만료 관리).
- 개인정보: 캐시에는 숫자와 사용자 ID만 저장, 글 원문은 저장하지 않음.

#### 🔎 `search` — 지난 미션 검색

**API**: `GET /api/search/missions?q=비오는날`

- domain: `MissionSearchText`(검색 대상 = **서버가 만든 미션 문장만**, 사용자 글은 제외), `TermMatcher`(점수 매기기), `SearchTerms`(낱말→가중치).
- service: `SearchTokenizer`(Nori 형태소 분석으로 낱말 자르기), `QueryExpander`(AI로 연관어 확장, §4.5), `MissionSearchService`(권한 필터: 내가 멤버인 그룹 + 이미 닫혔거나 내가 낸 미션만).

#### ⭐ `mascot` — AI 마스코트 "별이"

- `users.is_ai=1`인 가짜 사용자 "별이"가 제출물에 랜덤 스티커를 달고, 사진 점수 칭찬 댓글·그림 추측 댓글을 씁니다.
- service: `MascotListener`(제출 이벤트 수신), `MascotService`(`reactRandomly`, `commentPhotoScore`, `commentDrawGuess`). controller·dto가 없는 "뒤에서만 도는" 기능입니다.

#### 🚪 `withdraw` — 회원 탈퇴

**API**: `DELETE /api/me`

- FK 때문에 **자식 → 부모 순서**로 지워야 합니다(댓글·반응·AI 리뷰 → 제출 → 멤버십…). `WithdrawService`가 이 순서를 지키고, 파일은 DB 커밋이 성공한 **뒤에** 삭제합니다(`afterCommit`). 방장이면 후임자 처리를 `GroupService`에 맡깁니다.

#### 🛠️ `dev` — 개발·시연용 도구

**API**: `/api/dev/**` (시계 조작, 미션 강제 발행·다시 뽑기, 마감 당기기, 가짜 사용자 생성·대리 로그인, 시드 데이터…)

- 앱 개발자 메뉴에서 "내일로 시간 이동", "모두 제출시키기" 같은 시연을 하려고 만든 기능입니다. `DevClockService`가 가짜 현재 시각을 관리합니다. **운영 배포에서는 막아야 하는 영역**이라는 점을 기억하세요.

> 원문: `docs/BACKEND/API_DESIGN.md`(전체 API), `MISSIONS_API.md`(미션·제출 상세), `docs/BACKEND/postman/`(바로 호출해 볼 수 있는 Postman 모음)

---

## 3. 테스트 코드

### 3.1 테스트가 뭐고 왜 하나

테스트 = "이 입력이면 이 결과가 나와야 한다"를 코드로 적어 두고 자동으로 확인하는 것. 코드를 고쳤을 때 **예전 기능이 깨졌는지(회귀, regression)** 바로 알 수 있습니다.
위치는 `src/test/java/com/sapphire/hawe/` 이고, **본 코드와 똑같은 폴더 구조**(`auth/service/AuthServiceTests.java` ↔ `auth/service/AuthService.java`)입니다. JUnit 5 기준 `@Test` 약 **489개**.

### 3.2 네 가지 종류


| 종류               | 표시                                          | 무엇을 확인                                      | 속도      | 예                                                             |
| ---------------- | ------------------------------------------- | ------------------------------------------- | ------- | ------------------------------------------------------------- |
| ① 순수 단위 테스트      | 어노테이션 없음                                    | `domain`의 계산 함수                             | ⚡ 매우 빠름 | `StampTests`, `StreakCalculatorTests`, `ExperimentStatsTests` |
| ② Mockito 단위 테스트 | `@ExtendWith(MockitoExtension.class)`       | `service` 로직. DB 대신 **가짜(mock)** dao를 넣음    | ⚡ 빠름    | `PokeServiceTests`, `AuthServiceTests`                        |
| ③ DB 연동 테스트      | `@SpringBootTest` + `@Transactional`        | `dao`의 SQL이 진짜 DB에서 맞게 도는지, 여러 기능이 함께 맞물리는지 | 🐢 느림   | `UserMapperTests`, `SubmissionIntegrationTests`               |
| ④ API(컨트롤러) 테스트  | `@SpringBootTest` + `@AutoConfigureMockMvc` | 가짜 HTTP 요청을 보내 상태 코드·JSON 응답 확인             | 🐢 느림   | `PokeControllerTests`                                         |


**① 순수 단위** — 도장 규칙 전체를 6줄로 고정:

```java
@Test void missedClosedMissionIsPenalty() {
    assertEquals(Stamp.PENALTY, Stamp.of(false, false, true, true)); // 안 냄 + 닫힘 + 멤버였음 → 벌점
}
@Test void missionPublishedBeforeJoiningHasNoStamp() {
    assertNull(Stamp.of(false, false, true, false));                 // 가입 전 미션 → 도장 없음
}
```

**② Mockito** — `when(...).thenReturn(...)`으로 "DB가 이렇게 답한다고 치자"를 정하고, `verify(...)`로 "insert가 불렸나"를 확인:

```java
@Mock PokeMapper pokeMapper;           // 진짜 DB 대신 가짜
when(groupMemberMapper.existsByGroupIdAndUserId(11L, 7L)).thenReturn(true);
var response = service.sendPoke(7L, 11L, new PokeRequest(8L, "poke", null));
verify(pokeMapper).insert(saved.capture());   // 저장이 실제로 호출됐는지
```

**④ MockMvc** — 실제 앱처럼 요청하고 응답을 검사:

```java
mvc.perform(post("/api/groups/" + group + "/pokes")
        .header("Authorization", "Bearer " + token)
        .contentType("application/json").content(request(target, "poke")))
   .andExpect(status().isCreated())                         // 201
   .andExpect(jsonPath("$.type").value("poke"));
// 같은 요청 한 번 더 → 409 ALREADY_POKED
```

### 3.3 `@Transactional`이 테스트에 붙는 이유

테스트가 끝나면 **DB 변경을 자동으로 되돌립니다(롤백)**. 그래서 테스트끼리 데이터가 섞이지 않습니다. 테스트 데이터 이메일에 `UUID`를 붙이는 것도 같은 목적입니다.

### 3.4 테스트 폴더 지도 (무엇을 지키는지)


| 영역               | 대표 테스트                                                                                                                                                    | 지키는 규칙                                        |
| ---------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------- |
| auth             | `AuthServiceTests`, `RegisterRequestValidationTests`, `PasswordChangeControllerTests`                                                                     | 중복 이메일, 잘못된 비밀번호, 비번 변경 후 옛 토큰 무효             |
| global           | `JwtTokenProviderTests`, `GlobalExceptionHandlerTests`, `FileTypeDetectorTests`, `S3FileStorageTests`                                                     | 토큰 위조·만료, 에러 JSON 모양, 가짜 이미지 거부               |
| group            | `GroupServiceTests`, `InviteCodeControllerTests`, `GroupContractServiceTests`                                                                             | 정원, 초대 코드, 방장 나가기                             |
| mission          | `MissionTemplateSelectorTests`, `GeneratedMissionValidatorTests`, `AiMissionGeneratorTests`, `ExperimentStatsTests`, `MissionTemplateSelectorBanditTests` | 매체 순환, AI 결과 재검증, 통계 계산 정확도, 밴딧               |
| submission       | `SubmissionServiceTests`, `SubmissionIntegrationTests`, `TopicFitJudgeTests`                                                                              | 틀별 입력 검증, **잠금 규칙 423**, 사진 점수 임계값            |
| badge            | `BadgeRulesTests`, `StreakCalculatorTests`, `BadgeSweepIntegrationTests`                                                                                  | 배지 조건, 중복 지급 방지                               |
| insight / search | `InsightCalculatorTests`, `KeywordExtractorTests`, `MissionSearchServiceTests`, `QueryExpanderTests`                                                      | 활동 지수 공식, 형태소 추출, **검색 권한 필터**, AI 확장 실패 시 폴백 |
| notification     | `NotificationFlowTests`, `NotificationBadgeFlowTests`                                                                                                     | 이벤트 → 알림까지 이어지는 흐름                            |


### 3.5 실행 방법

```bash
./mvnw test                                  # 전체
./mvnw test -Dtest=StampTests                # 한 클래스만
```

- `src/test/resources`가 없어서 테스트도 `application.properties`를 그대로 씁니다. 즉 ③④ 테스트는 **로컬 MariaDB(`hawe` DB)와 `.env`의 `JWT_SECRET`, `DB_USERNAME`/`DB_PASSWORD`가 있어야** 돕니다. ①② 테스트는 DB 없이도 의미가 있습니다.
- Python 쪽도 테스트가 있습니다: `ml/quickdraw/tests`, `ml/vision-service/tests`, `ml/bandit-sim/tests` (`python -m pytest`).

---

## 4. AI

### 4.0 AI 지도 — 어디서, 무엇을


| #    | 기능        | 어떤 AI                          | 어디서 도나             | 결과가 바꾸는 것                   |
| ---- | --------- | ------------------------------ | ------------------ | --------------------------- |
| 1    | 미션 문장 생성  | **LLM**(대규모 언어 모델) Claude API  | 서버 → 외부 API        | 미션 문장                       |
| 2    | 사진-주제 적합도 | **CLIP**(사진과 글을 같은 공간에 놓는 모델)  | 서버 → 우리 Python 서비스 | 별이의 칭찬 댓글·찰떡 배지 (도장엔 영향 없음) |
| 3    | 그림 맞히기    | 직접 학습한 **CNN**(이미지 분류 신경망)     | **휴대폰 안**          | "AI가 맞혀볼게요" 재미 연출           |
| 4    | 미션 틀 선택   | **멀티 암드 밴딧**(통계적 학습)           | 서버 내부              | 어떤 틀이 더 자주 나올지              |
| 5    | 검색어 확장    | LLM                            | 서버 → 외부 API        | 검색 결과에 연관 미션 추가             |
| 6    | 얼굴 자동 블러  | ML Kit / Apple Vision (기기 내장)  | 휴대폰 안              | 업로드 전 얼굴 모자이크               |
| (참고) | 인사이트 단어   | Nori 형태소 분석기 (규칙 기반, 학습 모델 아님) | 서버 내부              | 월간 자주 쓴 단어                  |


**공통 원칙**: ① 외부 LLM에는 사용자 내용(이름·글·사진·댓글)을 보내지 않는다. ② AI가 실패해도 본 기능은 멈추지 않는다(**폴백**, fallback = 대체 수단). ③ AI는 제출을 점수로 벌주지 않는다(도장은 제출 여부만).

---

### 4.1 미션 문장 생성 (Claude API)

**원리**

1. 서버가 **틀을 먼저 정함**(예: 삼행시). AI는 그 틀 안에서 `{문장, 카테고리, 빈칸 값}`만 만듭니다.
2. AI에게 보내는 것: 날짜·요일, 그룹 관계, 틀과 빈칸 규칙, 최근 미션 문장(겹치지 않게), 기념일(D+100 등), 미션 단위 참여 숫자. 프롬프트(AI에게 주는 지시문)는 `src/main/resources/prompts/`.
3. `AnthropicClient`는 **tool use**(AI가 정해진 JSON 양식으로만 답하게 강제하는 기능)로 결과를 받고, 긴 지시문은 **프롬프트 캐시**로 비용을 줄입니다.
4. `GeneratedMissionValidator`가 다시 검사합니다(삼행시 제시어가 정확히 3글자인가, 형식이 맞나, 최근 미션과 겹치나). 실패하면 재시도, 계속 실패하거나 키가 없으면 고정 문장(`AI_FALLBACK`/`PLACEHOLDER`).
5. 기본값은 꺼짐(`HAWE_MISSION_AI_ENABLED=false`).

**평가 — B9 "AI 주제 vs 랜덤 주제" 실험** (`docs/BACKEND/EXPERIMENT_TOPIC.md`)

AI 문장이 정말 참여를 늘리는지 **A/B 테스트**(두 집단에 다른 처리를 해서 비교)로 잽니다.

- **배정**: `SHA-256(salt|그룹ID|날짜)`로 (그룹, 날짜)마다 AI 군/랜덤 군을 50:50으로 결정. 같은 입력이면 항상 같은 군(재현 가능). 사용자는 모름(**블라인드**).
- **틀은 두 군이 똑같이** 서버가 고르므로, 차이는 오직 "문장"에서만 납니다.
- **닫힌 미션만** 셉니다(아직 제출이 들어올 수 있는 미션은 숫자가 흔들리니까).


| 지표         | 산출 방법                                            |
| ---------- | ------------------------------------------------ |
| 참여율        | 제출 수 합 ÷ 대상 인원 합 (대상 = 미션이 열릴 때 그룹에 있던 사람)       |
| 마감 전 제출 비율 | 지각 아닌 제출 ÷ 제출                                    |
| 미션당 반응+댓글  | 반응·댓글 수 ÷ 미션 수                                   |
| 첫 제출까지 중앙값 | 미션이 열린 뒤 첫 제출까지 걸린 분의 **중앙값**(가운데 값, 극단값에 덜 흔들림) |



| 분석                 | 뜻                                                                       |
| ------------------ | ----------------------------------------------------------------------- |
| **그룹 안 비교 (주 지표)** | 그룹마다 "AI 날 참여율 − 랜덤 날 참여율"을 구해 평균. 원래 친한 그룹/안 친한 그룹 차이가 상쇄됨 (**대응 비교**) |
| 95% 신뢰구간 (t 분포)    | "진짜 차이가 이 범위 안에 있을 거라고 95% 확신"하는 구간. 0을 포함하면 "차이 있다고 말하기 어렵다"           |
| 부트스트랩 구간           | 데이터를 5,000번 복원 추출해 구간을 만드는 방법(그룹이 30개 미만일 때 보조)                         |
| 부호 검정              | AI 날이 높은 그룹 수 vs 낮은 그룹 수만 세는 단순한 검정                                     |
| Wilson 구간·z 검정     | 미션을 다 합친 비율 비교(참고용, 같은 그룹 미션끼리 닮아서 p가 과하게 작게 나옴)                        |
| ITT / per-protocol | ITT(배정대로 셈) = AI가 실패해 고정 문장이 나간 날도 AI 군. per-protocol = AI가 실제로 만든 날만   |
| `underpowered` 경고  | 그룹 5개 미만 또는 군당 미션 30개 미만이면 "표본이 작아 경향 이상 주장 금지"                         |


> **현재 상태**: 실험 코드·리포트는 구현됐지만 실제 사용자 데이터가 쌓이기 전이라 **효과 수치는 아직 없습니다**. 문서의 예시 수치(+42%p)는 테스트 데이터입니다.

---

### 4.2 사진-주제 적합도 (CLIP 비전 서비스)

**원리**

- **CLIP**은 사진과 문장을 각각 숫자 벡터(**임베딩**, 의미를 담은 숫자 목록)로 바꾸는데, 뜻이 비슷하면 벡터 방향이 비슷해지도록 학습된 모델입니다. 두 벡터의 방향 유사도 = **코사인 유사도**.
- 그냥 코사인 값은 범위가 좁아 해석이 어렵습니다. 그래서 **오늘 주제 1개 + 흔한 대조 주제(일상 72개, 또는 다른 색 10개)** 를 함께 놓고 "이 사진이 그중 오늘 주제일 확률"을 계산합니다:

  `fit = softmax(50 × 코사인(사진, [주제, 대조1, 대조2, …]))[주제]`

  (**softmax** = 점수 여러 개를 합이 1인 확률로 바꾸는 함수. 50은 차이를 키우는 배율로, 실험해서 정함)
- 아무 관련 없으면 기준값이 일상 ≈ 1/73 ≈ 0.014, 색 ≈ 1/11 ≈ 0.09 → **틀마다 임계값이 다릅니다.**
- 모델: 이미지 `clip-ViT-B-32` + 한국어 가능한 텍스트 `clip-ViT-B-32-multilingual-v1`. **ONNX fp16**(PyTorch 없이 돌리는 형식, 가중치 절반 크기)로 변환해 서비스 크기 2.3GB → 약 680MB. 판정이 바뀐 쌍 0개.
- 서버 흐름: 제출 커밋 → `TopicFitReviewListener`(비동기) → `POST /v1/topic-fit` → `TopicFitJudge`가 임계값 비교 → `submission_ai_reviews` 저장 → 별이가 0~100 환산 점수로 칭찬 댓글.

**평가 지표는 어떻게 만들었나** (`ml/vision-service/EVAL.md`, `eval.py`)

1. 팀원이 직접 찍은 사진 **177장**에 "맞는 주제" 이름표를 붙임.
2. 사진마다 "맞음" 짝과 같은 수의 "안 맞음" 짝(관련 없는 주제)을 자동 생성 → 짝 1,028개(1:1). "안 맞음"을 어떻게 뽑느냐에 따라 결과가 흔들려서 **5번 다르게 뽑아 합침**.
3. 모든 짝의 `fit`을 계산하고 임계값을 0~1 사이 1,000단계로 바꿔 가며 아래 지표를 계산.


| 지표                              | 뜻 (이 기능에 맞춰)                                                  |
| ------------------------------- | ------------------------------------------------------------- |
| **혼동행렬**                        | TP(맞는 사진에 배지 줌), FP(안 맞는데 줌 ❌), FN(맞는데 못 줌), TN(안 맞아서 안 줌)    |
| **정밀도**(precision) = TP÷(TP+FP) | 배지를 준 사진 중 진짜 맞는 비율. **엉뚱한 사진에 "찰떡!"이라 하면 신뢰가 깨지므로 이걸 먼저 지킴** |
| **재현율**(recall) = TP÷(TP+FN)    | 맞는 사진 중 배지를 받은 비율                                             |
| **ROC-AUC**                     | 임계값과 상관없이 "맞는 짝 점수가 안 맞는 짝보다 높을 확률". 0.5 = 동전 던지기, 1.0 = 완벽   |


**결과**


| 틀                     | ROC-AUC   | 찰떡 배지 (정밀도 ≥ 95%)                | 칭찬 한 줄 (정밀도 ≥ 85%)    |
| --------------------- | --------- | -------------------------------- | --------------------- |
| `PHOTO_NOW` (지금 이 순간) | **0.958** | 임계값 0.024 → 정밀도 95.1%, 재현율 71.5% | 0.017 → 86.4% / 90.1% |
| `PHOTO_COLOR` (색깔 사냥) | **0.959** | 0.132 → 95.0% / 72.2%            | 0.104 → 85.3% / 91.1% |


- **임계값 고르는 규칙**: "정밀도 목표를 지키는 것 중 **가장 낮은** 임계값" → 틀리지 않는 선에서 배지를 최대한 많이 줌.
- 이 값이 그대로 `application.properties`의 `hawe.vision.photo-now.perfect-threshold=0.024` 등이 됩니다.
- 지연: CPU 기준 p50 418ms, p95 835ms (**p50/p95** = 요청을 빠른 순으로 줄 세웠을 때 50%/95% 지점 시간).
- 한계: 사진이 적고, "안 맞음" 짝이 쉬운 편(비슷한 주제끼리 구분은 덜 측정), 얼굴 블러 사진은 평가에 없음.

---

### 4.3 그림 맞히기 (Quick, Draw! CNN — 휴대폰 안)

**원리**

- **데이터**: Google Quick, Draw! 데이터셋(사람들이 20초 안에 그린 낙서)에서 앱 주제와 겹치는 **50개 범주**(해, 고양이, 자동차…) × 30,000장 = 150만 장. **8:1:1**로 학습/검증/테스트 분리(검증 = 학습 중 성능 확인용, 테스트 = 마지막에 딱 한 번 보는 시험지).
- **전처리 일치**: 앱 그림과 학습 그림이 똑같은 방식으로 28×28 흑백 이미지가 되어야 합니다. 규칙을 `PREPROCESS_SPEC.md` 한 곳에 정하고 Python(`rasterize.py`)·Android(`InkPreprocessor.kt`)가 따르며, "골든" 예시 10개로 오차 ≤ 0.001을 테스트로 확인.
- **증강**(augmentation, 학습 그림을 일부러 흔들어 다양하게 만드는 것): 선 굵기 3~20px, 회전 ±10°, 늘이기 ±10%.
- **모델**: 작은 CNN, 처음부터 직접 학습(파라미터 14.6만 개). 합성곱(그림의 작은 패턴을 찾는 필터) 5층 → 50개 확률(softmax).
- **학습**: Colab GPU, 30 epoch(**epoch** = 전체 데이터를 한 바퀴 학습), AdamW, 라벨 스무딩 0.05.
- **경량화**: TFLite **int8 양자화**(숫자를 8비트 정수로 줄이는 것) → 158KB, 정확도 손실 없음. 휴대폰에서만 실행하고 그림을 서버로 보내지 않습니다.

**평가 지표와 결과** (`ml/quickdraw/REPORT.md`, `EVAL.md`)


| 지표                  | 뜻                                                  | 결과                           |
| ------------------- | -------------------------------------------------- | ---------------------------- |
| **top-1 정확도**       | 1등 답이 정답인 비율                                       | 테스트셋 **93.1%** (목표 ≥ 75%)    |
| **top-3 정확도**       | 정답이 상위 3개 안에 있는 비율                                 | **98.4%** (목표 ≥ 90%)         |
| **ECE** (기대 보정 오차)  | "90% 확신"이라고 했을 때 실제로 90% 맞는지. 0에 가까울수록 확률을 믿을 수 있음 | 0.076 (팀원 그림 0.054)          |
| 팀원 앱 그림 top-1/top-3 | 실제 앱 그림판과 같은 방식으로 팀원이 그린 206장                      | **86.4% / 96.1%**            |
| **도메인 격차**          | 테스트셋 정확도 − 실제 환경 정확도 (데이터 환경이 달라서 생기는 손해)          | 6.7%p (기준 15%p 미만 → 재학습 불필요) |
| 모델 크기 / 지연          |                                                    | 158KB / PC 1.2ms             |


**"잘 모르겠어요" 기준 0.55는 어떻게 정했나**

모델은 범주에 없는 그림에도 50개 중 하나를 억지로 고릅니다. 그래서 1등 확률이 기준보다 낮으면 답하지 않게 했습니다.

- 범주 밖 그림 43장을 포함해 기준을 0.05 간격으로 바꿔 가며 **점수 = (맞힌 답 − 틀린 답) ÷ 그림 수**를 계산("모르겠어요"는 0점).
- 0.55와 0.60이 0.594로 공동 1등 → 낮은 쪽인 **0.55** 선택. 이때 범주 안 그림의 86.4%에 답하고, 범주 밖 그림에 엉뚱하게 답하는 비율은 44.2%(0.35일 때) → 27.9%로 감소.

**한계**: 강아지(66.9%)·전구↔열기구처럼 모양이 비슷한 범주는 자주 헷갈림, 팀원 3명 249장뿐, iOS용 Core ML 변환은 미검증.

---

### 4.4 미션 틀 선택 — 멀티 암드 밴딧

**원리 (비유)**

슬롯머신(팔, arm)이 여러 대 있고 어느 기계가 잘 터지는지 모를 때, "지금까지 잘 된 기계를 주로 당기되(**활용**) 가끔 다른 기계도 당겨 본다(**탐색**)"는 문제가 **멀티 암드 밴딧**입니다. 여기서 팔 = 미션 틀(사진·글·그림 6종), 보상 = 그룹원 참여.

- **보상**: 멤버마다 안 냄 0, 냄 `0.6 + 0.2×정성 + 0.2×반응` (0~1). 정성 = 글 길이·사진 점수 등, 반응 = 받은 스티커·댓글(그룹 크기로 보정).
- **Thompson Sampling**: 틀마다 "성공률이 이쯤일 것"이라는 확률분포 **Beta(α, β)**(α = 성공 누적, β = 실패 누적)를 두고, 매번 각 분포에서 숫자를 하나씩 뽑아 가장 큰 틀을 고릅니다. 데이터가 적은 틀은 분포가 넓어서 가끔 큰 값이 나와 자연스럽게 탐색됩니다. 닫힌 미션마다 `α += R`, `β += n − R`.
- **계층(hierarchical)**: 새 그룹은 데이터가 없으니 전체 그룹 평균 쪽으로 당겨서 시작(**수축**, 강도 κ=2).
- **안전장치**: 최소 탐색 ε=5%, 최근 3일 쓴 틀 ×0.85, 7일 점유율 40% 상한, 오래된 기록은 반감기 30일로 약화.
- **기존 규칙 안에서만** 고릅니다(같은 날 매체 겹치지 않기 등). 기본은 꺼짐(`template-policy=random`).

**평가 — 시뮬레이션** (`ml/bandit-sim/REPORT.md`)

실제 사용자가 아직 없으므로 **가상 그룹 200개 × 90일 × 시드 30번**으로 비교했습니다. ⚠️ 참여율은 가정치이므로 "이런 환경이라면"의 상대 비교일 뿐입니다.


| 지표                | 뜻                                                               |
| ----------------- | --------------------------------------------------------------- |
| **누적 후회(regret)** | 매일 "그날 고를 수 있던 최선 틀의 기대 보상 − 실제 고른 틀의 기대 보상"을 더한 값. **낮을수록 좋음** |
| 멤버당 보상            | 참여·정성의 평균                                                       |
| 최선 후보 선택 비율       | 가장 좋은 틀을 고른 비율                                                  |
| 점유율 40% 초과 그룹·일   | 한 틀에 쏠린 정도(지루함 지표)                                              |
| ±95% 신뢰구간         | 시드 30번 결과의 흔들림 폭                                                |



| 결과 (기본 시나리오)   | 무작위   | 계층 TS (채택)        |
| -------------- | ----- | ----------------- |
| 누적 후회 90일      | 45.2  | **24.3 (54%)**    |
| 마지막 30일 멤버당 보상 | 0.440 | **0.482 (+9.5%)** |
| 쏠림             | 29%   | 28% (무작위 수준 유지)   |


- 단순 밴딧은 수치는 좋지만 한 틀에 쏠리고(55~69%), 취향이 바뀌면 무작위보다 못해짐 → 안전장치 있는 계층 TS 채택.
- 파라미터 스윕(여러 값을 다 돌려 보기)으로 κ를 초안 10 → **2**로 바꿈.
- LLM으로 만든 가짜 출발값(합성 prior)은 **이득이 없어 생략**.

---

### 4.5 검색어 AI 확장

- **원리**: 사용자가 "비"라고 치면 **검색어 문자열만** LLM에 보내 "우산, 장마…" 같은 연관어 5~10개를 받습니다. 원래 낱말은 가중치 1.0, 확장어는 0.5로 점수를 매겨 원 검색어로 맞은 미션이 위에 오게 합니다. 결과에 `matchedTerms`가 있어 앱이 "'우산' 때문에 찾았어요"를 보여 줄 수 있습니다.
- **안전장치**: 24시간 캐시, 분당 10회 제한, 4초 타임아웃. 실패하면 확장 없이 그냥 검색(폴백).
- **평가**: 계획은 "질의 30개로 원 검색 vs 확장 검색의 **top-5 적중률**(상위 5개 안에 원하는 미션이 있는 비율)" 비교인데, 아직 측정 전입니다(`docs/TODO/TODO_2/B4-eval-and-docs.md`).

### 4.6 얼굴 자동 블러 (기기 안)

사진을 올리기 전에 휴대폰 내장 얼굴 검출기(Android ML Kit / iOS Vision)로 얼굴 상자를 찾고, 사용자가 얼굴별로 켜고 끄는 **비가역 모자이크**(픽셀을 블록으로 뭉개 복원 불가)를 적용합니다. 서버는 블러 여부를 모르고 처리된 이미지만 받습니다. 수치 평가는 아직 수동 검수 계획 단계입니다.

---

## 5. 처음 코드를 읽을 때 추천 순서

1. `calendar/domain/Stamp.java` — 20줄로 핵심 규칙 하나를 이해
2. `auth/` 전체 — 5계층이 가장 단순하게 보이는 기능
3. `submission/service/SubmissionService.java`의 `submit`·`requireAccessible` — 잠금 규칙과 이벤트 발행
4. `mission/service/MissionPublisher.java` — 스케줄러·AI·실험이 만나는 곳
5. 짝이 되는 테스트(`StampTests`, `AuthServiceTests`, `SubmissionIntegrationTests`)를 같이 열어 "무엇을 보장하는지" 확인
6. Postman 모음(`docs/BACKEND/postman/`)으로 직접 API 호출

---

## 6. 용어 사전


| 용어                      | 설명                                               |
| ----------------------- | ------------------------------------------------ |
| A/B 테스트                 | 두 집단에 다른 처리를 무작위로 주고 결과를 비교하는 실험                 |
| AUC (ROC-AUC)           | 맞는 것과 아닌 것을 점수로 얼마나 잘 구분하는지(0.5 무작위 \~ 1.0 완벽)   |
| Bean                    | Spring이 만들어 관리하는 객체                              |
| Beta 분포                 | 0\~1 사이 값(성공률)에 대한 믿음을 나타내는 분포. α·β가 클수록 좁아짐(확신) |
| BCrypt                  | 비밀번호 저장용 해시 방식. 일부러 느려서 무작위 대입이 어려움              |
| 캐시                      | 계산 결과를 잠시 저장해 다음에 빨리 쓰는 것                        |
| CLIP                    | 사진과 글을 같은 벡터 공간에 놓아 비교할 수 있게 한 모델                |
| CNN                     | 이미지의 작은 패턴을 층층이 찾아 분류하는 신경망                      |
| cron                    | "매분/매일 3시" 같은 반복 일정을 적는 형식                       |
| DAO / Mapper            | DB 접근 전담 객체. 이 프로젝트에선 MyBatis Mapper 인터페이스       |
| DTO                     | 계층·앱 사이에 데이터를 실어 나르는 그릇                          |
| ECE                     | 모델이 말한 확신도와 실제 정답률의 차이                           |
| epoch                   | 학습 데이터 전체를 한 바퀴 학습하는 단위                          |
| FK / PK / UNIQUE        | 외래 키(연결) / 기본 키(번호표) / 중복 금지                     |
| Flyway                  | DB 구조 변경 파일(V1, V2…)을 순서대로 자동 적용하는 도구            |
| 폴백 (fallback)           | 주 수단이 실패했을 때 쓰는 대체 수단                            |
| JWT                     | 서버가 서명한 로그인 출입증 문자열                              |
| LLM                     | 대규모 언어 모델 (Claude, GPT 등)                        |
| 멱등 (idempotent)         | 같은 작업을 여러 번 해도 결과가 한 번 한 것과 같음 (예: 배지 중복 지급 방지)  |
| Mock (Mockito)          | 테스트용 가짜 객체                                       |
| MockMvc                 | 서버를 띄우지 않고 가짜 HTTP 요청을 보내는 테스트 도구                |
| MyBatis                 | SQL을 직접 쓰고 결과를 Java 객체에 담아 주는 도구                 |
| Nori                    | Lucene의 한국어 형태소 분석기 ("고양이를" → "고양이")             |
| ONNX                    | 신경망 모델을 프레임워크와 무관하게 실행하는 파일 형식                   |
| p50 / p95               | 응답 시간을 줄 세웠을 때 50% / 95% 지점 값                    |
| 정밀도 / 재현율               | "준 것 중 맞은 비율" / "맞는 것 중 준 비율"                    |
| 양자화                     | 모델 숫자를 작은 형식(int8 등)으로 바꿔 용량·속도를 개선              |
| 회귀 (regression, 테스트 맥락) | 고친 뒤 예전에 되던 기능이 깨지는 것                            |
| 후회 (regret, 밴딧 맥락)      | 최선을 골랐다면 얻었을 보상과 실제 보상의 차이 누적                    |
| REST API                | 주소 + HTTP 메서드로 기능을 부르는 약속                        |
| softmax                 | 여러 점수를 합 1인 확률로 바꾸는 함수                           |
| stateless               | 서버가 로그인 상태를 저장하지 않고 요청마다 토큰으로 확인                 |
| 신뢰구간 (95% CI)           | 진짜 값이 들어 있을 거라고 95% 확신하는 범위                      |
| top-1 / top-3           | 1등 답이 정답 / 정답이 상위 3개 안                           |
| 트랜잭션                    | 여러 DB 작업을 전부 성공 또는 전부 취소로 묶음                     |
| Thompson Sampling       | 확률분포에서 표본을 뽑아 가장 큰 쪽을 고르는 밴딧 알고리즘                |
| tool use                | LLM이 정해진 JSON 양식으로만 답하도록 강제하는 기능                 |
| 임베딩 / 코사인 유사도           | 의미를 숫자 벡터로 표현한 것 / 두 벡터 방향이 얼마나 비슷한지             |
| 증강 (augmentation)       | 학습 데이터를 회전·변형해 다양하게 만드는 것                        |


---

### 더 읽을 문서


| 주제        | 문서                                                                                                                             |
| --------- | ------------------------------------------------------------------------------------------------------------------------------ |
| 프로젝트 소개   | `docs/FEATURE/PROJECT_OVERVIEW.md`                                                                                             |
| DB·백엔드 설계 | `docs/BACKEND/BACKEND_DB.md`, `API_DESIGN.md`, `MISSIONS_API.md`                                                               |
| AI 기능 설계  | `docs/FEATURE/AI_FEATURES.md`, `docs/ARCHIVE/MISSION_AI_SPRING_AI_BEDROCK.md`                                                  |
| AI 평가 원본  | `ml/quickdraw/REPORT.md`·`EVAL.md`, `ml/vision-service/EVAL.md`, `ml/bandit-sim/REPORT.md`, `docs/BACKEND/EXPERIMENT_TOPIC.md` |
| 배지·블록체인   | `docs/FEATURE/BLOCKCHAIN_BADGES.md`, `docs/TODO/TODO_3/`                                                                            |
