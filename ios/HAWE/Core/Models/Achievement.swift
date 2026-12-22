import Foundation

/// 업적 등급 (서버 `BadgeTier`). 모르는 값은 일반으로 봐요. (Android `BadgeTier`)
enum BadgeTier: String, Hashable {
    case common = "COMMON", rare = "RARE", epic = "EPIC"

    var label: String {
        switch self {
        case .common: "일반"
        case .rare: "희귀"
        case .epic: "특별"
        }
    }

    static func fromServer(_ value: String?) -> BadgeTier {
        value.flatMap { BadgeTier(rawValue: $0.uppercased()) } ?? .common
    }
}

/// 받은 업적의 기록 상태 (서버 정규화값). 모르는 값은 준비 중으로 봐요.
enum BadgeChainStatus: String, Hashable {
    case recording = "RECORDING", onChain = "ON_CHAIN", failed = "FAILED"

    static func fromServer(_ value: String?) -> BadgeChainStatus {
        value.flatMap { BadgeChainStatus(rawValue: $0.uppercased()) } ?? .recording
    }
}

/// 그룹 멤버 닉네임 옆에 보이는 대표 배지 (TODO_4/I4 결정 8)
struct FeaturedBadge: Hashable {
    let code: String
    let name: String
    let tier: BadgeTier
}

/// 업적 하나 — 전체 카탈로그 + 내가 받은 정보. 지갑·주소·키는 담지 않아요.
struct Achievement: Identifiable, Hashable {
    let code: String
    var name: String
    var description: String
    var tier: BadgeTier
    var target: Int
    var progress: Int
    var earned: Bool
    var earnedAt: Date? = nil
    var status: BadgeChainStatus? = nil
    var explorerURL: String? = nil
    var featured = false

    var id: String { code }
}
