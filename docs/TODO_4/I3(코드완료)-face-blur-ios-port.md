# I3. 얼굴 자동 블러 — iOS 이식 (Vision)

> 원래 `docs/TODO_2/C4-ios-port.md` (2026-11-30 TODO_4 로 옮김). 이 문서의 C1·C2·C3 번호는 원래 문서 기준이다.

> 범위: `ios/HAWE/`. **Mac 필요.** 선행: C3(Android 에서 동작·UX 확정). 서버 변경 없음. 이식 방식은 `docs/TODO_1/3번_경환/A5-ios-port.md` 를 따른다. 근거: `AI_FEATURES.md` §3.

## Goal

C2(엔진)·C3(검출+편집 UI)와 같은 동작을 iOS 사진 미션에 구현한다. 검출은 Vision, 외부 전송 없음.

## Findings

- 얼굴 검출: Vision `VNDetectFaceRectanglesRequest`(또는 필요 시 `VNDetectFaceLandmarksRequest`). Android(ML Kit)와 검출 결과가 다르므로 플랫폼별 수동 검수가 필요하다.
- 좌표계: Vision 은 **정규화 좌표 + 좌하단 원점**이다. 이미지 픽셀 좌표(좌상단 원점)로 변환하는 오류가 가장 흔한 버그.
- 이미지 방향: `UIImage.imageOrientation` 반영(Vision 요청에 orientation 전달).
- 기본 모드/문구/동작은 C3 와 동일(`PHOTO_GALLERY` 기본 "모두 블러").

## Key Implementation Points

1. 모자이크 엔진 포팅(블록 평균, 최소 8px, 패딩 15%) + 선택 상태(`FaceBlurState`) — 같은 테스트 케이스를 XCTest 로 재현.
2. Vision 검출 래퍼(좌표 변환 순수 함수 분리 → 테스트).
3. 편집 UI(SwiftUI): 박스 오버레이, 탭 토글, 영역 추가 드래그, 안내 문구.
4. 제출: 픽셀 변환된 이미지를 JPEG 로 인코딩해 기존 업로드 경로에 전달. EXIF 처리는 C1 결론 적용.
5. 설정(`BlurMode`) 저장(기존 설정 저장 방식 확인).

## Files / Functions to Change

`ios/HAWE/` 하위 사진 미션 화면, 신규 `Photo/` 모듈, 설정, `ios/HAWETests/`, 에셋 카탈로그(임시 아이콘 `임시` 표기).

## Constraints

외부 검출 API 금지, 원본 이미지·검출 결과 저장·로그 금지, 오버레이 합성 이미지 업로드 금지, 새 외부 SDK 금지, 커밋/푸시 금지.

## Edge Cases / Tests / Validation

- 좌표 변환(정규화·좌하단 → 픽셀·좌상단, 회전별) 단위 테스트.
- C3 와 같은 수동 검수(얼굴 1/3/10명, 측면, 마스크, 어두운 사진) 결과 기록, 업로드된 이미지의 비가역성 확인.
- Mac 이 없으면 "미검증"으로 보고.

## Potential Merge Conflicts

iOS 사진 미션 화면, 설정 화면(다른 iOS 작업과 순차).

## 진행 기록 (2026-12-07)

**미컴파일 · 미검증** — Windows 에서 작성했다. Mac 에서 빌드·`HAWETests` 를 돌리고 실기기 수동 검수까지 끝나면 `(완료)` 로 바꾼다.

### 바뀐 파일

| 파일 | 내용 |
|---|---|
| `ios/HAWE/Features/Photo/Mosaic.swift` (신규) | 픽셀화 엔진(블록 평균, 최소 8px, 패딩 15%) — Android `Mosaic.kt` 그대로 |
| `ios/HAWE/Features/Photo/FaceBlurState.swift` (신규) | 선택 상태(`FaceBlurState`, `FaceRegion`, `BlurMode`) |
| `ios/HAWE/Features/Photo/FaceBlurGeometry.swift` (신규) | 화면↔이미지 좌표(`FitViewport`), 누름 영역 44pt, 겹침 순서, 안내·낭독 문구 |
| `ios/HAWE/Features/Photo/FaceDetector.swift` (신규) | Vision `VNDetectFaceRectanglesRequest` 래퍼, 정규화·왼쪽 아래 원점 → 픽셀·왼쪽 위 변환, 10초 넘거나 실패하면 직접 그리기로 |
| `ios/HAWE/Features/Photo/FaceMosaicImage.swift` (신규) | CGImage ↔ 픽셀 배열, 작업 이미지(바로 세움 + 긴 변 2048), 업로드 JPEG(0.85) |
| `ios/HAWE/Features/Photo/FaceBlurEditor.swift` (신규) | 편집 상태 + 화면(상자 탭 토글, 영역 추가 드래그, 수동 영역 지우기, 모두 가리기/풀기, 미리보기=실제 업로드 그림) |
| `ios/HAWE/Features/Photo/PhotoPrefs.swift` (신규) | `BlurChoice`(추천/항상 모두/눌러서/사용 안 함), 틀별 기본값, UserDefaults 저장 |
| `ios/HAWE/Features/MyPage/PhotoSettingsView.swift` (신규) | 마이페이지 "사진 설정" 화면 |
| `ios/HAWE/Features/Mission/PhotoMissionView.swift` | 사진을 고르면 편집 단계, 찾는 동안 "얼굴 찾는 중..."으로 올리기 잠금, 가린 곳이 있으면 모자이크 JPEG 업로드 |
| `ios/HAWE/Features/Mission/MissionPerformView.swift` | 사진 화면에 `template` 전달 |
| `ios/HAWE/Features/MyPage/MyPageView.swift` | "사진 설정" 메뉴 + `MyPageRoute.photoSettings` |
| `ios/HAWETests/MosaicTests.swift`·`FaceBlurStateTests.swift`·`FaceBlurEditorTests.swift` (신규) | Android 31개 중 29개 + iOS 5개(CGImage 왕복, 작업 이미지 크기·회전, Vision 좌표 뒤집기, 회전별 크기, 설정 저장) |

