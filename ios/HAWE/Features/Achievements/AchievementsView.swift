import SwiftUI

/// 업적 (TODO_4/I4, Android `AchievementsScreen`). 전체 업적을 받은 것(컬러)·못 받은 것(회색 + 진행도)으로 보여 주고, 누르면 상세 시트를 열어요.
/// `openCode` 가 있으면(업적 알림에서 들어옴) 불러온 뒤 그 업적 상세를 바로 열어요.
/// 지갑·코인·주소는 화면에 나오지 않아요. 임시 UI: Figma 확정 시 교체.
struct AchievementsView: View {
    @Environment(\.dismiss) private var dismiss
    @State private var controller: AchievementsController
    @State private var selected: SelectedBadge?
    @State private var pendingOpen: String?
    @State private var toast: String?

    init(repository: BadgeRepository, openCode: String? = nil) {
        _controller = State(initialValue: AchievementsController(
            loadCatalog: { try await repository.catalog() },
            loadMine: { try await repository.myBadges() },
            saveFeatured: { try await repository.setFeatured($0) }
        ))
        _pendingOpen = State(initialValue: openCode)
    }

    private let columns = Array(repeating: GridItem(.flexible(), spacing: 10, alignment: .top), count: 3)

    var body: some View {
        VStack(spacing: 0) {
            HNavBar("업적", leading: .back { dismiss() })
            content
        }
        .padding(.horizontal, HLayout.screenPaddingCompact)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(.bg)
        .toolbar(.hidden, for: .navigationBar)
        .hToast($toast)
        .task { await controller.load() }
        .onChange(of: controller.state) { _, state in openPendingIfLoaded(state) }
        .sheet(item: $selected) { selection in
            if case .loaded(let items) = controller.state, let item = items.first(where: { $0.badge.code == selection.id }) {
                AchievementSheet(item: item, saving: controller.saving, toast: $toast) { action in
                    Task {
                        if let message = await controller.changeFeatured(action == .set ? item.badge.code : nil) {
                            toast = message
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var content: some View {
        switch controller.state {
        case .loading:
            ProgressView()
                .controlSize(.large)
                .tint(.accent)
                .frame(maxWidth: .infinity)
                .padding(.top, 48)
        case .failed(let offline):
            VStack(spacing: 14) {
                Text(offline ? "네트워크 연결을 확인해 주세요" : "업적을 불러오지 못했어요")
                    .font(.plex(15, .semibold))
                    .foregroundStyle(.ink)
                HButton("다시 시도", height: 48) { Task { await controller.load() } }
            }
            .frame(maxWidth: .infinity)
            .padding(.top, 48)
        case .loaded(let items):
            ScrollView {
                VStack(alignment: .leading, spacing: 4) {
                    Text("받은 업적 \(controller.earnedCount) / \(items.count)")
                        .font(.plex(15, .semibold))
                        .foregroundStyle(.ink)
                    if controller.earnedCount == 0 {
                        Text("미션을 제출하면 첫 업적을 받아요")
                            .font(.caption13)
                            .foregroundStyle(.textSecondary)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(.top, 8)
                LazyVGrid(columns: columns, spacing: 18) {
                    ForEach(items) { item in
                        AchievementCell(item: item) { selected = SelectedBadge(id: item.badge.code) }
                    }
                }
                .padding(.top, 12)
                .padding(.bottom, 24)
            }
            .scrollBounceBehavior(.basedOnSize)
        }
    }

    /// 알림에서 들어왔으면 목록을 받은 뒤 그 업적을 한 번만 열어요(목록에 없으면 그냥 목록).
    private func openPendingIfLoaded(_ state: AchievementsState) {
        guard let code = pendingOpen, case .loaded(let items) = state else { return }
        if items.contains(where: { $0.badge.code == code }) { selected = SelectedBadge(id: code) }
        pendingOpen = nil
    }
}

private struct SelectedBadge: Identifiable {
    let id: String
}

/// 그리드 한 칸 — 그림 64 · 이름 두 줄까지 · 대표 표시 · 못 받았으면 진행 막대와 "3 / 10"
private struct AchievementCell: View {
    let item: Achievement
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            VStack(spacing: 6) {
                BadgeMedal(imageKey: item.badge.imageKey, tier: item.badge.tier, earned: item.earned, size: 64)
                Text(item.badge.name)
                    .font(.plex(13, .semibold))
                    .foregroundStyle(item.earned ? Color.ink : Color.textTertiary)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
                if item.featured {
                    Text("대표")
                        .font(.caption12)
                        .foregroundStyle(.accentPressed)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 2)
                        .background(.accentSubtle, in: Capsule())
                }
                if !item.earned {
                    VStack(spacing: 3) {
                        ProgressBar(fraction: Achievements.progressFraction(item.badge.progress, target: item.badge.target))
                            .frame(width: 56)
                        Text(Achievements.progressText(item.badge.progress, target: item.badge.target))
                            .font(.caption12)
                            .foregroundStyle(.textTertiary)
                            .lineLimit(1)
                    }
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 4)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(Achievements.description(item))
    }
}

/// 업적 그림. 받은 것은 컬러 + 등급 테두리, 못 받은 것은 회색. 임시: 등급 색은 Figma 확정 시 교체
struct BadgeMedal: View {
    let imageKey: String
    let tier: BadgeTier
    let earned: Bool
    let size: CGFloat

    var body: some View {
        HIconView(icon: Achievements.icon(imageKey), size: size * 0.5, color: earned ? .accentPressed : .textDisabled)
            .frame(width: size, height: size)
            .background(earned ? Color.accentSubtle : Color.surface, in: Circle())
            .overlay(Circle().strokeBorder(ring, lineWidth: earned && tier != .common ? 2.5 : 1))
            .accessibilityHidden(true)
    }

    private var ring: Color {
        guard earned else { return .border }
        switch tier {
        case .epic: return .ink
        case .rare: return .accent
        case .common: return .controlBorder
        }
    }
}

private struct ProgressBar: View {
    let fraction: Double

    var body: some View {
        GeometryReader { proxy in
            ZStack(alignment: .leading) {
                Capsule().fill(.line)
                Capsule().fill(.accent).frame(width: proxy.size.width * fraction)
            }
        }
        .frame(height: 4)
    }
}

/// 상세 — 이름·등급·설명, 받은 날·기록 상태·"블록체인에서 확인"·대표 배지, 못 받았으면 진행도
private struct AchievementSheet: View {
    let item: Achievement
    let saving: Bool
    @Binding var toast: String?
    let onFeatured: (Achievements.FeaturedAction) -> Void

    @State private var openedLink: WebLink?

    var body: some View {
        ScrollView {
            VStack(spacing: 10) {
                BadgeMedal(imageKey: item.badge.imageKey, tier: item.badge.tier, earned: item.earned, size: 96)
                Text(item.badge.name)
                    .font(.plex(20, .bold))
                    .foregroundStyle(.ink)
                    .multilineTextAlignment(.center)
                    .lineLimit(2)
                Text(item.badge.tier.label)
                    .font(.caption13)
                    .foregroundStyle(.textSecondary)
                if !item.badge.description.isEmpty {
                    Text(item.badge.description)
                        .font(.body15)
                        .foregroundStyle(.textBody)
                        .multilineTextAlignment(.center)
                }
                if item.earned {
                    earnedDetails
                } else {
                    ProgressBar(fraction: Achievements.progressFraction(item.badge.progress, target: item.badge.target))
                        .frame(width: 180)
                    Text("진행 \(Achievements.progressText(item.badge.progress, target: item.badge.target))")
                        .font(.caption13)
                        .foregroundStyle(.textSecondary)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, HLayout.screenPaddingCompact)
            .padding(.top, 24)
            .padding(.bottom, 32)
        }
        .background(.bg)
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .hToast($toast)
        .safariSheet($openedLink)
    }

    @ViewBuilder
    private var earnedDetails: some View {
        if let earnedAt = item.earnedAt {
            Text("\(Achievements.earnedDateText(earnedAt))에 받았어요")
                .font(.caption13)
                .foregroundStyle(.textSecondary)
        }
        let status = item.owned?.status ?? .recording
        HStack(spacing: 6) {
            Circle().fill(status == .onChain ? Color.accent : Color.textDisabled).frame(width: 8, height: 8)
            Text(Achievements.statusText(status))
                .font(.caption13)
                .foregroundStyle(.textBody)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(.surface, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        if let url = Achievements.explorerLink(item.owned) {
            HButton("블록체인에서 확인", kind: .secondary, height: 48) { openedLink = WebLink(url: url) }
        }
        if let action = Achievements.featuredAction(item) {
            HButton(action.rawValue, kind: action == .set ? .primary : .gray, height: 48) { onFeatured(action) }
                .disabled(saving)
            Text(Achievements.featuredNotice)
                .font(.caption12)
                .foregroundStyle(.textSecondary)
                .multilineTextAlignment(.center)
        }
    }
}
