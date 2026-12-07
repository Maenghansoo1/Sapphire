# A1. 업적 — Android 업적 화면

> 원래 `docs/TODO_3/A6-android-achievements-screen.md` (2026-11-30 TODO_4 로 옮김). 이 문서의 A4·결정 8 은 `docs/TODO_3/` 기준이다. 서버 API·`explorerUrl`(TODO_3/A4·D2)은 구현 완료. `TODO_3/D2` 의 남은 앱 항목(“블록체인에서 확인” 버튼이 `explorerUrl` 을 외부 브라우저로 여는지 확인)도 이 작업에서 함께 확인한다.

> 범위: Android 앱. **선행: A4**(API). 체인 연동 전이라도 `RECORDING`(미기록) 상태로 동작한다. 근거: `BLOCKCHAIN_BADGES.md` §10. 빌드/테스트: `android\gradlew.bat :app:testDebugUnitTest --offline`(JDK 21).

## Goal

마이페이지에서 들어가는 **업적 화면**: 획득/잠금 업적 그리드, 진행도, 상세 시트(설명·획득일·블록체인 상태), 획득 알림 표시. 지갑·코인·가스 개념은 UI 에 나오지 않는다.

## Findings

- API(A4): `GET /api/me/badges`, `GET /api/badges/catalog`(전체 + 진행도). 상태는 `RECORDING | ON_CHAIN | FAILED`(정규화값), `explorerUrl`/`tokenId` 는 `ON_CHAIN` 일 때만.
- Android 구조: `android/app/src/main/java/com/sapphire/hawe/feature/<name>`, 마이페이지 `feature/mypage/MyPageScreen.kt`, 알림 `feature/notifications`, 디자인시스템 `designsystem`(`HButton`, `HListRow`, `HIcon` 등). 내비게이션·API 저장소 패턴은 기존 `feature`/`core` 를 확인해 따른다. 외부 링크 열기는 `feature/mypage/LicensesScreen.kt` 의 `openInCustomTab` 패턴 재사용.
- 디자인(Figma) 없음 → 기존 컴포넌트 + 임시 에셋(`임시` 주석, `HIcon` 한 곳).
- 구버전 호환: 알림에 새 타입(`badge`)이 오면 알림 화면이 안전하게 처리해야 한다(A4 와 짝) — 알림 목록 파서/표시에서 알 수 없는 타입 처리 확인·보강.
- **결정 8 확정: 멤버 프로필/목록에 그 멤버의 대표 배지 1개를 작은 아이콘으로 노출**한다(A4 `GroupMemberResponse.featuredBadge`, 없으면 표시 안 함). 대표 배지는 업적 화면에서 직접 고른다(`PUT /api/me/badges/featured`). 전체 배지 목록은 본인만.

## Key Implementation Points

1. `core/…` API 정의·저장소: `BadgeRepository.myBadges()`, `catalog()`; 모델/serialization.
2. `feature/achievements/AchievementsScreen.kt` + `AchievementsViewModel`: 카탈로그 그리드(획득=컬러 아이콘, 미획득=회색 + 진행도 바 `progress/target`), 등급(`COMMON/RARE/EPIC`)별 테두리/표시, 정렬(획득 최신순 → 진행도 높은 순).
3. 상세 시트: 이름·설명·획득일, 상태 문구 — `RECORDING`: "기록 준비 중이에요"(체인 미연동/대기), `ON_CHAIN`: "블록체인에 기록됐어요" + **"블록체인에서 확인"** 버튼(`explorerUrl` 외부 브라우저), `FAILED`: "기록을 다시 시도하고 있어요"(비난/불안 문구 금지). **과장 금지**("영원히 안전" 같은 문구 금지).
3-1. **대표 배지 선택**: 획득한 업적 상세 시트에 "대표 배지로 설정"/"대표 해제" 버튼. 현재 대표(`featured=true`)에는 표시. 해제하면 "가장 높은 등급이 자동으로 보여요" 안내. 설정 변경 후 저장소 캐시 갱신. 문구에 "친구에게 공개" 사실을 한 번 알린다(공개 범위를 사용자가 알 수 있게).
3-2. **멤버 프로필 노출**: 그룹 멤버 목록/프로필(`GroupMemberResponse` 를 쓰는 화면, 위치는 기존 코드에서 확인 — 예: 그룹 멤버 목록, 피드의 작성자 영역 중 이미 멤버 모델을 쓰는 곳 위주로 최소 범위)에 `featuredBadge` 가 있으면 닉네임 옆 작은 배지 아이콘. 모델 파서가 필드 없음/null 을 안전 처리해야 한다. 탭하면 이름·등급만 간단히(상태·체인 정보 없음).
4. 진입점: 마이페이지에 "업적" 항목(획득 수/전체 수 표시). 내비게이션 라우트 추가.
5. 획득 직후 표시: 알림 화면에서 `badge` 타입 알림을 업적 상세로 연결(또는 최소한 목록에 문구로 표시).
6. 오프라인/오류: 재시도 안내. 로딩 상태.
7. 접근성: 아이콘에 업적 이름·획득 여부 `contentDescription`.

