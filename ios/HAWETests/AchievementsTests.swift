import XCTest
@testable import HAWE

/// Android `AchievementsLogicTest` · `BadgeRepositoryTest` 를 옮겼어요.
final class AchievementsTests: XCTestCase {
    private var api: APIClient!

    override func setUp() {
        StubProtocol.reset()
        let tokens = InMemoryTokenStore()
        tokens.save(access: "access", refresh: "refresh")
        api = APIClient(baseURL: URL(string: "http://stub.local")!, tokens: tokens, protocolClasses: [StubProtocol.self])
    }

    private func badge(_ code: String, earned: Bool = false, progress: Int = 0, target: Int = 10, at: String? = nil,
                       status: BadgeChainStatus? = nil, url: String? = nil, featured: Bool = false) -> Achievement {
        Achievement(code: code, name: code, description: "", tier: .common, target: target, progress: progress, earned: earned,
                    earnedAt: at.flatMap { ISO8601DateFormatter().date(from: $0) },
                    status: status ?? (earned ? .recording : nil), explorerURL: url, featured: featured)
    }

    // MARK: - 저장소

    func testMergesCatalogWithMyBadges() async throws {
        StubProtocol.respond(path: "/api/badges/catalog", 200, #"""
        [{"code":"FIRST_SUBMISSION","name":"첫 제출","description":"첫 번째 미션을 제출했어요.","tier":"COMMON",
          "imageKey":"first_submission","target":1,"progress":1,"earned":true,"earnedAt":"2026-11-30T10:00:00+09:00"},
         {"code":"STREAK_7","name":"7일 연속","description":"7일 연속","tier":"RARE","imageKey":"streak_7",
          "target":7,"progress":3,"earned":false,"earnedAt":null},
         {"code":"NEW_ONE","name":"새 업적","description":"","tier":"LEGENDARY","target":5,"progress":0,"earned":false}]
        """#)
        StubProtocol.respond(path: "/api/me/badges", 200, #"""
        [{"code":"FIRST_SUBMISSION","name":"첫 제출","description":"","tier":"COMMON","imageKey":"first_submission",
          "earnedAt":"2026-11-30T10:00:00+09:00","status":"ON_CHAIN","tokenId":"12",
          "explorerUrl":"https://sepolia.basescan.org/token/0xabc?a=12","featured":true}]
        """#)
        let items = try await BadgeRepository(api: api).achievements()
        XCTAssertEqual(items.map(\.code), ["FIRST_SUBMISSION", "STREAK_7", "NEW_ONE"])
        XCTAssertTrue(items[0].earned)
        XCTAssertTrue(items[0].featured)
        XCTAssertEqual(items[0].status, .onChain)
        XCTAssertEqual(items[0].explorerURL, "https://sepolia.basescan.org/token/0xabc?a=12")
        XCTAssertEqual(items[0].earnedAt, ISO8601DateFormatter().date(from: "2026-11-30T01:00:00Z"))
        XCTAssertFalse(items[1].earned)
        XCTAssertNil(items[1].status)
        XCTAssertEqual(items[1].progress, 3)
        XCTAssertEqual(items[1].tier, .rare)
        XCTAssertEqual(items[2].tier, .common) // 모르는 등급은 일반으로
    }

    func testExplorerURLOnlyWhenOnChainAndUnknownStatusIsRecording() throws {
        let catalog = try JSONDecoder().decode([BadgeCatalogDTO].self, from: Data(#"[{"code":"A","target":1,"progress":1,"earned":true}]"#.utf8))
        let recording = try JSONDecoder().decode([MyBadgeDTO].self, from: Data(#"[{"code":"A","status":"RECORDING","explorerUrl":"https://x"}]"#.utf8))
        let merged = BadgeRepository.merge(catalog: catalog, mine: recording)
        XCTAssertNil(merged[0].explorerURL)
        XCTAssertEqual(merged[0].status, .recording)
        let unknown = try JSONDecoder().decode([MyBadgeDTO].self, from: Data(#"[{"code":"A","status":"SOMETHING_NEW"}]"#.utf8))
        XCTAssertEqual(BadgeRepository.merge(catalog: catalog, mine: unknown)[0].status, .recording)
    }

    func testSetFeaturedSendsPutWithCodeOrClears() async throws {
        StubProtocol.respond(204, "")
        StubProtocol.respond(204, "")
        let repository = BadgeRepository(api: api)
        try await repository.setFeatured("STREAK_7")
        try await repository.setFeatured(nil)
        XCTAssertEqual(StubProtocol.requests.map(\.httpMethod), ["PUT", "PUT"])
        XCTAssertEqual(StubProtocol.requests.first?.url?.path, "/api/me/badges/featured")
        XCTAssertEqual(String(decoding: StubProtocol.bodies[0], as: UTF8.self), #"{"code":"STREAK_7"}"#)
        XCTAssertFalse(String(decoding: StubProtocol.bodies[1], as: UTF8.self).contains("STREAK_7"))
    }

    // MARK: - 문구·정렬·진행도

    func testStatusTextIsCalm() {
        XCTAssertEqual(AchievementsFormat.statusText(.recording), "기록 준비 중이에요")
        XCTAssertEqual(AchievementsFormat.statusText(.onChain), "블록체인에 기록됐어요")
        XCTAssertEqual(AchievementsFormat.statusText(.failed), "기록을 다시 시도하고 있어요")
    }

    func testProgressIsClamped() {
        XCTAssertEqual(AchievementsFormat.progressFraction(badge("a", progress: 3)), 0.3, accuracy: 0.0001)
        XCTAssertEqual(AchievementsFormat.progressFraction(badge("a", progress: 99)), 1)
        XCTAssertEqual(AchievementsFormat.progressFraction(badge("a", progress: -2)), 0)
        XCTAssertEqual(AchievementsFormat.progressFraction(badge("a", target: 0)), 0)
        XCTAssertEqual(AchievementsFormat.progressFraction(badge("a", earned: true, progress: 0)), 1)
        XCTAssertEqual(AchievementsFormat.progressText(badge("a", progress: 99)), "10 / 10")
        XCTAssertEqual(AchievementsFormat.progressText(badge("a", progress: -1)), "0 / 10")
        XCTAssertEqual(AchievementsFormat.progressText(badge("a", earned: true, progress: 2)), "10 / 10")
    }

    func testEarnedNewestFirstThenLockedByProgress() {
        let items = [badge("locked-low", progress: 1), badge("old", earned: true, at: "2026-11-01T00:00:00Z"),
                     badge("locked-high", progress: 8), badge("new", earned: true, at: "2026-11-20T00:00:00Z"),
                     badge("locked-tie", progress: 1)]
        XCTAssertEqual(AchievementsFormat.sorted(items).map(\.code), ["new", "old", "locked-high", "locked-low", "locked-tie"])
    }

    func testExplorerLinkOnlyForOnChainHTTP() {
        XCTAssertEqual(AchievementsFormat.explorerLink(badge("a", earned: true, status: .onChain, url: "https://x/token"))?.absoluteString, "https://x/token")
        XCTAssertNil(AchievementsFormat.explorerLink(badge("a", earned: true, status: .recording, url: "https://x/token")))
        XCTAssertNil(AchievementsFormat.explorerLink(badge("a", earned: true, status: .onChain, url: "javascript:alert(1)")))
        XCTAssertNil(AchievementsFormat.explorerLink(badge("a", earned: true, status: .onChain)))
    }

    func testWithFeaturedKeepsOnlyOneEarned() {
        let items = [badge("a", earned: true, featured: true), badge("b", earned: true), badge("c")]
        XCTAssertEqual(AchievementsFormat.withFeatured(items, code: "b").map(\.featured), [false, true, false])
        XCTAssertEqual(AchievementsFormat.withFeatured(items, code: "c").map(\.featured), [false, false, false])
        XCTAssertEqual(AchievementsFormat.withFeatured(items, code: nil).map(\.featured), [false, false, false])
    }

    func testAccessibilityTextAndEarnedDate() {
        XCTAssertEqual(AchievementsFormat.accessibilityText(badge("a", progress: 3)), "a, 일반 등급, 아직 못 받음 3 / 10")
        XCTAssertEqual(AchievementsFormat.accessibilityText(badge("a", earned: true, featured: true)), "a, 일반 등급, 획득함, 대표 배지")
        // 서울 날짜: 11/30 15:30Z → 12/1
        XCTAssertEqual(AchievementsFormat.earnedDateText(ISO8601DateFormatter().date(from: "2026-11-30T15:30:00Z")!), "2026.12.1 획득")
    }
}
