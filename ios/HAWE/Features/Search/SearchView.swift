import SwiftUI

/// 지난 미션 찾기 (TODO_4/I2, Android `SearchScreen`). 낱말로 내가 볼 수 있는 지난 미션을 찾고, AI 가 넓혀 찾은 항목에는 이유를 붙여요.
/// 내가 올린 미션을 누르면 기존 결과 화면으로 가요(그 달 달력 기록을 먼저 받아 와서 결과 화면이 미션을 알게 해요).
/// 임시 UI: Figma 확정 시 교체. 검색어는 저장하지 않아요.
struct SearchView: View {
    @Binding var path: [MainRoute]

    @Environment(\.dismiss) private var dismiss
    @Environment(AppSession.self) private var session
    @Environment(DataStore.self) private var store
    @Environment(Services.self) private var services
    @State private var controller: MissionSearchController
    @State private var toast: String?
    @State private var opening = false
    private let today = AppClock.now()

    init(repository: SearchRepository, path: Binding<[MainRoute]>) {
        _path = path
        _controller = State(initialValue: MissionSearchController { query, groupID in
            try await repository.searchMissions(query: query, groupID: groupID)
        })
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HNavBar("지난 미션 찾기", leading: .back { dismiss() })
            HTextField(
                placeholder: "예: 고양이, 비 오는 날",
                text: Binding(get: { controller.query }, set: { controller.onQueryChange($0) }),
                maxLength: MissionSearch.maxLength
            )
            .submitLabel(.search)
            .onSubmit { controller.onSubmit() }
            if store.groups.count > 1 {
                groupChips
                    .padding(.top, 12)
            }
            content
                .padding(.top, 12)
        }
        .padding(.horizontal, HLayout.screenPaddingCompact)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(.bg)
        .toolbar(.hidden, for: .navigationBar)
        .hToast($toast)
    }

    private var groupChips: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                HChip("전체", isSelected: controller.groupID == nil) { controller.selectGroup(nil) }
                ForEach(store.groups) { group in
                    HChip(group.detail.name, isSelected: controller.groupID == group.id) { controller.selectGroup(group.id) }
                }
            }
        }
    }

    @ViewBuilder
    private var content: some View {
        switch controller.state {
        case .idle:
            message("지난 미션을 낱말로 찾아요", detail: "AI가 비슷한 낱말까지 넓혀서 찾아 줄 때도 있어요")
        case .tooShort:
            message("두 글자 이상 입력해 주세요")
        case .tooLong:
            message("\(MissionSearch.maxLength)자 이하로 입력해 주세요")
        case .loading:
            ProgressView()
                .controlSize(.large)
                .tint(.accent)
                .frame(maxWidth: .infinity)
                .padding(.top, 48)
        case .empty:
            message("관련 미션이 없어요", detail: "다른 낱말로 찾아볼까요?")
        case .failed(_, let offline):
            VStack(spacing: 14) {
                Text(offline ? "네트워크 연결을 확인해 주세요" : "검색하지 못했어요")
                    .font(.plex(15, .semibold))
                    .foregroundStyle(.ink)
                HButton("다시 시도", height: 48) { controller.retry() }
            }
            .frame(maxWidth: .infinity)
            .padding(.top, 48)
        case .loaded(_, let results):
            ScrollView {
                LazyVStack(spacing: 8) {
                    ForEach(results) { result in
                        SearchResultRow(result: result, today: today) { open(result) }
                            .disabled(opening)
                    }
                }
                .padding(.bottom, 24)
            }
            .scrollDismissesKeyboard(.immediately)
        }
    }

    private func message(_ title: String, detail: String? = nil) -> some View {
        VStack(spacing: 6) {
            Text(title)
                .font(.plex(15, .semibold))
                .foregroundStyle(.ink)
            if let detail {
                Text(detail)
                    .font(.caption13)
                    .foregroundStyle(.textSecondary)
            }
        }
        .multilineTextAlignment(.center)
        .frame(maxWidth: .infinity)
        .padding(.top, 48)
    }

    private func open(_ result: MissionSearchResult) {
        guard !opening else { return }
        if let block = searchOpenBlock(result, groupExists: store.group(result.groupID) != nil) {
            toast = block
            return
        }
        opening = true
        Task {
            defer { opening = false }
            do {
                // 결과 화면은 현재 미션이나 달력 기록으로 미션을 알아봐요. 검색으로 연 지난 미션은 그 달 기록을 먼저 받아 와요
                let known = store.todayMission(result.groupID, missionID: result.missionID) != nil ||
                    store.calendarRecord(groupID: result.groupID, missionID: result.missionID) != nil
                if !known {
                    let records = try await services.calendar.month(groupID: result.groupID, month: result.missionDate)
                    guard session.state == .signedIn else { return }
                    store.applyCalendar(records, groupID: result.groupID, month: result.missionDate)
                }
                path.append(.results(groupID: result.groupID, missionID: result.missionID))
            } catch is CancellationError {
            } catch {
                toast = "잠시 후 다시 시도해 주세요"
            }
        }
    }
}

/// 결과 한 줄 — 문장(두 줄까지), 그룹 · 틀 · 날짜, AI 가 넓혀 찾은 이유, 내가 올렸는지
private struct SearchResultRow: View {
    let result: MissionSearchResult
    let today: Date
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: 12) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(result.content)
                        .font(.plex(15, .semibold))
                        .foregroundStyle(.ink)
                        .lineLimit(2)
                        .truncationMode(.tail)
                    Text(meta)
                        .font(.caption12)
                        .foregroundStyle(.textSecondary)
                        .lineLimit(1)
                    if let reason = searchReason(result) {
                        Text(reason)
                            .font(.caption12)
                            .foregroundStyle(.accentPressed)
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Text(result.submitted ? "올림" : "안 올림")
                    .font(.caption12)
                    .foregroundStyle(result.submitted ? Color.accentPressed : Color.textTertiary)
                    .lineLimit(1)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 4)
                    .overlay(Capsule().strokeBorder(result.submitted ? Color.accent : Color.border, lineWidth: 1))
            }
            .multilineTextAlignment(.leading)
            .padding(.horizontal, 16)
            .padding(.vertical, 14)
            .background(.surface, in: RoundedRectangle(cornerRadius: HRadius.card, style: .continuous))
            .contentShape(RoundedRectangle(cornerRadius: HRadius.card, style: .continuous))
        }
        .buttonStyle(.plain)
        .accessibilityLabel(searchItemDescription(result, today: today))
    }

    /// 그룹 · 틀 · 날짜 (비어 있는 칸은 빼요)
    private var meta: String {
        [
            result.groupName.trimmingCharacters(in: .whitespaces).isEmpty ? nil : result.groupName,
            result.type?.displayName,
            searchDateText(result.missionDate, today: today),
        ]
        .compactMap { $0 }
        .joined(separator: " · ")
    }
}

#Preview {
    @Previewable @State var path: [MainRoute] = []
    SearchView(repository: Services.preview.search, path: $path)
        .environment(AppSession(state: .signedIn))
        .environment(DataStore.preview())
        .environment(Services.preview)
}
