# HA'WE 백엔드 리팩터링 계획

> 담당: 김찬희 · 상태: **①·② 완료**(커밋 `fe27456`, 2026-12-07) · ③·④ 미착수(여유 시 과제)
> 원칙: 기능 변경 없이 구조만 개선 → 기존 백엔드 테스트(363개)로 회귀 검증

## 요약

| 우선순위 | 대상 | 현재 문제 | 리팩터링 방향 | 발표용 Before → After |
|---|---|---|---|---|
| ① | 그룹 멤버 권한 검사 | 멤버 여부 검사가 5~6개 서비스에 22곳 분산, 서비스마다 `requireMember` 중복 정의 | `GroupAccessGuard` 공통 컴포넌트로 추출 | 권한 검사 22곳 → 1곳 |
| ② | `GroupService` (463줄, 최대) | 생성·설정·초대·가입·탈퇴·그룹장 위임이 한 클래스에 집중 | `GroupService` / `InviteService` / `MembershipService`로 책임 분리 | 463줄 클래스 1개 → 3개 |
| ③ | 실험 리포트 서비스 2개 | `ExperimentReportService`(234줄)·`TemplatePolicyReportService`(257줄) 집계 로직 유사 | 공통 집계 컴포넌트 추출 | (여유 시) |
| ④ | 프로필 이미지 URL 변환 | `storage.publicUrl()` 호출이 8개 파일 11곳 반복 | 응답 변환 매퍼로 일원화 | (여유 시) |

## ① 그룹 멤버 권한 검사 공통화

**현재**
- `GroupService`, `GroupProfileService`, `MissionService`, `SubmissionService`, `MissionSearchService` 등에 `requireMember` / `requireGroup`이 각각 private 메서드로 존재
- `NOT_GROUP_MEMBER` 등 검사·예외 처리 코드 22곳

**변경**
1. `group/service/GroupAccessGuard` 생성
   - `requireGroup(groupId)` → `Group`
   - `requireMember(groupId, userId)` → `GroupMember`
   - `requireOwner(groupId, userId)`
2. 각 서비스의 private `require*` 메서드를 Guard 호출로 교체
3. 예외 코드(`GroupErrorCode`)는 그대로 유지 → API 응답 변화 없음

**검증**: 그룹·미션·제출·검색 관련 기존 테스트 통과 + Guard 단위 테스트 추가

## ② GroupService 책임 분리

**현재 (`group/service/GroupService.java`, 463줄)**
- 목록·생성·조회·설정 / 초대코드 재발급·미리보기 / 가입·탈퇴·그룹장 위임

**변경**

| 클래스 | 담당 메서드 |
|---|---|
| `GroupService` | `listMyGroups`, `createGroup`, `getGroup`, `updateSettings` |
| `InviteService` | `reissueInviteCode`, `previewInvite` |
| `MembershipService` | `join`, `listMembers`, `leaveGroup`(그룹장 위임 포함) |

- 컨트롤러는 URL 변경 없이 주입 대상만 교체
- 공통 검사는 ①의 `GroupAccessGuard` 사용

**검증**: `group` 패키지 테스트 + 회원 탈퇴(`withdraw`) 연동 테스트 통과

## ③ 실험 리포트 집계 공통화 (여유 시)
- 두 리포트의 "닫힌 미션 조회 → 참여율 집계" 흐름을 공통 컴포넌트로 추출
- 리포트별 차이(실험군 비교 / 정책 비교)만 각 서비스에 남김

## ④ 이미지 URL 변환 일원화 (여유 시)
- `storage.publicUrl()` + 그룹 프로필 override 우선 규칙을 `ProfileImageResolver` 하나로 통합

## 결과 (2026-12-17)

| 항목 | 결과 |
|---|---|
| ① 권한 검사 공통화 | `group/service/GroupAccessGuard`(53줄)로 모음. 그룹·미션·제출·검색·인사이트 등 11개 클래스가 Guard 를 쓰고, 서비스마다 따로 있던 `requireMember`/`requireGroup` 은 없앴다. 오류 코드·응답은 그대로. `GroupAccessGuardTests` 추가 |
| ② `GroupService` 분리 | 463줄 1개 → `GroupService`(275줄)·`InviteService`(105줄)·`MembershipService`(143줄). URL 변경 없음 |
| ③ 실험 리포트 공통화 | 미착수. 지금 리포트 서비스는 `ExperimentReportService` 하나뿐이다(`TemplatePolicyReportService` 는 밴딧 리포트 계획(TODO_2 D5)에 있던 이름으로, 만들지 않았다) — 공통화할 대상이 생기면 다시 본다 |
| ④ 이미지 URL 변환 일원화 | 미착수. `storage.publicUrl()` 호출이 여러 서비스에 남아 있다 |

## 일정 (안)

| 단계 | 내용 | 기한 |
|---|---|---|
| 1 | ① Guard 추출 + 테스트 | 12/10 |
| 2 | ② GroupService 분리 + 테스트 | 12/13 |
| 3 | 전체 테스트·AWS 재배포 확인 | 12/15 |
| 4 | 발표자료 Before/After 반영 | 12/17 |
