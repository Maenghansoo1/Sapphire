# HA'WE (하웨)

그룹마다 매일 미션이 열리고, 내가 먼저 답해야 그룹원들의 답을 볼 수 있는 모바일 그룹 앱.
프로젝트 소개는 `docs/FEATURE/PROJECT_OVERVIEW.md`, 전체 문서 안내는 `docs/README.md`, 작업 현황은 `docs/TODO/README.md` 를 보세요.

## 구성

| 폴더 | 내용 |
|---|---|
| `ios/` | iOS 네이티브 앱 (SwiftUI, iOS 17+, XcodeGen) |
| `android/` | Android 네이티브 앱 (Kotlin + Jetpack Compose, minSdk 26) |
| `src/` | 백엔드 (Spring Boot, Java 25, Maven) |
| `ml/quickdraw/` | 그림 인식 모델 학습·평가 (Quick, Draw! CNN → TFLite·Core ML) |
| `ml/vision-service/` | 사진-주제 적합도 비전 서비스 (Python FastAPI + 다국어 CLIP, ONNX) |
| `ml/bandit-sim/` | 미션 틀 선택 밴딧 시뮬레이터와 보고서 (Python) |
| `chain/` | 업적 배지 스마트 컨트랙트 (Solidity, Hardhat) |
| `docs/` | 기획·설계·작업 문서 (`docs/README.md`) |

프론트엔드는 iOS·Android 네이티브 앱만 써요. (이전 Cordova 하이브리드 앱은 폐기했어요.)
두 앱 모두 Spring 서버에 연결돼 있어요 (로그인·그룹·미션·제출·피드·반응·댓글·콕찌르기·달력·인사이트·알림 목록·프로필). 간편 로그인처럼 아직 없는 기능은 "준비 중"으로 안내해요.
화면·정책 결정 사항과 체험용 초대 코드는 `docs/FRONTEND/APP_DECISIONS.md` 를 보세요.

## iOS 실행

```bash
brew install xcodegen                          # 최초 1회
cd ios
cp Config.example.xcconfig Config.xcconfig     # 최초 1회
xcodegen generate                              # project.yml → HAWE.xcodeproj (파일을 추가·삭제한 뒤에도 다시 실행)
open HAWE.xcodeproj                            # Xcode 에서 HAWE 스킴을 시뮬레이터로 실행
```

서버 주소는 `Config.xcconfig` 의 `API_BASE_URL` 이에요. 비워 두면 디버그 빌드는 `http://localhost:8080`(시뮬레이터 → Mac 의 백엔드)을 써요. 실기기에서는 Mac 의 IP 주소로 바꿔 주세요.

명령줄로 빌드만 확인하려면:

```bash
xcodebuild -project HAWE.xcodeproj -scheme HAWE -sdk iphonesimulator \
  -destination 'generic/platform=iOS Simulator' CODE_SIGNING_ALLOWED=NO build
```

단위 테스트(`HAWETests`, Android 단위 테스트를 옮긴 것 — 그림 모델 골든 포함):

```bash
xcodebuild -project HAWE.xcodeproj -scheme HAWE \
  -destination 'platform=iOS Simulator,name=iPhone 17' CODE_SIGNING_ALLOWED=NO test
```

그림 인식 Core ML 모델(`HAWE/Resources/QuickDraw/QuickDrawCNN.mlpackage`)은 `ml/quickdraw/export/quickdraw_cnn.tflite` 를
`ios/Tools/quickdraw_coreml.py` 로 옮긴 거예요. 모델을 다시 만들면 이 스크립트를 다시 돌려 주세요(사용법은 스크립트 맨 위).

## Android 실행

- Android SDK(API 35)와 **JDK 17~23** 이 필요해요. Gradle 8.13 은 JDK 25 에서 실행되지 않으니,
  백엔드용 JDK 25 가 기본이면 `JAVA_HOME` 을 따로 지정하세요.
- Android Studio 에서 `android/` 폴더를 열고 `app` 을 실행하거나, 명령줄로:

```bash
cd android
export JAVA_HOME=$(/usr/libexec/java_home -v 23)   # macOS 예시
export ANDROID_HOME=~/Library/Android/sdk           # 또는 local.properties 의 sdk.dir (Android Studio 가 자동 생성)
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew installDebug           # 연결된 기기·에뮬레이터에 설치
./gradlew testDebugUnitTest      # 단위 테스트
```

이식 계획과 iOS ↔ Android 화면 대응은 `docs/FRONTEND/ANDROID.md` 를 보세요.

## 백엔드 실행

- JDK 25 와 MariaDB(로컬, `hawe` 데이터베이스)가 필요해요. 운영(AWS RDS MySQL) 설정은 `docs/INFRA/RDS_MYSQL_CONFIG.md`, 배포 절차는 `docs/INFRA/DEPLOY_RUNBOOK.md`.
- 서버를 켜면 Flyway 가 `src/main/resources/db/migration/` 의 마이그레이션(V1~V4)을 적용해요.

```bash
cp .env.example .env    # DB 접속 정보·JWT secret 입력 (.env 는 git 에 올리지 않아요)
./mvnw spring-boot:run
./mvnw test             # 테스트 (일부는 실제 DB 필요)
```

AI 기능은 기본으로 꺼져 있어요. `.env` 에서 켜요.

| 기능 | 켜는 값 | 필요한 것 |
|---|---|---|
| AI 미션 문장 생성 | `HAWE_MISSION_AI_ENABLED=true` | `LLM_BASE_URL`·`LLM_API_KEY`·`LLM_MODEL`(게이트웨이) 또는 `ANTHROPIC_API_KEY` |
| 사진-주제 적합도(별이 점수 댓글) | `HAWE_VISION_ENABLED=true` | `ml/vision-service` 실행 (`ml/vision-service/README.md`) |
| 지난 미션 검색의 AI 검색어 확장 | `HAWE_SEARCH_AI_ENABLED=true` | 미션 AI 와 같은 LLM 설정 |
| 틀 선택 밴딧 (통계 쌓기 / 선택에 쓰기) | `HAWE_BANDIT_ENABLED=true` / `HAWE_BANDIT_POLICY=bandit` | 없음 (`docs/BACKEND/EXPERIMENT_TEMPLATE_POLICY.md`) |
| 업적 배지를 블록체인에 기록 | `HAWE_CHAIN_ENABLED=true` | 테스트넷 RPC·발급 키·배포한 컨트랙트 (`docs/INFRA/BADGE_ROLLOUT.md`). 꺼져 있어도 업적은 DB 에 수여돼요 |

API 는 `docs/BACKEND/API_DESIGN.md`·`MISSIONS_API.md`, 수동 테스트는 Swagger UI(`/swagger-ui.html`)나 `docs/BACKEND/postman/` 을 쓰세요.
`/api/dev/**`(개발자 도구)는 인증 없이 열려 있으니 실제 사용자에게 공개하는 서버에서는 막아야 해요.
