# I2. AI 미션 검색 — iOS 검색 화면 이식

> 원래 `docs/TODO_2/B6-ios-search-port.md` (2026-11-30 TODO_4 로 옮김). 이 문서의 B1·B2·B3 번호는 원래 문서 기준이다.

> 범위: `ios/HAWE/`. **Mac 필요.** 선행: B3(Android 동작 확정). 서버 변경 없음. 이식 방식은 `docs/TODO_1/3번_경환/A5-ios-port.md` 를 따른다.

## Goal

B3 와 같은 검색 화면·이유 문구·내비게이션을 iOS 에 구현한다.

## Findings

- API 계약은 B1/B2 와 동일(`GET /api/search/missions`). 응답 모델/문구 규칙은 B3 참고.
- iOS 는 SwiftUI 화면 + 저장소/네트워크 계층 패턴을 기존 코드에서 확인해 맞춘다(경로는 구현 시 확인).

## Key Implementation Points

1. 응답 DTO(Codable), 저장소 메서드, 뷰모델.
2. 검색 화면: 디바운스, 그룹 칩 필터, 결과 리스트, 빈/오류/로딩 상태. 이유 문구 조립 함수는 Android 와 같은 규칙(XCTest 로 같은 케이스).
3. 항목 선택 시 기존 미션 상세/결과 진입 경로 재사용(423 처리 포함).
4. 임시 에셋은 에셋 카탈로그 한 곳에 모아 `임시` 표기.

## Files / Functions to Change

`ios/HAWE/` 하위 신규 `Search/` 화면, 네트워크/저장소, 내비게이션 진입점, `ios/HAWETests/`.

## Constraints

점수/순위 노출 금지, 검색어 로컬 저장 금지(1차), 새 SDK 금지, 커밋/푸시 금지.

## Edge Cases / Tests / Validation

B3 와 동일한 케이스(0건, 오프라인, 긴 문장, 그룹 1개). XCTest 로 문구 조립·상태 전이. Mac 이 없으면 "미검증"으로 보고.

## Potential Merge Conflicts

iOS 내비게이션/홈 화면(다른 이식 작업과 순차).

## 진행 기록 (2026-12-07)

**미컴파일 · 미검증** — Windows 에서 작성했다. Mac 에서 빌드·`HAWETests` 를 돌리고 실기기로 확인해야 `(완료)` 로 바꾼다.

### 바뀐 파일

| 파일 | 내용 |
|---|---|
| `ios/HAWE/Core/Models/MissionSearchResult.swift` (신규) | `MissionSearchResult`·`SearchTerm` (Android 모델과 같은 필드) |
| `ios/HAWE/Core/Net/APIModels.swift` | `MissionSearchDTO`·`MatchedTermDTO` (선택 필드는 옵셔널) |
| `ios/HAWE/Core/Net/SearchRepository.swift` (신규) | `GET /api/search/missions?q=&groupId=&limit=20`, 날짜를 못 읽는 항목만 버림 |
| `ios/HAWE/Core/Net/Services.swift` | `services.search` 추가 |
| `ios/HAWE/Features/Search/MissionSearch.swift` (신규) | 검색어 검사·`MissionSearchController`(400ms 디바운스, 최신 질의만 반영)·이유/잠금/날짜/낭독 문구 |
| `ios/HAWE/Features/Search/SearchView.swift` (신규) | 검색 화면 (검색창·그룹 칩·결과 목록·빈/오류/로딩) |
| `ios/HAWE/Features/MyPage/MyPageView.swift` | 메뉴 맨 위 "지난 미션 찾기" + `MyPageRoute.search` |
| `ios/HAWETests/MissionSearchTests.swift` (신규) | Android `MissionSearchTest` 10개 케이스 + 요청 쿼리 인코딩·지난 결과 유지 2개 |

### 정한 것

- 진입점은 Android 와 같은 마이페이지 메뉴. 새 아이콘·에셋은 쓰지 않았다(Android 도 아이콘 없음).
- 지난 미션을 누르면 그 달 달력 기록(`/calendar?month=`)을 먼저 받아 `DataStore` 에 넣고 기존 `.results` 로 간다 — 결과 화면이 달력 기록으로 지난 미션을 찾기 때문(Android 와 같은 흐름). 내가 안 올린 미션·나간 그룹은 이동 전에 토스트로 막는다.
- 결과 화면에 갔다 와도 검색이 이어지도록 화면이 가려질 때 요청을 취소하지 않는다.
- 디바운스는 테스트에서 시간을 직접 흘리려고 `sleep` 을 주입받는다(기본값은 `Task.sleep`).

### Mac·실기기 확인 목록

1. `xcodegen generate` (새 파일 4개 반영) → 빌드 → `HAWETests` 전체 통과.
2. 마이페이지 → "지난 미션 찾기" 진입, 한 글자 입력 시 "두 글자 이상" 안내, 지우면 처음 안내로 돌아감.
3. 낱말 입력 후 잠시 멈추면 검색, 키보드 "검색" 버튼은 바로 검색. 결과에 그룹·틀·날짜·올림 여부 표시, 확장어로 찾은 항목에 "‘…’ 때문에 찾았어요".
4. 그룹 2개 이상일 때만 그룹 칩이 보이고, 칩을 바꾸면 바로 다시 검색.
5. 내가 올린 지난 미션을 누르면 결과 화면이 열림(이번 달·지난달 모두). 안 올린 미션은 토스트만 뜨고 이동하지 않음.
6. 비행기 모드에서 검색 → "네트워크 연결을 확인해 주세요" + 다시 시도. 결과 0건 → "관련 미션이 없어요".
7. VoiceOver 로 결과 줄을 읽으면 문장·그룹·날짜·올림 여부·이유를 한 번에 읽음.
