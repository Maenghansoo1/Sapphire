# I4. 업적 — iOS 업적 화면 이식

> 원래 `docs/TODO_3/A7-ios-achievements-port.md` (2026-11-30 TODO_4 로 옮김). 이 문서의 A4·결정 8 은 `docs/TODO_3/` 기준이고, A6 은 `docs/TODO_4/A1-android-achievements-screen.md`(옮김)이다.

> 범위: `ios/HAWE/`. **Mac 필요.** 선행: A6(Android 동작·UX 확정), A4(API). 이식 방식은 `docs/TODO_1/3번_경환/A5-ios-port.md` 를 따른다.

## Goal

A6 과 같은 업적 화면(그리드·진행도·상세·상태 문구·탐색기 링크)과 `badge` 알림 표시를 iOS 에 구현한다.

## Findings

- API 계약은 A4 와 같다. 상태 정규화값 `RECORDING | ON_CHAIN | FAILED`, `explorerUrl` 은 `ON_CHAIN` 일 때만.
- iOS 는 SwiftUI + 기존 네트워크/저장소 패턴(경로는 구현 시 확인), 마이페이지/알림 화면이 있다. 알 수 없는 알림 타입을 받아도 디코딩 실패로 목록 전체가 깨지지 않게 해야 한다(`Codable` 의 알 수 없는 enum 값 처리).
- 문구/정렬/진행도 클램프 규칙은 Android 와 동일하게 맞춘다.

## Key Implementation Points

1. 모델(`Codable`), 저장소 메서드, 뷰모델.
2. 업적 화면 + 상세 시트, 상태 문구(과장 금지), "블록체인에서 확인" 은 `SFSafariViewController`/`openURL`.
3. 마이페이지 진입 항목, 알림 `badge` 타입 표시.
3-1. 대표 배지(결정 8 확정): 업적 상세에서 설정/해제(`PUT /api/me/badges/featured`), 그룹 멤버 모델의 `featuredBadge`(nullable) 디코딩 + 닉네임 옆 아이콘. A6 의 3-1·3-2 와 같은 규칙.
4. 임시 에셋은 에셋 카탈로그 한 곳에 모아 `임시` 표기.

## Files / Functions to Change

`ios/HAWE/` 하위 신규 `Achievements/`, 네트워크/저장소, 마이페이지·알림 화면, `ios/HAWETests/`, 에셋 카탈로그.

## Constraints

지갑/전송/구매 UI 금지, 주소·키 저장/표시 금지, 새 외부 SDK 금지, 커밋/푸시 금지.

## Edge Cases / Tests / Validation

- 상태→문구 매핑, 정렬, 진행도 클램프, 알 수 없는 알림 타입 디코딩을 XCTest 로 Android 와 같은 케이스 재현.
- 실기기에서 업적 목록·상세·외부 링크 확인. Mac 이 없으면 "미검증"으로 보고.

## Potential Merge Conflicts

iOS 마이페이지/알림 화면, 내비게이션(다른 iOS 이식 작업과 순차).

## 진행 기록 (2026-12-07)

**미컴파일 · 미검증** — Windows 에서 작성했다. Mac 에서 빌드·`HAWETests` 를 돌리고 실기기로 확인해야 `(완료)` 로 바꾼다. Android A1(`feat/android-todo4-a1`)을 그대로 옮겼고, 브랜치는 I2·I3 위(`feat/ios-todo4-i4`)에 쌓았다(마이페이지 파일이 겹쳐서).

### 바뀐 파일

