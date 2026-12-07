import XCTest
@testable import HAWE

/// Android `AchievementsTest` · `BadgeRepositoryTest` 를 옮겼어요 (TODO_4/I4). 서버 대신 `StubProtocol` 이 응답해요.
@MainActor
final class AchievementsTests: XCTestCase {
    private struct Offline: Error {}

    private func date(_ text: String) -> Date { ISO8601DateFormatter().date(from: text)! }

    private func catalog(_ code: String, progress: Int = 0, target: Int = 10, earned: Bool = false,
                         earnedAt: Date? = nil, tier: BadgeTier = .common) -> CatalogBadge {
        CatalogBadge(code: code, name: code, description: "설명", tier: tier, imageKey: code.lowercased(), target: target,
                     progress: progress, earned: earned, earnedAt: earnedAt)
    }

    private func mine(_ code: String, _ at: String, status: BadgeChainStatus = .recording, featured: Bool = false,
                      explorerURL: String? = nil) -> MyBadge {
        MyBadge(code: code, name: code, description: "설명", tier: .common, imageKey: code.lowercased(), earnedAt: date(at),
                status: status, tokenID: nil, explorerURL: explorerURL, featured: featured)
    }

    private func stubAPI() -> APIClient {
        StubProtocol.reset()
        let tokens = InMemoryTokenStore()
        tokens.save(access: "access", refresh: "refresh")
        return APIClient(baseURL: URL(string: "http://stub.local")!, tokens: tokens, protocolClasses: [StubProtocol.self])
    }

    // MARK: - 합치기 · 정렬

    func testEarnedFirstByRecencyThenLockedByProgress() {
        let items = Achievements.merge(
            catalog: [catalog("A", progress: 2), catalog("B", earned: true), catalog("C", progress: 8),
                      catalog("D", earned: true), catalog("E", progress: 2), catalog("F", progress: 0, target: 0)],
            mine: [mine("B", "2026-11-01T00:00:00Z"), mine("D", "2026-11-05T00:00:00Z")])
        // 받은 것(최근 순) → 진행도 높은 순, 같으면 서버 순서
        XCTAssertEqual(items.map(\.badge.code), ["D", "B", "C", "A", "E", "F"])
        XCTAssertTrue(items[0].earned)
        XCTAssertEqual(items[0].earnedAt, date("2026-11-05T00:00:00Z"))
    }

    func testOwnedBadgesOutsideCatalogAreHiddenAndCatalogOnlyEarnedStillCounts() {
        let items = Achievements.merge(catalog: [catalog("A", earned: true, earnedAt: date("2026-11-02T00:00:00Z"))],
                                       mine: [mine("GONE", "2026-11-01T00:00:00Z")])
        XCTAssertEqual(items.map(\.badge.code), ["A"])
        XCTAssertTrue(items[0].earned, "내 기록이 아직 없어도(경합) 전체 목록이 받았다고 하면 받은 것")
        XCTAssertNil(items[0].owned)
        XCTAssertEqual(Achievements.featuredAction(items[0]), .set)
    }

    // MARK: - 진행도

    func testProgressIsClamped() {
        XCTAssertEqual(Achievements.progressFraction(3, target: 10), 0.3, accuracy: 1e-9)
        XCTAssertEqual(Achievements.progressFraction(15, target: 10), 1, accuracy: 1e-9)
        XCTAssertEqual(Achievements.progressFraction(-2, target: 10), 0, accuracy: 1e-9)
        XCTAssertEqual(Achievements.progressFraction(3, target: 0), 0, accuracy: 1e-9)
        XCTAssertEqual(Achievements.progressText(3, target: 10), "3 / 10")
        XCTAssertEqual(Achievements.progressText(15, target: 10), "10 / 10")
        XCTAssertEqual(Achievements.progressText(-1, target: 10), "0 / 10")
        XCTAssertEqual(Achievements.progressText(5, target: -3), "0 / 0")
    }

    // MARK: - 상태 문구 · 링크

    func testStatusTextsAreCalm() {
        XCTAssertEqual(Achievements.statusText(.recording), "기록 준비 중이에요")
        XCTAssertEqual(Achievements.statusText(.onChain), "블록체인에 기록됐어요")
        XCTAssertEqual(Achievements.statusText(.failed), "기록을 다시 시도하고 있어요")
    }

