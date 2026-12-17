# TODO_4 — 앱 남은 작업 모음 (iOS 이식 + Android)

작성: 2026-11-30. `docs/TODO/TODO_2/`(AI 신규 기능)와 `docs/TODO/TODO_3/`(업적 배지)에 흩어져 있던 iOS 이식 계획과, 서버 쪽은 끝났지만 앱 화면이 남은 Android 작업(`TODO_3/A6` → A1)을 한곳에 모았다. 담당은 경환(팀에서 Mac·아이폰이 경환뿐). 이식 기준은 이미 구현된 Android 이고, 이식 방식은 [`docs/TODO/TODO_1/3번_경환/A5(완료)-ios-port.md`](<../TODO_1/3번_경환/A5(완료)-ios-port.md>) 를 따른다.

> 번호 체계: **I = iOS, A = Android.** 각 파일 안의 A1·B3·C3 같은 번호는 원래 TODO 기준이다(파일 맨 위에 원래 위치를 적어 두었다). 대화·커밋에서는 `TODO_4/I1` 처럼 부른다.

## 단위 목록

| ID | 원래 위치 | 내용 | 규모 | 시작 조건 (Android 쪽) |
|---|---|---|---|---|
| I1 | `TODO_2/A4` | 그리는 중 실시간 AI 판단 (Core ML) | M | `TODO_2/A2` Android 말풍선 화면 |
| I2 | `TODO_2/B6` | 지난 미션 찾기 화면 | M | `TODO_2/B3` Android 검색 화면 |
| I3 | `TODO_2/C4` | 사진 얼굴 자동 블러 (Vision) | L | `TODO_2/C3` Android 검출·편집 화면 |
| I4 | `TODO_3/A7` | 업적 화면 + 대표 배지 | M | `TODO_4/A1` Android 업적 화면, `TODO_3/A4` 배지 API |
| A1 | `TODO_3/A6` (+ `TODO_3/D2` 앱 탐색기 버튼 확인) | Android 업적 화면 + 대표 배지 선택·멤버 프로필 노출 | M | `TODO_3/A4` 배지 API (서버 완료) — 바로 시작 가능, Android 빌드는 JDK 21 |

진행 상태는 다른 TODO 와 같이 **파일 이름으로만** 표시한다: 코드가 들어갔으면 `(코드완료)`, 실기기 확인까지 끝나면 `(완료)`.

규모: S ≤ 0.5일, M ≈ 1~2일, L ≈ 3일 이상(한 사람 기준 대략치).

## 권장 순서

```
I1 (실기기 확인) → I2 → I3 → I4 (Android 업적 화면 A1 이 나온 뒤)
A1 (Android) 은 iOS 줄과 독립적으로 바로 진행 가능
```

- I2·I3 은 Android 쪽 코드가 이미 있어 바로 시작할 수 있다. 서로 화면이 겹치지 않아 순서는 바꿔도 된다.
- A1 은 서버 API 가 이미 있어 바로 시작할 수 있다. I4 는 A1(Android 업적 화면)이 끝나야 시작한다. 결정 8(대표 배지 노출)은 `docs/TODO/TODO_3/00-README.md` 참고.

## 공통 규칙

- (iOS 항목) **Mac + Xcode 필요.** `ios/` 에서 `xcodegen generate` 후 빌드·`HAWETests` 실행. Windows PC 에서 초안을 쓰면 컴파일이 안 되므로 "미컴파일"이라고 적고 Mac 에서 확인한다.
- Android 와 값·문구·상태 규칙을 똑같이 맞춘다. 각 파일에 적힌 Android 테스트 케이스를 XCTest 로 그대로 옮긴다.
- 그림·사진·검출 결과·검색어를 기기 밖으로 보내거나 따로 저장하지 않는다(각 파일 Constraints).
- 새 외부 SDK 를 넣지 않는다. Core ML·Vision·PencilKit 처럼 기본 프레임워크만 쓴다.
- 디자인(Figma)이 없는 아이콘·이미지는 에셋 카탈로그 한 곳에 모으고 `임시` 로 표시한다.

## 겹치는 파일 주의

| 영역 | 겹치는 단위 | 조치 |
|---|---|---|
| 그림 미션 화면 (`DrawMissionView.swift`) | I1 | 다른 그림 화면 작업과 순차 |
| 사진 미션 화면, 설정 화면 | I3 | 설정 저장 방식은 기존 코드 확인 후 맞춤 |
| 홈·내비게이션 진입점 | I2, I4 (Android 는 A1) | 동시에 고치지 않고 순차 |
| 마이페이지·알림 화면, 그룹 멤버 모델 | I4, A1(Android 쪽) | 알 수 없는 알림 타입이 와도 목록이 깨지지 않게 |

## 참고

- `docs/TODO/TODO_1/3번_경환/A5(완료)-ios-port.md`(iOS 일괄 이식)는 항목 0~10 이식을 마친 묶음 계획이라 그 자리에 두고, 이식 방식 참고로만 쓴다.
- 기능 설명: [`docs/FEATURE/AI_FEATURES.md`](../../FEATURE/AI_FEATURES.md) §1~§3 (I1~I3), [`docs/FEATURE/BLOCKCHAIN_BADGES.md`](../../FEATURE/BLOCKCHAIN_BADGES.md) (I4).
