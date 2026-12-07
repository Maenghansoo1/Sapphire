import Foundation
import Observation

/// 지난 미션 찾기 규칙 (Android `MissionSearch.kt` 를 옮겼어요).
enum MissionSearch {
    /// 서버(`MissionSearchService.normalize`)와 같은 길이 규칙
    static let minLength = 2
    static let maxLength = 50
    /// 글자를 칠 때마다 부르지 않고, 멈춘 뒤 이만큼 기다렸다가 찾아요. 키보드 검색 버튼은 바로 찾아요.
    static let debounceMillis = 400
}

enum QueryCheck: Equatable {
    case blank
    case tooShort
    case tooLong
    case ok(String)
}

/// 서버와 같은 방식으로 다듬어서(글자·숫자·띄어쓰기만, 공백 하나로, 소문자) 길이를 봐요.
/// 서버가 400 을 줄 검색어는 미리 걸러 요청하지 않아요.
func checkSearchQuery(_ raw: String) -> QueryCheck {
    let normalized = raw
        .replacingOccurrences(of: #"[^\p{L}\p{N}\s]"#, with: " ", options: .regularExpression)
        .replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
        .trimmingCharacters(in: .whitespacesAndNewlines)
        .lowercased()
    let length = normalized.unicodeScalars.count
    if length == 0 {
        return raw.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? .blank : .tooShort
    }
    if length < MissionSearch.minLength { return .tooShort }
    if length > MissionSearch.maxLength { return .tooLong }
    return .ok(normalized)
}

enum SearchState: Equatable {
    /// 아직 아무것도 안 쳤어요
    case idle
    case tooShort
    case tooLong
    case loading(query: String)
    case loaded(query: String, results: [MissionSearchResult])
    case empty(query: String)
    /// `offline` 이면 네트워크 문제, 아니면 서버 문제
    case failed(query: String, offline: Bool)
}

/// 검색 화면 상태 (Android `MissionSearchController`). 치는 동안은 `debounceMillis` 만큼 멈췄을 때, 검색 버튼·그룹 바꾸기·다시 시도는 바로 찾아요.
/// 새 요청이 오면 진행 중이던 요청은 취소해서 **마지막 검색어 결과만** 보여요.
/// 결과 화면에 갔다 와도 이어지게, 화면이 가려질 때는 취소하지 않아요.
@MainActor
@Observable
final class MissionSearchController {
    private(set) var query = ""
    /// nil 이면 내 모든 그룹
    private(set) var groupID: Int?
    private(set) var state: SearchState = .idle

    @ObservationIgnored private let search: (String, Int?) async throws -> [MissionSearchResult]
    @ObservationIgnored private let sleep: (Int) async throws -> Void
    @ObservationIgnored private let debounceMillis: Int
    /// 진행 중인 요청 (테스트에서 끝날 때까지 기다릴 때도 써요)
    @ObservationIgnored private(set) var task: Task<Void, Never>?

    init(
        search: @escaping (String, Int?) async throws -> [MissionSearchResult],
        debounceMillis: Int = MissionSearch.debounceMillis,
        sleep: @escaping (Int) async throws -> Void = { try await Task.sleep(for: .milliseconds($0)) }
    ) {
        self.search = search
        self.debounceMillis = debounceMillis
        self.sleep = sleep
    }

    func onQueryChange(_ value: String) {
        guard value != query else { return }
        query = value
        run(waitMillis: debounceMillis)
    }

    func onSubmit() { run(waitMillis: 0) }

    func selectGroup(_ id: Int?) {
        guard id != groupID else { return }
        groupID = id
        run(waitMillis: 0)
    }

    func retry() { run(waitMillis: 0) }

    private func run(waitMillis: Int) {
        task?.cancel()
        let query: String
        switch checkSearchQuery(self.query) {
        case .blank: state = .idle; return
        case .tooShort: state = .tooShort; return
        case .tooLong: state = .tooLong; return
        case .ok(let checked): query = checked
        }
        let group = groupID
        // 기다리는 동안 "두 글자 이상" 같은 안내가 남지 않게. 이미 보이는 결과는 새 결과가 올 때까지 둬요
        if case .loaded = state {} else { state = .loading(query: query) }
        task = Task {
            do {
                if waitMillis > 0 { try await self.sleep(waitMillis) }
                // 취소돼도 결과를 돌려주는 요청이 있어서, 기다린 뒤와 받은 뒤에 한 번씩 확인해요
                guard !Task.isCancelled else { return }
                state = .loading(query: query)
                let results = try await self.search(query, group)
                guard !Task.isCancelled else { return }
                state = results.isEmpty ? .empty(query: query) : .loaded(query: query, results: results)
            } catch is CancellationError {
            } catch {
                guard !Task.isCancelled else { return }
                state = .failed(query: query, offline: error is NetworkError)
            }
        }
    }
}

/// 확장어로 찾은 항목의 이유 문구. 원 검색어로 맞은 항목은 문구 없이 보여요.
func searchReason(_ result: MissionSearchResult) -> String? {
    result.matchedTerms.first(where: \.viaExpansion).map { "‘\($0.term)’ 때문에 찾았어요" }
}

/// 결과를 눌렀을 때 열지 못하는 이유(열 수 있으면 nil). 잠금은 서버 규칙 그대로 — 내가 안 낸 미션의 답은 못 봐요.
func searchOpenBlock(_ result: MissionSearchResult, groupExists: Bool) -> String? {
    if !groupExists { return "더 이상 볼 수 없는 그룹이에요" }
    if !result.submitted { return "내가 올리지 않은 미션이라 다른 사람 답은 볼 수 없어요" }
    return nil
}

/// "11월 10일", 올해가 아니면 "2025년 11월 10일" (서울 날짜)
func searchDateText(_ date: Date, today: Date) -> String {
    let calendar = DataStore.calendar
    let day = calendar.dateComponents([.year, .month, .day], from: date)
    let monthDay = "\(day.month ?? 0)월 \(day.day ?? 0)일"
    return day.year == calendar.component(.year, from: today) ? monthDay : "\(day.year ?? 0)년 \(monthDay)"
}

/// 화면 낭독용: 문장, 그룹, 날짜, 내가 올렸는지, 이유
func searchItemDescription(_ result: MissionSearchResult, today: Date) -> String {
    [
        result.content,
        result.groupName.trimmingCharacters(in: .whitespaces).isEmpty ? nil : result.groupName,
        searchDateText(result.missionDate, today: today),
        result.submitted ? "내가 올린 미션" : "내가 올리지 않은 미션",
        searchReason(result),
    ]
    .compactMap { $0 }
    .joined(separator: ", ")
}
