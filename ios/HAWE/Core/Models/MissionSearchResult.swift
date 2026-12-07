import Foundation

/// 검색 결과에서 실제로 겹친 낱말. `viaExpansion` 이 true 면 AI 가 넓혀 준 낱말이에요 (TODO_2/B2).
struct SearchTerm: Equatable {
    let term: String
    let viaExpansion: Bool
}

/// 지난 미션 검색 결과 한 줄 (TODO_4/I2, 서버 `GET /api/search/missions`). 점수는 없어요. (Android `MissionSearchResult`)
/// `content` 의 대상 자리는 서버가 이미 "친구"로 바꿔 줘요. `type` 은 앱이 모르는 틀이면 nil.
struct MissionSearchResult: Identifiable, Equatable {
    let missionID: Int
    let groupID: Int
    let groupName: String
    let content: String
    let type: MissionType?
    let template: String
    /// 그날 서울 0시
    let missionDate: Date
    let matchedTerms: [SearchTerm]
    let expanded: Bool
    let submitted: Bool

    var id: Int { missionID }
}
