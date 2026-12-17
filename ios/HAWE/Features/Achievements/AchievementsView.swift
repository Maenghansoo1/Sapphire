import SwiftUI

/// 업적 (TODO_4/I4, Android `AchievementsScreen` 과 같은 화면 · 임시 UI: Figma 디자인이 정해지면 셀·메달만 바꿔요)
/// 3열 그리드 — 받은 업적 최신순, 못 받은 업적은 진행률 순. 누르면 상세 시트(설명·획득일·기록 상태·대표 배지 설정).
/// 지갑·주소·키·전송·구매는 보여 주지 않고, 금전적 가치를 떠올리게 하는 말도 쓰지 않아요.
struct AchievementsView: View {
    /// 업적 알림으로 들어오면 그 업적 상세를 바로 열어요.
    var focusCode: String? = nil

    @Environment(\.dismiss) private var dismiss
    @Environment(Services.self) private var services

    private enum Load: Equatable {
        case loading
        /// `offline` 이면 네트워크 문제
        case failed(offline: Bool)
        case loaded([Achievement])
    }

    private struct Selection: Identifiable {
        let id: String
    }

    @State private var load: Load = .loading
    @State private var retry = 0
    @State private var selection: Selection?
    @State private var focused = false
    @State private var saving = false
    @State private var toast: String?

    private var items: [Achievement] {
        if case .loaded(let items) = load { items } else { [] }
    }

    var body: some View {
        VStack(spacing: 0) {
            HNavBar("업적", leading: .back { dismiss() })
            content
        }
        .padding(.horizontal, HLayout.screenPaddingCompact)
        .background(.bg)
        .toolbar(.hidden, for: .navigationBar)
        .hToast($toast)
        .task(id: retry) { await reload() }
        .sheet(item: $selection) { selection in
            if let achievement = items.first(where: { $0.code == selection.id }) {
                AchievementDetailSheet(achievement: achievement, saving: saving) { toggleFeatured(achievement.code) }
            }
        }
    }

    @ViewBuilder
    private var content: some View {
        switch load {
        case .loading:
            ProgressView()
                .frame(maxWidth: .infinity, maxHeight: .infinity)
        case .failed(let offline):
            VStack(spacing: 16) {
                Text("업적을 불러오지 못했어요")
                    .font(.sectionTitle)
                    .foregroundStyle(.ink)
                Text(offline ? "네트워크 연결을 확인해 주세요" : "잠시 후 다시 시도해 주세요")
                    .font(.caption13)
                    .foregroundStyle(.textSecondary)
                HButton("다시 시도") { retry += 1 }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        case .loaded(let items):
            grid(items)
        }
    }

    private func grid(_ items: [Achievement]) -> some View {
        let earned = items.filter(\.earned).count
        return ScrollView {
            VStack(alignment: .leading, spacing: 4) {
                Text("\(earned) / \(items.count)개 획득")
                    .font(.sectionTitle)
                    .foregroundStyle(.ink)
                Text(earned == 0 ? "미션을 제출하면 첫 업적을 받아요" : "업적을 누르면 자세히 볼 수 있어요")
                    .font(.caption13)
                    .foregroundStyle(.textSecondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, 12)
            .padding(.bottom, 16)

            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 12, alignment: .top), count: 3), spacing: 20) {
                ForEach(items) { item in
                    AchievementCell(achievement: item) { selection = Selection(id: item.code) }
                }
            }
            .padding(.bottom, 32)
        }
        .scrollBounceBehavior(.basedOnSize)
    }

    private func reload() async {
        if case .loaded = load {} else { load = .loading }
        do {
            let loaded = try await services.badges.achievements()
            load = .loaded(AchievementsFormat.sorted(loaded))
            if !focused, let focusCode, loaded.contains(where: { $0.code == focusCode }) {
                focused = true
                selection = Selection(id: focusCode)
            }
        } catch is CancellationError {
        } catch {
            if case .loaded = load {
                toast = error.userMessage
            } else {
                load = .failed(offline: error is NetworkError)
            }
        }
    }

    /// 대표로 정하거나, 이미 대표면 해제해요. 먼저 화면에 반영하고 서버가 거절하면 되돌려요. 받지 않은 업적은 무시해요.
    private func toggleFeatured(_ code: String) {
        guard !saving, let target = items.first(where: { $0.code == code }), target.earned else { return }
        let next = target.featured ? nil : code
        let before = items
        load = .loaded(AchievementsFormat.withFeatured(before, code: next))
        saving = true
        Task {
            defer { saving = false }
            do {
                try await services.badges.setFeatured(next)
                toast = next == nil ? "대표 배지를 해제했어요" : "대표 배지로 정했어요"
            } catch {
                if case .loaded = load { load = .loaded(before) }
                toast = error.userMessage
            }
        }
    }
}

