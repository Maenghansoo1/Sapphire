import XCTest
@testable import HAWE

/// Android `MissionSearchTest` 를 옮겼어요 (TODO_4/I2). 화면 연결은 실기기에서 확인해요.
@MainActor
final class MissionSearchTests: XCTestCase {
    private struct Call: Equatable {
        let query: String
        let groupID: Int?
    }

    /// 기다림(디바운스)을 테스트가 직접 끝내요 — `released` 를 켤 때까지 끝나지 않고, 취소되면 바로 멈춰요.
    @MainActor
    private final class TestSleeper {
        var released = false

        func sleep(_ millis: Int) async throws {
            while !released {
                try Task.checkCancellation()
                await Task.yield()
            }
        }
    }

    private func day(_ text: String) -> Date { ServerDate.day(text)! }

    private func result(_ id: Int, terms: [SearchTerm] = [SearchTerm(term: "고양이", viaExpansion: false)],
                        submitted: Bool = true) -> MissionSearchResult {
        MissionSearchResult(missionID: id, groupID: 1, groupName: "우리 가족", content: "고양이 찍기", type: .photo,
                            template: "PHOTO_NOW", missionDate: day("2026-11-10"), matchedTerms: terms,
                            expanded: terms.contains(where: \.viaExpansion), submitted: submitted)
    }

    // MARK: - 검색어 검사

    func testQueryIsCheckedLikeTheServer() {
        XCTAssertEqual(checkSearchQuery(""), .blank)
        XCTAssertEqual(checkSearchQuery("   "), .blank)
        XCTAssertEqual(checkSearchQuery("코"), .tooShort)
        XCTAssertEqual(checkSearchQuery("!!"), .tooShort, "특수문자만이면 남는 글자가 없어요")
        XCTAssertEqual(checkSearchQuery("코뿔"), .ok("코뿔"))
        XCTAssertEqual(checkSearchQuery("  고양이!!   사진 "), .ok("고양이 사진"))
        XCTAssertEqual(checkSearchQuery("CAT_2024"), .ok("cat 2024"))
        XCTAssertEqual(checkSearchQuery(String(repeating: "가", count: 50)), .ok(String(repeating: "가", count: 50)))
        XCTAssertEqual(checkSearchQuery(String(repeating: "가", count: 51)), .tooLong)
    }

    // MARK: - 이유 문구 · 열기 · 날짜

    func testReasonOnlyForExpansionMatches() {
        XCTAssertEqual(searchReason(result(1, terms: [SearchTerm(term: "비", viaExpansion: false),
                                                      SearchTerm(term: "우산", viaExpansion: true),
                                                      SearchTerm(term: "장마", viaExpansion: true)])),
                       "‘우산’ 때문에 찾았어요")
        XCTAssertNil(searchReason(result(2, terms: [SearchTerm(term: "고양이", viaExpansion: false)])))
        XCTAssertNil(searchReason(result(3, terms: [])))
    }

    func testOpeningFollowsTheLockRule() {
        XCTAssertNil(searchOpenBlock(result(1), groupExists: true))
        XCTAssertEqual(searchOpenBlock(result(1, submitted: false), groupExists: true),
                       "내가 올리지 않은 미션이라 다른 사람 답은 볼 수 없어요")
        XCTAssertEqual(searchOpenBlock(result(1), groupExists: false), "더 이상 볼 수 없는 그룹이에요")
    }

    func testDatesShowYearOnlyWhenNotThisYear() {
        let today = day("2026-11-23")
        XCTAssertEqual(searchDateText(day("2026-11-10"), today: today), "11월 10일")
        XCTAssertEqual(searchDateText(day("2025-01-03"), today: today), "2025년 1월 3일")
        XCTAssertEqual(searchItemDescription(result(1, terms: [SearchTerm(term: "냥이", viaExpansion: true)], submitted: false), today: today),
                       "고양이 찍기, 우리 가족, 11월 10일, 내가 올리지 않은 미션, ‘냥이’ 때문에 찾았어요")
    }

