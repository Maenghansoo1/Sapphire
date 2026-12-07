import Foundation

struct MyBadgeDTO: Decodable {
    let code: String
    let name: String
    let description: String?
    let tier: String?
    let imageKey: String?
    let earnedAt: String
    let status: String?
    let tokenId: String?
    let explorerUrl: String?
    let featured: Bool?
}

struct BadgeCatalogDTO: Decodable {
    let code: String
    let name: String
    let description: String?
    let tier: String?
    let imageKey: String?
    let target: Int?
    let progress: Int?
    let earned: Bool?
    let earnedAt: String?
}

struct FeaturedBadgeDTO: Decodable {
    let code: String
    let name: String
    let tier: String?
    let imageKey: String?

    var model: FeaturedBadge {
        FeaturedBadge(code: code, name: name, tier: BadgeTier(wire: tier), imageKey: imageKey ?? "")
    }
}

/// `code` 가 nil 이면 대표 해제 — 가장 높은 등급이 자동으로 보여요. (서버는 `{"code":null}` 을 해제로 읽어요)
struct FeaturedBadgeRequestDTO: Encodable {
    let code: String?

    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(code, forKey: .code)
    }

    private enum CodingKeys: String, CodingKey { case code }
}

/// 업적 (TODO_4/I4, Android `BadgeRepository`, 서버 TODO_3/A4). 지갑·주소·키는 앱에 오지 않고 저장하지도 않아요.
final class BadgeRepository: Sendable {
    private let api: APIClient

    init(api: APIClient) {
        self.api = api
    }

    func myBadges() async throws -> [MyBadge] {
        let response: [MyBadgeDTO] = try await api.get("/api/me/badges")
        return response.compactMap { Self.model($0) }
    }

    func catalog() async throws -> [CatalogBadge] {
        let response: [BadgeCatalogDTO] = try await api.get("/api/badges/catalog")
        return response.map { Self.model($0) }
    }

    /// 대표 배지를 바꿔요(204). `code` 가 nil 이면 해제. 받지 않은 업적이면 서버가 `BADGE_NOT_EARNED` 를 줘요.
    func setFeatured(_ code: String?) async throws {
        try await api.putNoContent("/api/me/badges/featured", body: FeaturedBadgeRequestDTO(code: code))
    }

    /// 받은 시각을 못 읽는 항목만 버려요(크래시 없음).
    static func model(_ dto: MyBadgeDTO) -> MyBadge? {
        guard let earnedAt = ServerDate.instant(dto.earnedAt) else { return nil }
        return MyBadge(code: dto.code, name: dto.name, description: dto.description ?? "", tier: BadgeTier(wire: dto.tier),
                       imageKey: dto.imageKey ?? "", earnedAt: earnedAt, status: BadgeChainStatus(wire: dto.status),
                       tokenID: dto.tokenId, explorerURL: dto.explorerUrl, featured: dto.featured ?? false)
    }

    static func model(_ dto: BadgeCatalogDTO) -> CatalogBadge {
        CatalogBadge(code: dto.code, name: dto.name, description: dto.description ?? "", tier: BadgeTier(wire: dto.tier),
                     imageKey: dto.imageKey ?? "", target: dto.target ?? 0, progress: dto.progress ?? 0,
                     earned: dto.earned ?? false, earnedAt: dto.earnedAt.flatMap(ServerDate.instant))
    }
}