### 정한 것

- 모자이크·검출·미리보기·업로드는 모두 **작업 이미지**(방향을 바로 세우고 긴 변 2048px 이하, sRGB) 기준이다. 검출 좌표 변환은 이 그림 하나로만 한다.
- 가린 곳이 **없으면** 기존 경로 그대로 원본을 올린다(지금처럼 원본 해상도). 가린 곳이 **있으면** 작업 이미지에 모자이크를 넣은 JPEG 만 올리고, 만들지 못하면 원본을 대신 올리지 않는다(올리기 실패로 남음).
- Android `BlurMode.NONE` 은 Swift 에서 `.tapOnly` 로 이름을 바꿨다(`.none` 이 옵셔널 nil 과 헷갈려 테스트가 조용히 틀릴 수 있어서). 설정 저장값(rawValue)은 Android 와 같은 `AUTO/ALL/NONE/OFF`.
- 크기가 맞지 않는 입력·음수 비율·빈 이미지 크기는 Android 는 예외, iOS 는 `precondition` 이라 그 2개 테스트(`rejectsMismatchedSize`, `rejectsEmptyImage`)는 옮기지 않았다.
- EXIF(C1): 업로드 JPEG 는 모두 CGImage 에서 새로 인코딩해서 위치 등 메타데이터가 없다.
- 새 아이콘·에셋 없음(기존 `close`·`check` 사용). 새 외부 SDK 없음(Vision 은 기본 프레임워크).
- 작업 이미지를 못 만드는 경우(크기 0 사진)는 기능을 끈 것처럼 원본 화면·경로를 쓴다 — 크롭 뒤 사진이라 실제로는 거의 없다.

### Mac·실기기 확인 목록

1. `xcodegen generate` (새 파일 반영) → 빌드 → `HAWETests` 전체 통과. 특히 `MosaicTests.testImageAdapterBlursOnlySelectedPixels`(CGImage 왕복이 픽셀 그대로인지)가 실패하면 알려 주세요.
2. 마이페이지 → "사진 설정": 4가지 중 고르면 체크가 옮겨 가고, 앱을 껐다 켜도 유지.
3. "추천" 설정에서 갤러리 발굴(`PHOTO_GALLERY`) 미션: 사진을 고르면 "얼굴을 찾고 있어요…" → 찾은 얼굴이 모두 모자이크된 채로 보임. 지금 이 순간·색깔 사냥: 상자만 보이고 누른 얼굴만 가려짐.
4. 상자 탭으로 켜고 끄기, "영역 추가" → 사진 위 드래그로 직접 가리기, 직접 그린 영역의 X 로 지우기, "모두 가리기/모두 풀기".
5. 찾는 동안 올리기 버튼이 "얼굴 찾는 중..."으로 잠김. 다시 찍기 후 새 사진에서 처음부터 다시 찾음.
6. 수동 검수(각 5장, 결과를 이 문서에 기록): 얼굴 1/3/10명, 측면, 마스크, 어두운 사진 — 찾은 수/실제 수.
7. 가린 채로 올린 뒤 서버에서 사진을 내려받아 얼굴이 알아볼 수 없게 모자이크됐는지(덮개가 아니라 픽셀이 바뀌었는지) 확인.
8. 가로로 찍은 사진·앨범의 회전된 사진에서 상자가 얼굴 위치에 맞는지.
9. "사용 안 함"이면 편집 단계 없이 예전처럼 바로 올리기.
10. VoiceOver: 상자마다 "얼굴 1, 가림, 누르면 풀어요" 식으로 읽고, 직접 그린 영역 지우기 버튼을 읽음.
