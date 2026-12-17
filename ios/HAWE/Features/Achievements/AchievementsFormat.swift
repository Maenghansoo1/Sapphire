import Foundation

/// 업적 화면 문구·정렬·진행도 규칙 (Android `AchievementsLogic.kt` 와 같아요)
enum AchievementsFormat {
    /// 대표 배지를 고르지 않았을 때 다른 사람에게 보이는 배지 안내 (서버 `FeaturedBadgeSelector`)
    static let featuredAutoNote = "대표 배지를 고르지 않으면 가장 높은 등급의 배지가 보여요"
    /// 대표 배지가 누구에게 보이는지 한 번 알려요.
    static let featuredPublicNote = "대표 배지는 같은 그룹 친구들에게 보여요"

    /// 상세 시트의 기록 상태 문구. 과장하거나 불안하게 하는 말은 쓰지 않아요.
    static func statusText(_ status: BadgeChainStatus) -> String {
        switch status {
        case .recording: "기록 준비 중이에요"
        case .onChain: "블록체인에 기록됐어요"
        case .failed: "기록을 다시 시도하고 있어요"
        }
    }

    /// 진행 막대 비율 0~1. 받은 업적은 늘 1, 목표가 0 이하면 0.
    static func progressFraction(_ achievement: Achievement) -> Double {
        if achievement.earned { return 1 }
        guard achievement.target > 0 else { return 0 }
        return min(1, max(0, Double(achievement.progress) / Double(achievement.target)))
    }

    /// "3 / 10". 진행도는 0 ~ 목표로 잘라요.
    static func progressText(_ achievement: Achievement) -> String {
        let target = max(0, achievement.target)
        let progress = achievement.earned ? target : min(target, max(0, achievement.progress))
        return "\(progress) / \(target)"
    }

    /// 받은 업적 최신순 → 못 받은 업적은 진행률 높은 순. 같으면 서버 카탈로그 순서 그대로예요.
    static func sorted(_ items: [Achievement]) -> [Achievement] {
        let indexed = Array(items.enumerated())
        let earned = indexed.filter { $0.element.earned }.sorted {
            let left = $0.element.earnedAt ?? .distantPast, right = $1.element.earnedAt ?? .distantPast
            return left != right ? left > right : $0.offset < $1.offset
        }
        let locked = indexed.filter { !$0.element.earned }.sorted {
            let left = progressFraction($0.element), right = progressFraction($1.element)
            return left != right ? left > right : $0.offset < $1.offset
        }
        return (earned + locked).map(\.element)
    }

    /// "2026.11.30 획득" (서울 날짜)
    static func earnedDateText(_ date: Date) -> String {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TodayMission.seoul
        let parts = calendar.dateComponents([.year, .month, .day], from: date)
        return "\(parts.year ?? 0).\(parts.month ?? 0).\(parts.day ?? 0) 획득"
    }

    /// VoiceOver 용: 이름, 등급, 받았는지, 진행도, 대표 여부
    static func accessibilityText(_ achievement: Achievement) -> String {
        [achievement.name, "\(achievement.tier.label) 등급",
         achievement.earned ? "획득함" : "아직 못 받음 \(progressText(achievement))",
         achievement.featured ? "대표 배지" : nil]
            .compactMap { $0 }
            .joined(separator: ", ")
    }

    /// "블록체인에서 확인" 버튼 주소. 기록됐고 http(s) 주소가 있을 때만 보여요.
    static func explorerLink(_ achievement: Achievement) -> URL? {
        guard achievement.status == .onChain, let text = achievement.explorerURL,
              text.hasPrefix("https://") || text.hasPrefix("http://") else { return nil }
        return URL(string: text)
    }

    /// 대표 배지를 `code` 로 바꾼 목록(nil 이면 모두 해제). 서버 응답을 기다리지 않고 바로 보여 줄 때 써요.
    static func withFeatured(_ items: [Achievement], code: String?) -> [Achievement] {
        items.map { item in
            var copy = item
            copy.featured = code != nil && item.code == code && item.earned
            return copy
        }
    }
}