## Files / Functions to Change

| 파일 | 변경 |
|---|---|
| `android/app/src/main/java/com/sapphire/hawe/feature/achievements/*` (신규) | 화면·ViewModel·시트 |
| `core/…` API·저장소·모델 | 신규 |
| `feature/mypage/MyPageScreen.kt` + 내비게이션 | 진입 항목·라우트 |
| 그룹 멤버 모델(`core/…`) + 멤버 표시 화면 | `featuredBadge` 필드 파싱, 닉네임 옆 아이콘 |
| `feature/notifications/*` | `badge` 타입 표시(알 수 없는 타입 안전 처리 포함) |
| `designsystem/assets/HIcon.kt` | 임시 아이콘 |
| 테스트 | 아래 |

## Constraints

- `android/` 만. 서버 API 변경 요구 금지(필요하면 A4 로). 새 의존성 금지(웹3/지갑 SDK 금지).
- 앱에 주소·키·시드를 저장/표시하지 않는다. 지갑 연결/전송/구매 UI 금지.
- 문구에 투자·금전 가치 암시 금지.
- 커밋/푸시 금지.

## Edge Cases

- 획득 0건 → 빈 상태 안내("미션을 제출하면 첫 업적을 받아요").
- 카탈로그에 새 업적이 서버에서 추가됨 → 알 수 없는 `imageKey` 는 기본 아이콘.
- `explorerUrl` 없음/열 수 없음 → 버튼 숨김 또는 토스트.
- 알림 타입 알 수 없음 → 크래시 없이 일반 문구.
- 진행도 클램프, 매우 긴 이름 말줄임.

## Tests Required

- 상태→문구 매핑 순수 함수, 정렬 규칙, 진행도 표시 클램프.
- ViewModel 상태 전이(로딩/성공/빈/오류). 알림 타입 알 수 없음 처리.
- 대표 배지: 설정/해제 상태 전이, 멤버 모델의 `featuredBadge` 누락/null 파싱, 아이콘 표시 조건.

## Validation Steps

`android\gradlew.bat :app:testDebugUnitTest --offline` 통과. 수동: 서버(A4)와 연결해 제출 후 업적 획득·목록 갱신, 마이페이지 진입, 알림→상세. 못 했으면 "미검증".

## Potential Merge Conflicts

`MyPageScreen.kt`, 내비게이션 파일, `feature/notifications`, `HIcon.kt`, 그룹 멤버 모델·멤버 표시 화면.

## 진행 기록 (2026-12-07)

**미컴파일 · 미검증** — 이 PC 에 JDK·Android SDK 가 없어 Windows 에서 코드만 작성했다. `android\gradlew.bat :app:testDebugUnitTest --offline`(JDK 21) 통과와 기기 확인이 끝나면 `(완료)` 로 바꾼다.

### 바뀐 파일