| 파일 | 내용 |
|---|---|
| `ios/HAWE/Core/Models/Badge.swift` (신규) | `MyBadge`·`CatalogBadge`·`FeaturedBadge`, 등급(일반/희귀/영웅)·기록 상태(모르는 값은 common·recording) |
| `ios/HAWE/Core/Net/BadgeRepository.swift` (신규) | `GET /api/me/badges`, `GET /api/badges/catalog`, `PUT /api/me/badges/featured`(204, 해제는 `{"code":null}`) |
| `ios/HAWE/Core/Net/APIClient.swift` | 본문 없는 응답(204)용 `putNoContent` |
| `ios/HAWE/Features/Achievements/Achievements.swift` (신규) | 합치기·정렬·진행도 클램프·상태 문구·탐색기 링크·대표 배지 버튼·`AchievementsController` |
| `ios/HAWE/Features/Achievements/AchievementsView.swift` (신규) | 3열 그리드, 상세 시트(받은 날·상태·"블록체인에서 확인"(앱 안 Safari)·대표 설정/해제·공개 범위 안내), 로딩·오류·재시도, 멤버용 `BadgeMedal` |
| `ios/HAWE/Core/Net/NotificationRepository.swift`, `Features/Notifications/*` | `badge` 알림(`includeBadge=true`), `groupId` null 허용, 업적 알림 문구·아이콘·"업적 · …", 누르면 그 업적 상세 |
| `ios/HAWE/Core/Models/GroupDetail.swift`, `Core/Net/APIModels.swift`, `GroupRepository.swift` | 멤버 `featuredBadge` 디코딩(null·필드 없음 → 표시 안 함) |
| `ios/HAWE/Features/Groups/GroupInfoView.swift` | 멤버 목록 닉네임 옆 작은 배지, 프로필 시트에 "이름 · 등급" |
| `ios/HAWE/Features/MyPage/MyPageView.swift` | "업적 n / 13" 메뉴 + `MyPageRoute.achievements(code:)` |
| `ios/HAWE/Core/Net/Services.swift`, `APIError.swift`, `DesignSystem/Assets/HIcon.swift` | `services.badges`, `BADGE_NOT_EARNED` 문구, 임시 아이콘 `badgeTemp` |
| `Assets.xcassets/Icons/icon-badge-temp.imageset` (신규) | 임시 메달 SVG(`임시` 표기, Android `ic_badge_temp` 와 같은 모양) |
| `ios/HAWETests/AchievementsTests.swift` (신규), `NotificationTests.swift` | Android `AchievementsTest` 15 + `BadgeRepositoryTest` 4 + 멤버 대표 배지 디코딩 1, 업적 알림 2 |

### 정한 것

- iOS 도 알림 DTO 의 `groupId` 가 null 불가라 업적 알림이 오면 목록 전체가 읽기 실패할 뻔했다 — null 허용으로 바꾸고, 그룹이 꼭 있어야 하는 종류에서 그룹이 없으면 그 줄만 뺀다.
- "블록체인에서 확인"은 기존 앱 안 Safari(`safariSheet`)로 연다(Android Custom Tab 과 같은 위치).
- 업적 화면은 마이페이지 아래 라우트(`.myPage(.achievements(code:))`)라 알림에서도 같은 경로로 연다.
- 목록은 전체 목록 → 내 기록 순서로 받는다(Android 는 동시에). 동시 요청은 Swift 동시성 검사에서 막힐 수 있어 단순하게 했다.
- 임시 에셋·등급 이름·테두리 색은 Android A1 과 같다.

### Mac·실기기 확인 목록

1. `xcodegen generate`(새 파일·에셋 반영) → 빌드 → `HAWETests` 전체 통과.
2. 마이페이지 → "업적 n / 13" → 업적 화면: 받은 것 컬러·최신순, 못 받은 것 회색 + 진행 막대·"3 / 10". 받은 게 0개면 "미션을 제출하면 첫 업적을 받아요".
3. 상세 시트: 받은 날, 상태 문구, `ON_CHAIN` 이면 "블록체인에서 확인" → 앱 안 Safari 로 탐색기.
4. "대표 배지로 설정" → "대표" 표시·토스트, 그룹 정보에서 내 닉네임 옆 배지(다시 열면). "대표 해제" → 가장 높은 등급이 대표로.
5. 업적을 받은 뒤 알림: "새 업적을 달성했어요: …", 아래 줄 "업적 · …", 누르면 그 업적 상세. 기존 알림도 그대로 보임.
6. 비행기 모드 → "네트워크 연결을 확인해 주세요" + 다시 시도.
7. VoiceOver: 그리드 칸 "이름, 받음/아직 못 받음 진행 3 / 10, 대표 배지", 멤버 줄 "닉네임, 대표 업적 …, 프로필 보기".