/// 서버 배지 이미지와 같은 등급 색 (`#64748b` · `#2563eb` · `#9333ea`)
extension BadgeTier {
    var color: Color {
        switch self {
        case .common: Color(hex: 0x64748B)
        case .rare: Color(hex: 0x2563EB)
        case .epic: Color(hex: 0x9333EA)
        }
    }
}

/// 업적 메달 (임시) — 받으면 등급 색, 못 받으면 회색 자물쇠
struct BadgeMedal: View {
    let tier: BadgeTier
    let earned: Bool
    var size: CGFloat = 64

    var body: some View {
        Circle()
            .fill(earned ? tier.color.opacity(0.12) : Color.surfaceStrong)
            .overlay(Circle().strokeBorder(earned ? tier.color : Color.line, lineWidth: 2))
            .overlay {
                HIconView(icon: earned ? .badgeTemp : .lock, size: size * 0.5, color: earned ? tier.color : .textTertiary)
            }
            .frame(width: size, height: size)
            .accessibilityHidden(true)
    }
}

private struct AchievementCell: View {
    let achievement: Achievement
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 6) {
                BadgeMedal(tier: achievement.tier, earned: achievement.earned)
                    .overlay(alignment: .topTrailing) {
                        if achievement.featured {
                            Text("대표")
                                .font(.plex(10, .semibold))
                                .foregroundStyle(.onAccent)
                                .padding(.horizontal, 5)
                                .padding(.vertical, 2)
                                .background(.accent, in: Capsule())
                                .offset(x: 8, y: -4)
                        }
                    }
                Text(achievement.name)
                    .font(.plex(13, .semibold))
                    .foregroundStyle(achievement.earned ? Color.ink : Color.textSecondary)
                    .lineLimit(2)
                    .multilineTextAlignment(.center)
                if achievement.earned {
                    Text(achievement.tier.label)
                        .font(.caption12)
                        .foregroundStyle(achievement.tier.color)
                } else {
                    ProgressView(value: AchievementsFormat.progressFraction(achievement))
                        .tint(.accent)
                        .frame(width: 56)
                    Text(AchievementsFormat.progressText(achievement))
                        .font(.caption12)
                        .foregroundStyle(.textTertiary)
                }
            }
            .frame(maxWidth: .infinity)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(AchievementsFormat.accessibilityText(achievement))
        .accessibilityAddTraits(.isButton)
    }
}

private struct AchievementDetailSheet: View {
    let achievement: Achievement
    let saving: Bool
    let onToggleFeatured: () -> Void
    /// 탐색기는 시트 위에 Safari View 로 열어요.
    @State private var openedLink: WebLink?

    var body: some View {
        ScrollView {
            VStack(spacing: 8) {
                BadgeMedal(tier: achievement.tier, earned: achievement.earned, size: 88)
                    .padding(.top, 28)
                Text(achievement.name)
                    .font(.sectionTitle)
                    .foregroundStyle(.ink)
                    .multilineTextAlignment(.center)
                Text("\(achievement.tier.label) 등급")
                    .font(.caption13)
                    .foregroundStyle(achievement.tier.color)
                if !achievement.description.isEmpty {
                    Text(achievement.description)
                        .font(.body15)
                        .foregroundStyle(.textBody)
                        .multilineTextAlignment(.center)
                        .padding(.top, 4)
                }
                if achievement.earned {
                    earnedInfo
                } else {
                    ProgressView(value: AchievementsFormat.progressFraction(achievement))
                        .tint(.accent)
                        .padding(.top, 12)
                    Text("진행도 \(AchievementsFormat.progressText(achievement))")
                        .font(.caption13)
                        .foregroundStyle(.textSecondary)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, HLayout.screenPaddingCompact)
            .padding(.bottom, 32)
        }
        .background(.bg)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .safariSheet($openedLink)
    }

    @ViewBuilder
    private var earnedInfo: some View {
        if let earnedAt = achievement.earnedAt {
            Text(AchievementsFormat.earnedDateText(earnedAt))
                .font(.caption13)
                .foregroundStyle(.textSecondary)
                .padding(.top, 4)
        }
        if let status = achievement.status {
            Text(AchievementsFormat.statusText(status))
                .font(.caption13)
                .foregroundStyle(.textSecondary)
        }
        VStack(spacing: 8) {
            if let url = AchievementsFormat.explorerLink(achievement) {
                HButton("블록체인에서 확인", kind: .secondary) { openedLink = WebLink(url: url) }
            }
            HButton(achievement.featured ? "대표 해제" : "대표 배지로 설정", kind: saving ? .disabled : (achievement.featured ? .gray : .primary)) {
                if !saving { onToggleFeatured() }
            }
            Text(achievement.featured ? AchievementsFormat.featuredAutoNote : AchievementsFormat.featuredPublicNote)
                .font(.caption12)
                .foregroundStyle(.textTertiary)
                .multilineTextAlignment(.center)
        }
        .padding(.top, 16)
    }
}

#Preview {
    NavigationStack {
        AchievementsView()
    }
    .environment(Services.preview)
}
