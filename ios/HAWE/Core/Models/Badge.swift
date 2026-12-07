import Foundation

/// 업적 등급(서버 `tier`). 모르는 값은 `common` 으로 봐요. (Android `BadgeTier`)
enum BadgeTier: String {
    case common = "COMMON"
    case rare = "RARE"
    case epic = "EPIC"

    init(wire: String?) {
        self = wire.flatMap(BadgeTier.init(rawValue:)) ?? .common
    }

    var label: String {
        switch self {
        case .common: "일반"
        case .rare: "희귀"
        case .epic: "영웅"
        }
    }
}

/// 블록체인 기록 상태(서버가 정규화한 `status`). 지갑·코인 같은 개념은 화면에 내보이지 않아요.
/// 모르는 값은 `recording`(기록 준비 중)으로 봐요.
enum BadgeChainStatus: String {
    case recording = "RECORDING"
    case onChain = "ON_CHAIN"
    case failed = "FAILED"

    init(wire: String?) {
        self = wire.flatMap(BadgeChainStatus.init(rawValue:)) ?? .recording
    }
}

/// 내가 받은 업적(`GET /api/me/badges`). `tokenID`·`explorerURL` 은 `onChain` 일 때만 있어요.
struct MyBadge: Equatable {
    let code: String
    let name: String
    let description: String
    let tier: BadgeTier
    let imageKey: String
    let earnedAt: Date
    let status: BadgeChainStatus
    let tokenID: String?
    let explorerURL: String?
    /// 그룹 친구들에게 보이는 대표 배지(직접 고른 것, 안 골랐으면 가장 높은 등급)
    var featured: Bool
}

/// 전체 업적과 내 진행도(`GET /api/badges/catalog`). `progress` 는 받기 전에는 `target` 보다 작아요.
struct CatalogBadge: Equatable {
    let code: String
    let name: String
    let description: String
    let tier: BadgeTier
    let imageKey: String
    let target: Int
    let progress: Int
    let earned: Bool
    let earnedAt: Date?
}

/// 그룹 멤버의 대표 배지(`GroupMemberResponse.featuredBadge`). 이름·등급만 보여요(상태·체인 정보 없음).
struct FeaturedBadge: Hashable {
    let code: String
    let name: String
    let tier: BadgeTier
    let imageKey: String
}
