import Foundation
import Observation

/// 업적 한 칸: 전체 목록의 항목 + 내가 받았으면 그 기록(상태·대표 여부). (Android `Achievement`)
struct Achievement: Identifiable, Equatable {
    let badge: CatalogBadge
    var owned: MyBadge?

    var id: String { badge.code }
    var earned: Bool { owned != nil || badge.earned }
    var earnedAt: Date? { owned?.earnedAt ?? badge.earnedAt }
    var featured: Bool { owned?.featured == true }
}

/// 업적 화면 규칙 (TODO_4/I4, Android `Achievements.kt` 를 옮겼어요)
enum Achievements {
    /// 대표 배지가 누구에게 보이는지 한 번 알려요.
    static let featuredNotice = "대표 배지는 같은 그룹 친구들에게 보여요"

    /// 전체 목록에 내 기록을 붙이고 `sort` 순서로 늘어놔요. 전체 목록에 없는 내 기록은 보이지 않아요.
    static func merge(catalog: [CatalogBadge], mine: [MyBadge]) -> [Achievement] {
        let owned = Dictionary(mine.map { ($0.code, $0) }, uniquingKeysWith: { first, _ in first })
        return sort(catalog.map { Achievement(badge: $0, owned: owned[$0.code]) })
    }

    /// 받은 업적을 먼저(최근에 받은 순), 그다음 아직 못 받은 업적(진행도가 높은 순). 같으면 서버 목록 순서 그대로예요.
    static func sort(_ items: [Achievement]) -> [Achievement] {
        let earned = items.enumerated().filter { $0.element.earned }
            .sorted { a, b in
                let left = a.element.earnedAt ?? .distantPast, right = b.element.earnedAt ?? .distantPast
                return left != right ? left > right : a.offset < b.offset
            }
        let locked = items.enumerated().filter { !$0.element.earned }
            .sorted { a, b in
                let left = progressFraction(a.element.badge.progress, target: a.element.badge.target)
                let right = progressFraction(b.element.badge.progress, target: b.element.badge.target)
                return left != right ? left > right : a.offset < b.offset
            }
        return (earned + locked).map(\.element)
    }

    /// 진행 막대 비율(0~1). 목표가 0 이하이거나 진행도가 범위를 벗어나도 막대가 넘치지 않아요.
    static func progressFraction(_ progress: Int, target: Int) -> Double {
        target <= 0 ? 0 : Double(progress.clamped(to: 0...target)) / Double(target)
    }

    /// "3 / 10" — 목표를 넘거나 음수인 진행도는 잘라서 보여요.
    static func progressText(_ progress: Int, target: Int) -> String {
        let goal = max(target, 0)
        return "\(progress.clamped(to: 0...goal)) / \(goal)"
    }

    /// 상세 시트의 기록 상태 문구. 비난·불안·과장 문구를 쓰지 않아요.
    static func statusText(_ status: BadgeChainStatus) -> String {
        switch status {
        case .recording: "기록 준비 중이에요"
        case .onChain: "블록체인에 기록됐어요"
        case .failed: "기록을 다시 시도하고 있어요"
        }
    }

    /// "블록체인에서 확인" 버튼으로 열 주소. 블록체인에 기록됐고 http(s) 주소일 때만 있어요.
    static func explorerLink(_ badge: MyBadge?) -> URL? {
        guard let badge, badge.status == .onChain,
              let text = badge.explorerURL?.trimmingCharacters(in: .whitespaces),
              text.hasPrefix("https://") || text.hasPrefix("http://") else { return nil }
        return URL(string: text)
    }

    /// "2026년 11월 3일" (서울 날짜)
    static func earnedDateText(_ date: Date) -> String {
        let day = DataStore.calendar.dateComponents([.year, .month, .day], from: date)
        return "\(day.year ?? 0)년 \(day.month ?? 0)월 \(day.day ?? 0)일"
    }

    /// 상세 시트의 대표 배지 버튼. 받은 업적에만 보여요.
    enum FeaturedAction: String {
        case set = "대표 배지로 설정"
        case clear = "대표 해제"
    }

    static func featuredAction(_ item: Achievement) -> FeaturedAction? {
        guard item.earned else { return nil }
        return item.featured ? .clear : .set
    }