    func testExplorerButtonOnlyForOnChainHttpLinks() {
        let url = "https://explorer.example/token/0xabc?a=7"
        XCTAssertEqual(Achievements.explorerLink(mine("A", "2026-11-01T00:00:00Z", status: .onChain, explorerURL: url))?.absoluteString, url)
        XCTAssertNil(Achievements.explorerLink(mine("A", "2026-11-01T00:00:00Z", status: .recording, explorerURL: url)))
        XCTAssertNil(Achievements.explorerLink(mine("A", "2026-11-01T00:00:00Z", status: .onChain, explorerURL: nil)))
        XCTAssertNil(Achievements.explorerLink(mine("A", "2026-11-01T00:00:00Z", status: .onChain, explorerURL: "javascript:alert(1)")))
        XCTAssertNil(Achievements.explorerLink(nil))
    }

    func testEarnedDateIsSeoulDate() {
        XCTAssertEqual(Achievements.earnedDateText(date("2026-11-03T15:30:00Z")), "2026년 11월 4일", "서울 00:30")
    }

    // MARK: - 대표 배지 · 문구

    func testFeaturedActionDependsOnState() {
        XCTAssertNil(Achievements.featuredAction(Achievement(badge: catalog("A"), owned: nil)))
        XCTAssertEqual(Achievements.featuredAction(Achievement(badge: catalog("A", earned: true), owned: mine("A", "2026-11-01T00:00:00Z"))), .set)
        XCTAssertEqual(Achievements.featuredAction(Achievement(badge: catalog("A", earned: true),
                                                               owned: mine("A", "2026-11-01T00:00:00Z", featured: true))), .clear)
    }

    func testDescriptionsAndLabels() {
        XCTAssertEqual(Achievements.description(Achievement(badge: catalog("A", progress: 3), owned: nil)), "A, 아직 못 받음, 진행 3 / 10")
        XCTAssertEqual(Achievements.description(Achievement(badge: catalog("A", earned: true),
                                                            owned: mine("A", "2026-11-01T00:00:00Z", featured: true))), "A, 받음, 대표 배지")
        XCTAssertEqual(Achievements.featuredLabel(FeaturedBadge(code: "STREAK_30", name: "30일 연속", tier: .rare, imageKey: "streak_30")),
                       "30일 연속 · 희귀")
        XCTAssertEqual(Achievements.earnedSummary([catalog("A", earned: true), catalog("B"), catalog("C")]), "1 / 3")
    }

    func testUnknownImageKeyUsesDefaultIcon() {
        XCTAssertEqual(Achievements.icon("brand_new_badge"), .badgeTemp)
        XCTAssertEqual(Achievements.icon(""), .badgeTemp)
    }

    // MARK: - 화면 상태

    func testLoadsCatalogAndMine() async {
        let controller = AchievementsController(loadCatalog: { [self] in [catalog("A", earned: true), catalog("B")] },
                                                loadMine: { [self] in [mine("A", "2026-11-01T00:00:00Z")] },
                                                saveFeatured: { _ in })
        XCTAssertEqual(controller.state, .loading)
        await controller.load()
        guard case .loaded(let items) = controller.state else { return XCTFail("목록이 와야 해요") }
        XCTAssertEqual(items.map(\.badge.code), ["A", "B"])
        XCTAssertEqual(controller.earnedCount, 1)
    }

    func testNothingEarnedStillShowsTheGrid() async {
        let controller = AchievementsController(loadCatalog: { [self] in [catalog("A"), catalog("B")] },
                                                loadMine: { [] }, saveFeatured: { _ in })
        await controller.load()
        XCTAssertEqual(controller.earnedCount, 0)
        guard case .loaded(let items) = controller.state else { return XCTFail("목록이 와야 해요") }
        XCTAssertEqual(items.count, 2)
    }

    func testFailuresSayWhyAndRetryWorks() async {
        var failure: Error? = NetworkError(underlying: URLError(.notConnectedToInternet))
        let controller = AchievementsController(loadCatalog: { [self] in
            if let failure { throw failure }
            return [catalog("A")]
        }, loadMine: { [] }, saveFeatured: { _ in })
        await controller.load()
        XCTAssertEqual(controller.state, .failed(offline: true))
        failure = APIError(status: 500, code: "HTTP_500", message: "server")
        await controller.load()
        XCTAssertEqual(controller.state, .failed(offline: false))
        failure = nil
        await controller.load()
        guard case .loaded = controller.state else { return XCTFail("다시 시도하면 목록이 와야 해요") }
    }