| 파일 | 내용 |
|---|---|
| `core/model/Badge.kt` (신규) | `MyBadge`·`CatalogBadge`·`FeaturedBadge`, 등급(일반/희귀/영웅)·기록 상태(모르는 값은 COMMON·RECORDING) |
| `core/net/BadgeRepository.kt` (신규) | `GET /api/me/badges`, `GET /api/badges/catalog`, `PUT /api/me/badges/featured`(204, 해제는 `{}`) |
| `feature/achievements/Achievements.kt` (신규) | 합치기·정렬(받은 것 최신순 → 진행도 순)·진행도 클램프·상태 문구·탐색기 링크·대표 배지 버튼·`AchievementsController` |
| `feature/achievements/AchievementsScreen.kt` (신규) | 3열 그리드, 상세 시트(설명·받은 날·상태·"블록체인에서 확인"·대표 설정/해제·공개 범위 안내), 로딩·오류·재시도 |
| `core/model/AppNotification.kt`, `core/net/NotificationApi.kt`, `NotificationRepository.kt` | `badge` 알림 받기(`includeBadge=true`), `groupId`·`groupName` null 허용, 그룹이 없어야 할 종류만 허용·시각 못 읽는 항목 제외 |
| `feature/notifications/NotificationFormat.kt`, `NotificationsScreen.kt` | 업적 알림 문구·아이콘·"업적 · 3분 전", 누르면 그 업적 상세로 |
| `core/model/GroupDetail.kt`, `core/net/GroupApi.kt`, `GroupRepository.kt` | 멤버 `featuredBadge` 파싱(null·필드 없음이면 표시 안 함) |
| `feature/groups/GroupInfoScreen.kt` | 멤버 목록 닉네임 옆 작은 배지, 프로필 시트에 "이름 · 등급" |
| `feature/mypage/MyPageScreen.kt` | "업적 3 / 13" 메뉴(못 불러오면 숫자 없이) |
| `app/MainNavigation.kt`, `AppViewModel.kt`, `RootScreen.kt` | `MainRoute.Achievements(code)` 라우트, 저장소 연결 |
| `designsystem/assets/HIcon.kt`, `res/drawable/ic_badge_temp.xml` (신규) | 임시 메달 아이콘(`임시` 주석) |
| `core/net/ApiMessages.kt` | `BADGE_NOT_EARNED` → "아직 받지 않은 업적이에요" |
| 테스트 | `BadgeRepositoryTest`(4), `AchievementsTest`(15) 신규, `NotificationRepositoryTest`·`NotificationFormatTest`·`GroupRepositoryTest` 보강 |

### 정한 것

- 서버는 null 필드를 생략하지 않아 업적 알림이 `"groupId":null,"groupName":null` 로 온다. 앱 DTO 가 둘 다 null 을 받게 바꿨다(안 바꾸면 업적을 받은 사용자의 알림 목록 전체가 읽기 실패).
- 업적 그림은 디자인이 없어 전부 임시 메달 아이콘이다. `imageKey` 별 그림은 `badgeIcon()` 한 곳에 추가하면 되고, 모르는 키는 기본 아이콘.
- 등급 이름(일반/희귀/영웅)과 등급 테두리 색은 임시. 서버 `featured` 는 "직접 고른 것 또는 가장 높은 등급"이라, 해제하면 다른 배지가 대표로 표시될 수 있다(안내 문구로 알림).
- 대표 배지를 바꾼 뒤에는 서버가 정한 대표를 다시 받아 오고, 다시 받기에 실패하면 고른 것만 대표로 표시한다.
- 지갑·주소·키·코인 관련 UI·저장 없음. 새 의존성 없음.
- `TODO_3/D2` 앱 항목: "블록체인에서 확인"은 `ON_CHAIN` 이고 http(s) 주소일 때만 보이고 외부 브라우저(Custom Tab)로 연다 — 기기 확인 필요.

### 확인 목록 (Android Studio·기기)

1. JDK 21 로 `android\gradlew.bat :app:testDebugUnitTest --offline` 통과, `assembleDebug` 빌드.
2. 마이페이지 → "업적 n / 13" → 업적 화면: 받은 것은 컬러·최신순, 못 받은 것은 회색 + 진행 막대·"3 / 10".
3. 받은 업적이 0개인 계정: "미션을 제출하면 첫 업적을 받아요" 안내 + 잠긴 그리드.
4. 상세 시트: 받은 날, 상태 문구(체인 연동 전이면 "기록 준비 중이에요"), `ON_CHAIN` 이면 "블록체인에서 확인" → 브라우저에서 탐색기 페이지.
5. "대표 배지로 설정" → 그리드에 "대표" 표시, 그룹 정보 멤버 목록의 내 닉네임 옆 배지가 바뀜(그룹 정보를 다시 열면). "대표 해제" → 안내 토스트, 가장 높은 등급이 대표로.
6. 미션 제출로 업적을 받은 뒤 알림 화면: "새 업적을 달성했어요: …", 아래 줄 "업적 · …", 누르면 그 업적 상세가 열림. 기존 알림(콕·댓글 등)도 그대로 보임.
7. 비행기 모드에서 업적 화면 → "네트워크 연결을 확인해 주세요" + 다시 시도.
8. TalkBack: 그리드 칸이 "이름, 받음/아직 못 받음 진행 3 / 10, 대표 배지"로 읽힘.