    func testServerResponseMaps() throws {
        let json = #"""
        [{"missionId":101,"groupId":3,"groupName":"우리 가족","content":"친구에게 우산 편지","template":"TEXT_FILL_BLANK",
          "missionDate":"2026-11-10","matchedTerms":[{"term":"우산","viaExpansion":true}],"expanded":true,"submitted":true},
         {"missionId":102,"groupId":3,"content":"날짜가 깨짐","missionDate":"???"},
         {"missionId":103,"groupId":3,"content":"모르는 틀","template":"NEW_THING","missionDate":"2026-11-11"}]
        """#
        let dtos = try JSONDecoder().decode([MissionSearchDTO].self, from: Data(json.utf8))
        let models = dtos.compactMap(SearchRepository.model)
        XCTAssertEqual(models.map(\.missionID), [101, 103], "날짜를 못 읽는 항목만 버려요")
        XCTAssertEqual(models[0].type, .write)
        XCTAssertEqual(models[0].matchedTerms, [SearchTerm(term: "우산", viaExpansion: true)])
        XCTAssertTrue(models[0].expanded)
        XCTAssertNil(models[1].type, "앱이 모르는 틀이어도 결과는 보여요")
        XCTAssertEqual(models[1].groupName, "")
        XCTAssertFalse(models[1].submitted)
    }

    func testRequestSendsQueryAndFilters() async throws {
        StubProtocol.reset()
        StubProtocol.respond(200, "[]")
        let tokens = InMemoryTokenStore()
        tokens.save(access: "access", refresh: "refresh")
        let api = APIClient(baseURL: URL(string: "http://stub.local")!, tokens: tokens, protocolClasses: [StubProtocol.self])
        let results = try await SearchRepository(api: api).searchMissions(query: "비 오는 날", groupID: 5)
        XCTAssertTrue(results.isEmpty)
        let url = try XCTUnwrap(StubProtocol.requests.first?.url)
        XCTAssertEqual(url.path, "/api/search/missions")
        let items = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        XCTAssertEqual(items.map(\.name), ["q", "groupId", "limit"])
        XCTAssertEqual(items.map(\.value), ["비 오는 날", "5", "20"])
    }

    // MARK: - 화면 상태

    func testTypingWaitsThenSearchesOnlyTheLatestQuery() async {
        var calls: [Call] = []
        let sleeper = TestSleeper()
        let controller = MissionSearchController(search: { query, groupID in
            calls.append(Call(query: query, groupID: groupID))
            return [self.result(1)]
        }, sleep: { try await sleeper.sleep($0) })
        XCTAssertEqual(controller.state, .idle)

        controller.onQueryChange("코")
        XCTAssertEqual(controller.state, .tooShort)
        controller.onQueryChange("고양")
        await Task.yield()
        controller.onQueryChange("고양이")
        XCTAssertEqual(controller.state, .loading(query: "고양이"), "기다리는 동안 안내 대신 로딩")
        for _ in 0..<5 { await Task.yield() }
        XCTAssertTrue(calls.isEmpty)

        sleeper.released = true
        await controller.task?.value
        XCTAssertEqual(calls, [Call(query: "고양이", groupID: nil)], "치는 중이던 \"고양\"은 안 찾아요")
        XCTAssertEqual(controller.state, .loaded(query: "고양이", results: [result(1)]))
    }

    func testResultsStayWhileTypingTheNextQuery() async {
        let sleeper = TestSleeper()
        let controller = MissionSearchController(search: { _, _ in [self.result(1)] }, sleep: { try await sleeper.sleep($0) })
        controller.onQueryChange("고양이")
        controller.onSubmit()
        await controller.task?.value
        controller.onQueryChange("고양이 사진")
        XCTAssertEqual(controller.state, .loaded(query: "고양이", results: [result(1)]), "새 결과가 올 때까지 지난 결과를 둬요")
        sleeper.released = true
        await controller.task?.value
    }

    func testSubmitAndGroupChangeSearchRightAway() async {
        var calls: [Call] = []
        let sleeper = TestSleeper()
        let controller = MissionSearchController(search: { query, groupID in
            calls.append(Call(query: query, groupID: groupID))
            return []
        }, sleep: { try await sleeper.sleep($0) })
        controller.onQueryChange("비 오는 날")
        controller.onSubmit()
        await controller.task?.value
        XCTAssertEqual(calls, [Call(query: "비 오는 날", groupID: nil)])
        XCTAssertEqual(controller.state, .empty(query: "비 오는 날"))

        controller.selectGroup(5)
        await controller.task?.value
        XCTAssertEqual(calls.last, Call(query: "비 오는 날", groupID: 5))
        controller.selectGroup(5)  // 같은 그룹이면 다시 안 찾아요
        await controller.task?.value
        XCTAssertEqual(calls.count, 2)

        sleeper.released = true
        for _ in 0..<10 { await Task.yield() }
        XCTAssertEqual(calls.count, 2, "검색 버튼으로 이미 찾았으니 기다렸다 한 번 더 찾지 않아요")
    }

    func testFailuresSayWhyAndRetryWorks() async {
        var failure: Error? = NetworkError(underlying: URLError(.notConnectedToInternet))
        let controller = MissionSearchController(search: { _, _ in
            if let failure { throw failure }
            return [self.result(1)]
        }, sleep: { _ in })
        controller.onQueryChange("고양이")
        controller.onSubmit()
        await controller.task?.value
        XCTAssertEqual(controller.state, .failed(query: "고양이", offline: true))

        failure = APIError(status: 500, code: "HTTP_500", message: "server")
        controller.retry()
        await controller.task?.value
        XCTAssertEqual(controller.state, .failed(query: "고양이", offline: false))

        failure = nil
        controller.retry()
        await controller.task?.value
        XCTAssertEqual(controller.state, .loaded(query: "고양이", results: [result(1)]))
    }

    func testSlowOldResultNeverOverwritesNewQuery() async {
        var slow: CheckedContinuation<[MissionSearchResult], Never>?
        let controller = MissionSearchController(search: { query, _ in
            if query == "고양이" { return await withCheckedContinuation { slow = $0 } }
            return [self.result(2)]
        }, sleep: { _ in })
        controller.onQueryChange("고양이")
        controller.onSubmit()
        let old = controller.task
        for _ in 0..<10 where slow == nil { await Task.yield() }
        XCTAssertNotNil(slow)

        controller.onQueryChange("강아지")
        controller.onSubmit()
        await controller.task?.value
        slow?.resume(returning: [result(1)])  // 늦게 온 옛 결과
        await old?.value
        XCTAssertEqual(controller.state, .loaded(query: "강아지", results: [result(2)]))
    }

    func testClearingTheQueryGoesBackToIdle() async {
        let controller = MissionSearchController(search: { _, _ in [self.result(1)] }, sleep: { _ in })
        controller.onQueryChange("고양이")
        controller.onSubmit()
        await controller.task?.value
        controller.onQueryChange("")
        XCTAssertEqual(controller.state, .idle)
        controller.onQueryChange(String(repeating: "가", count: 51))
        XCTAssertEqual(controller.state, .tooLong)
    }
}