    func testFeaturedChangeReloadsServerChoice() async {
        var featured: String?
        var saved: [String?] = []
        let controller = AchievementsController(
            loadCatalog: { [self] in [catalog("A", earned: true), catalog("B", earned: true, tier: .epic)] },
            // 서버는 해제하면 가장 높은 등급(B)을 대표로 보여요
            loadMine: { [self] in [mine("A", "2026-11-01T00:00:00Z", featured: (featured ?? "B") == "A"),
                                   mine("B", "2026-11-02T00:00:00Z", featured: (featured ?? "B") == "B")] },
            saveFeatured: { code in saved.append(code); featured = code })
        await controller.load()
        let first = await controller.changeFeatured("A")
        XCTAssertEqual(first, "대표 배지로 설정했어요")
        XCTAssertEqual(featuredCodes(controller), ["A"])
        let second = await controller.changeFeatured(nil)
        XCTAssertEqual(second, "대표를 해제했어요. 가장 높은 등급이 자동으로 보여요")
        XCTAssertEqual(featuredCodes(controller), ["B"])
        XCTAssertEqual(saved, ["A", nil])
        XCTAssertFalse(controller.saving)
    }

    func testFeaturedChangeErrorKeepsStateAndExplains() async {
        let controller = AchievementsController(
            loadCatalog: { [self] in [catalog("A", earned: true)] },
            loadMine: { [self] in [mine("A", "2026-11-01T00:00:00Z")] },
            saveFeatured: { _ in throw APIError(status: 404, code: "BADGE_NOT_EARNED", message: "획득하지 않은 업적입니다") })
        await controller.load()
        let before = controller.state
        let message = await controller.changeFeatured("A")
        XCTAssertEqual(message, "아직 받지 않은 업적이에요")
        XCTAssertEqual(controller.state, before)
        XCTAssertFalse(controller.saving)
    }

    func testFeaturedChangeWithoutReloadUpdatesLocally() async {
        var reloads = 0
        let controller = AchievementsController(
            loadCatalog: { [self] in [catalog("A", earned: true), catalog("B", earned: true)] },
            loadMine: { [self] in
                reloads += 1
                if reloads > 1 { throw Offline() }
                return [mine("A", "2026-11-01T00:00:00Z"), mine("B", "2026-11-02T00:00:00Z", featured: true)]
            },
            saveFeatured: { _ in })
        await controller.load()
        _ = await controller.changeFeatured("A")
        XCTAssertEqual(featuredCodes(controller), ["A"])
    }

    private func featuredCodes(_ controller: AchievementsController) -> [String] {
        guard case .loaded(let items) = controller.state else { return [] }
        return items.filter(\.featured).map(\.badge.code)
    }

    // MARK: - 서버 (Android BadgeRepositoryTest)

