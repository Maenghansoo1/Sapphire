import Foundation

struct BadgeCatalogDTO: Decodable {
    let code: String
    let name: String?
    let description: String?
    let tier: String?
    let imageKey: String?
    let target: Int?
    let progress: Int?
    let earned: Bool?
    let earnedAt: String?
}

struct MyBadgeDTO: Decodable {
    let code: String
    let name: String?
    let description: String?
    let tier: String?
    let imageKey: String?
    let earnedAt: String?
    let status: String?
    let tokenId: String?
    let explorerUrl: String?
    let featured: Bool?
}

struct FeaturedBadgeDTO: Decodable {
    let code: String
    let name: String?
    let tier: String?
    let imageKey: String?

    /// 코드가 비어 있으면 대표 배지가 없는 것으로 봐요.
    var model: FeaturedBadge? {
        code.trimmingCharacters(in: .whitespaces).isEmpty ? nil : FeaturedBadge(code: code, name: name ?? "", tier: .fromServer(tier))
    }
}

/// `code` 가 nil 이면 `{}` 로 가고 서버는 해제로 받아요.
struct FeaturedBadgeRequestDTO: Encodable {
    let code: String?
}

/// 업적 (TODO_4/I4, 서버 TODO_3/A4 · Android `BadgeRepository`). 지갑·주소·키는 다루지 않아요.
final class BadgeRepository: Sendable {
    private let api: APIClient

    init(api: APIClient) {
        self.api = api
    }

    /// 전체 업적과 진행도에 내가 받은 배지 정보(기록 상태·대표 여부)를 합쳐요. 순서는 서버 카탈로그 순서예요.
    func achievements() async throws -> [Achievement] {
        async let catalog: [BadgeCatalogDTO] = api.get("/api/badges/catalog")
        async let mine: [MyBadgeDTO] = api.get("/api/me/badges")
        return try await Self.merge(catalog: catalog, mine: mine)
    }

    /// 대표 배지를 정해요. nil 이면 해제(서버가 가장 높은 등급을 대신 보여 줘요).
    func setFeatured(_ code: String?) async throws {
        try await api.putNoContent("/api/me/badges/featured", body: FeaturedBadgeRequestDTO(code: code))
    }

    static func merge(catalog: [BadgeCatalogDTO], mine: [MyBadgeDTO]) -> [Achievement] {
        let owned = Dictionary(mine.map { ($0.code, $0) }, uniquingKeysWith: { first, _ in first })
        return catalog.map { item in
            let badge = owned[item.code]
            let earned = item.earned == true || badge != nil
            let name = item.name.flatMap { $0.isEmpty ? nil : $0 } ?? badge?.name ?? ""
            let description = item.description.flatMap { $0.isEmpty ? nil : $0 } ?? badge?.description ?? ""
            return Achievement(
                code: item.code, name: name, description: description, tier: .fromServer(item.tier),
                target: item.target ?? 0, progress: item.progress ?? 0, earned: earned,
                earnedAt: (badge?.earnedAt ?? item.earnedAt).flatMap(ServerDate.instant),
                status: earned ? .fromServer(badge?.status) : nil,
                explorerURL: badge?.status == BadgeChainStatus.onChain.rawValue ? badge?.explorerUrl : nil,
                featured: badge?.featured == true
            )
        }
    }
}