    /// 화면 낭독용: 이름, 받았는지(또는 진행도), 대표인지
    static func description(_ item: Achievement) -> String {
        [
            item.badge.name,
            item.earned ? "받음" : "아직 못 받음, 진행 \(progressText(item.badge.progress, target: item.badge.target))",
            item.featured ? "대표 배지" : nil,
        ]
        .compactMap { $0 }
        .joined(separator: ", ")
    }

    /// 멤버 대표 배지 — 이름과 등급만
    static func featuredLabel(_ badge: FeaturedBadge) -> String {
        "\(badge.name) · \(badge.tier.label)"
    }

    /// 업적 그림. 디자인이 나오면 `imageKey` 별 아이콘을 `icons` 에 넣어요.
    /// 서버에 새 업적이 생겨 앱이 모르는 키가 와도 기본 아이콘으로 보여요.
    static func icon(_ imageKey: String) -> HIcon {
        icons[imageKey] ?? .badgeTemp
    }

    private static let icons: [String: HIcon] = [:]

    /// 전체 업적 중 받은 수 — 마이페이지 "업적 3 / 13"
    static func earnedSummary(_ catalog: [CatalogBadge]) -> String {
        "\(catalog.filter(\.earned).count) / \(catalog.count)"
    }
}

enum AchievementsState: Equatable {
    case loading
    case loaded([Achievement])
    /// `offline` 이면 네트워크 문제, 아니면 서버 문제
    case failed(offline: Bool)
}

/// 업적 화면 상태 (Android `AchievementsController`). 전체 목록과 내 기록을 함께 받아 합쳐요.
/// 대표 배지를 바꾸면 서버가 정한 대표(직접 고른 것 또는 가장 높은 등급)를 다시 받아 와요.
@MainActor
@Observable
final class AchievementsController {
    private(set) var state: AchievementsState = .loading
    /// 대표 배지를 바꾸는 중 — 버튼을 잠가요
    private(set) var saving = false

    @ObservationIgnored private let loadCatalog: () async throws -> [CatalogBadge]
    @ObservationIgnored private let loadMine: () async throws -> [MyBadge]
    @ObservationIgnored private let saveFeatured: (String?) async throws -> Void

    init(
        loadCatalog: @escaping () async throws -> [CatalogBadge],
        loadMine: @escaping () async throws -> [MyBadge],
        saveFeatured: @escaping (String?) async throws -> Void
    ) {
        self.loadCatalog = loadCatalog
        self.loadMine = loadMine
        self.saveFeatured = saveFeatured
    }

    /// 받은 업적 수 (하나도 없으면 "미션을 제출하면 첫 업적을 받아요")
    var earnedCount: Int {
        guard case .loaded(let items) = state else { return 0 }
        return items.filter(\.earned).count
    }

    func load() async {
        if case .loaded = state {} else { state = .loading }
        do {
            let catalog = try await loadCatalog()
            let mine = try await loadMine()
            state = .loaded(Achievements.merge(catalog: catalog, mine: mine))
        } catch is CancellationError {
        } catch {
            // 이미 보이는 목록이 있으면 그대로 둬요
            if case .loaded = state { return }
            state = .failed(offline: error is NetworkError)
        }
    }

    /// 대표 배지를 `code` 로 바꾸거나(nil 이면 해제) 결과 안내 문구를 돌려줘요. 바꾸는 중이면 nil.
    func changeFeatured(_ code: String?) async -> String? {
        guard !saving else { return nil }
        saving = true
        defer { saving = false }
        do {
            try await saveFeatured(code)
            let mine = try? await loadMine()
            if case .loaded(let items) = state {
                if let mine {
                    state = .loaded(Achievements.merge(catalog: items.map(\.badge), mine: mine))
                } else {
                    state = .loaded(items.map { item in
                        var copy = item
                        copy.owned?.featured = code != nil && item.badge.code == code
                        return copy
                    })
                }
            }
            return code == nil ? "대표를 해제했어요. 가장 높은 등급이 자동으로 보여요" : "대표 배지로 설정했어요"
        } catch is CancellationError {
            return nil
        } catch {
            return error.userMessage
        }
    }
}