    func testMyBadgesMapStatusAndSkipUnreadableDates() async throws {
        let api = stubAPI()
        StubProtocol.respond(200, #"""
        [{"code":"FIRST_SUBMISSION","name":"첫 제출","description":"첫 번째 미션을 제출했어요.","tier":"COMMON",
          "imageKey":"first_submission","earnedAt":"2026-11-03T21:10:00+09:00","status":"ON_CHAIN","tokenId":"7",
          "explorerUrl":"https://explorer.example/token/0xabc?a=7","featured":true},
         {"code":"STREAK_7","name":"7일 연속","tier":"LEGENDARY","imageKey":"streak_7",
          "earnedAt":"2026-11-04T09:00:00+09:00","status":"SOMETHING_NEW","tokenId":null,"explorerUrl":null,"featured":false},
         {"code":"BROKEN","name":"깨짐","earnedAt":"???"}]
        """#)
        let badges = try await BadgeRepository(api: api).myBadges()
        XCTAssertEqual(StubProtocol.requests.first?.url?.path, "/api/me/badges")
        XCTAssertEqual(badges.map(\.code), ["FIRST_SUBMISSION", "STREAK_7"], "시각을 못 읽는 항목만 버려요")
        XCTAssertEqual(badges[0].status, .onChain)
        XCTAssertEqual(badges[0].earnedAt, date("2026-11-03T12:10:00Z"))
        XCTAssertEqual(badges[0].tokenID, "7")
        XCTAssertTrue(badges[0].featured)
        XCTAssertEqual(badges[1].tier, .common, "모르는 등급")
        XCTAssertEqual(badges[1].status, .recording, "모르는 상태는 기록 준비 중")
        XCTAssertNil(badges[1].explorerURL)
        XCTAssertFalse(badges[1].featured)
    }

    func testCatalogKeepsProgressAndOptionalEarnedAt() async throws {
        let api = stubAPI()
        StubProtocol.respond(200, #"""
        [{"code":"SUBMISSIONS_10","name":"제출 10회","description":"미션을 10회 제출했어요.","tier":"COMMON",
          "imageKey":"submissions_10","target":10,"progress":3,"earned":false,"earnedAt":null},
         {"code":"SUBMISSIONS_50","name":"제출 50회","tier":"RARE","imageKey":"submissions_50","target":50,
          "progress":50,"earned":true,"earnedAt":"2026-11-05T10:00:00+09:00"}]
        """#)
        let catalog = try await BadgeRepository(api: api).catalog()
        XCTAssertEqual(StubProtocol.requests.first?.url?.path, "/api/badges/catalog")
        XCTAssertEqual(catalog[0].progress, 3)
        XCTAssertEqual(catalog[0].target, 10)
        XCTAssertNil(catalog[0].earnedAt)
        XCTAssertEqual(catalog[1].tier, .rare)
        XCTAssertTrue(catalog[1].earned)
        XCTAssertEqual(catalog[1].earnedAt, date("2026-11-05T01:00:00Z"))
    }

    func testFeaturedIsSetOrClearedWithPut() async throws {
        let api = stubAPI()
        StubProtocol.respond(204, "")
        StubProtocol.respond(204, "")
        let repository = BadgeRepository(api: api)
        try await repository.setFeatured("STREAK_7")
        try await repository.setFeatured(nil)
        XCTAssertEqual(StubProtocol.requests.map(\.httpMethod), ["PUT", "PUT"])
        XCTAssertEqual(StubProtocol.requests.first?.url?.path, "/api/me/badges/featured")
        let set = try XCTUnwrap(JSONSerialization.jsonObject(with: StubProtocol.bodies[0]) as? [String: Any])
        XCTAssertEqual(set["code"] as? String, "STREAK_7")
        let clear = try XCTUnwrap(JSONSerialization.jsonObject(with: StubProtocol.bodies[1]) as? [String: Any])
        XCTAssertTrue(clear["code"] is NSNull, "해제는 code: null")
    }

    func testNotEarnedErrorKeepsItsCode() async {
        let api = stubAPI()
        StubProtocol.respond(404, #"{"code":"BADGE_NOT_EARNED","message":"획득하지 않은 업적입니다"}"#)
        do {
            try await BadgeRepository(api: api).setFeatured("EPIC_THING")
            XCTFail("오류가 나야 해요")
        } catch {
            XCTAssertEqual(error.apiCode, "BADGE_NOT_EARNED")
            XCTAssertEqual(error.userMessage, "아직 받지 않은 업적이에요")
        }
    }

    func testGroupMemberFeaturedBadgeParses() async throws {
        let api = stubAPI()
        StubProtocol.respond(path: "/api/groups/7", 200, #"{"id":7,"name":"친구들","ownerId":5,"relationType":"FRIEND","createdAt":"2026-10-01T09:00:00+09:00","memberCount":3,"maxMembers":6,"inviteCode":"ABC123","inviteUrl":"https://example.com/invite","dailyMissionCount":1,"missionSlots":[],"missionCount":0}"#)
        StubProtocol.respond(path: "/api/groups/7/members", 200, #"{"content":[{"userId":5,"nickname":"owner","role":"owner","featuredBadge":{"code":"STREAK_30","name":"30일 연속","tier":"RARE","imageKey":"streak_30"}},{"userId":8,"nickname":"me","role":"member","featuredBadge":null},{"userId":9,"nickname":"old","role":"member"}]}"#)
        let group = try await GroupRepository(api: api).detail(groupID: 7, myUserID: 8)
        // 있으면 이름·등급, null 이거나 필드가 없으면 표시 안 함
        XCTAssertEqual(group.members[0].featuredBadge, FeaturedBadge(code: "STREAK_30", name: "30일 연속", tier: .rare, imageKey: "streak_30"))
        XCTAssertNil(group.members[1].featuredBadge)
        XCTAssertNil(group.members[2].featuredBadge)
    }
}
