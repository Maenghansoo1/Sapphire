import Foundation

/// 지난 미션 검색 (TODO_4/I2, Android `SearchRepository`). 검색어는 이 기기에 저장하지 않아요.
final class SearchRepository: Sendable {
    private let api: APIClient

    init(api: APIClient) {
        self.api = api
    }

    /// `query` 는 `checkSearchQuery` 를 통과한 2~50자. `groupID` 가 nil 이면 내 모든 그룹.
    func searchMissions(query: String, groupID: Int? = nil, limit: Int = 20) async throws -> [MissionSearchResult] {
        var path = "/api/search/missions?q=\(Self.encode(query))"
        if let groupID { path += "&groupId=\(groupID)" }
        path += "&limit=\(limit)"
        let response: [MissionSearchDTO] = try await api.get(path)
        return response.compactMap(Self.model)
    }

    /// 날짜를 못 읽는 항목만 버려요 (크래시 없음).
    static func model(_ dto: MissionSearchDTO) -> MissionSearchResult? {
        guard let date = ServerDate.day(dto.missionDate) else { return nil }
        let template = dto.template ?? ""
        return MissionSearchResult(
            missionID: dto.missionId,
            groupID: dto.groupId,
            groupName: dto.groupName ?? "",
            content: dto.content,
            type: MissionType(media: String(template.prefix { $0 != "_" })),
            template: template,
            missionDate: date,
            matchedTerms: (dto.matchedTerms ?? []).map { SearchTerm(term: $0.term, viaExpansion: $0.viaExpansion ?? false) },
            expanded: dto.expanded ?? false,
            submitted: dto.submitted ?? false
        )
    }

    /// 쿼리 값 — 영문·숫자·`-._~` 만 그대로 두고 나머지(한글·띄어쓰기)는 퍼센트 인코딩해요.
    static func encode(_ value: String) -> String {
        value.addingPercentEncoding(withAllowedCharacters: unreserved) ?? value
    }

    private static let unreserved = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~")
}
