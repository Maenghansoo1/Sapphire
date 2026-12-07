import XCTest
@testable import HAWE

/// Android `NotificationRepositoryTest` · `NotificationFormatTest` 를 옮겼어요.
final class NotificationTests: XCTestCase {
    private var api: APIClient!

    override func setUp() {
        StubProtocol.reset()
        let tokens = InMemoryTokenStore()
        tokens.save(access: "access", refresh: "refresh")
        api = APIClient(baseURL: URL(string: "http://stub.local")!, tokens: tokens, protocolClasses: [StubProtocol.self])
    }

    private let now = ISO8601DateFormatter().date(from: "2026-10-19T06:00:00Z")! // 서울 15:00

    private func item(_ type: NotificationType, from: String? = "서연", body: String? = nil, missionID: Int? = 10, at: Date? = nil) -> AppNotification {
        AppNotification(id: 1, type: type, groupID: 3, groupName: "컴공 동기",
                        from: from.map { Profile(avatar: .character(.mulbangul), nickname: $0) },
                        missionID: missionID, submissionID: nil, body: body, isRead: false, createdAt: at ?? now)
    }

    func testListMapsAndSkipsUnknownTypes() async throws {
        StubProtocol.respond(200, #"""
        {"content":[
          {"id":1,"type":"poke","groupId":3,"groupName":"컴공 동기",
           "fromUser":{"userId":7,"nickname":"서연","characterKey":"mulbangul","profileImageUrl":null},
           "missionId":10,"submissionId":null,"body":"서연님이 콕 찔렀어요","isRead":false,"createdAt":"2026-10-19T15:41:48+09:00"},
          {"id":2,"type":"topic","groupId":3,"groupName":"컴공 동기","fromUser":null,"missionId":11,"isRead":true,"createdAt":"2026-10-19T09:00:00+09:00"},
          {"id":3,"type":"hug","groupId":3,"createdAt":"2026-10-19T09:00:00+09:00"}],
         "page":0,"size":50,"totalPages":1,"totalElements":3}
        """#)
        let items = try await NotificationRepository(api: api).list()
        XCTAssertEqual(StubProtocol.requests.first?.url?.path, "/api/notifications")
        XCTAssertEqual(items.map(\.id), [1, 2])
        XCTAssertEqual(items[0].type, .poke)
        XCTAssertEqual(items[0].from?.nickname, "서연")
        XCTAssertEqual(items[0].createdAt, ISO8601DateFormatter().date(from: "2026-10-19T06:41:48Z"))
        XCTAssertFalse(items[0].isRead)
        XCTAssertNil(items[1].from)
        XCTAssertNil(items[1].body)
    }

    func testMarkReadUsesPatch() async throws {
        StubProtocol.respond(204, "")
        StubProtocol.respond(204, "")
        let repository = NotificationRepository(api: api)
        try await repository.markRead(id: 5)
        try await repository.markAllRead()
        XCTAssertEqual(StubProtocol.requests.map(\.httpMethod), ["PATCH", "PATCH"])
        XCTAssertEqual(StubProtocol.requests.map { $0.url?.path }, ["/api/notifications/5/read", "/api/notifications/read-all"])
    }

    func testFallbackTextPerType() {
        XCTAssertEqual(NotificationFormat.text(item(.topic, from: nil)), "오늘의 미션이 열렸어요")
        XCTAssertEqual(NotificationFormat.text(item(.poke)), "서연님이 콕 찔렀어요")
        XCTAssertEqual(NotificationFormat.text(item(.comment)), "서연님이 내 작품에 댓글을 남겼어요")
        XCTAssertEqual(NotificationFormat.text(item(.mention)), "서연님이 댓글에서 나를 불렀어요")
        XCTAssertEqual(NotificationFormat.text(item(.reaction)), "서연님이 내 작품에 반응을 남겼어요")
        XCTAssertEqual(NotificationFormat.text(item(.poke, body: "서버 문장")), "서버 문장")
    }

    func testTargetFollowsContractRules() {
        XCTAssertEqual(NotificationFormat.target(item(.poke), groupExists: false, canOpenResults: true), .missing)
        XCTAssertEqual(NotificationFormat.target(item(.poke), groupExists: true, canOpenResults: true), .mission(groupID: 3))
        XCTAssertEqual(NotificationFormat.target(item(.comment), groupExists: true, canOpenResults: true), .results(groupID: 3, missionID: 10))
        XCTAssertEqual(NotificationFormat.target(item(.reaction), groupExists: true, canOpenResults: true), .results(groupID: 3, missionID: 10))
        XCTAssertEqual(NotificationFormat.target(item(.mention), groupExists: true, canOpenResults: false), .mission(groupID: 3))
        XCTAssertEqual(NotificationFormat.target(item(.comment, missionID: nil), groupExists: true, canOpenResults: true), .mission(groupID: 3))
    }

    // MARK: - 업적 알림 (TODO_4/I4)

    func testBadgeNotificationsHaveNoGroupAndBrokenRowsAreSkipped() async throws {
        StubProtocol.respond(200, #"""
        {"content":[
          {"id":4,"type":"badge","groupId":null,"groupName":null,"fromUser":null,"missionId":null,
           "body":"새 업적을 달성했어요: 첫 제출","isRead":false,"createdAt":"2026-11-03T21:10:00+09:00","badgeCode":"FIRST_SUBMISSION"},
          {"id":5,"type":"poke","groupId":null,"createdAt":"2026-11-03T21:10:00+09:00"},
          {"id":6,"type":"topic","groupId":3,"createdAt":"어제"},
          {"id":7,"type":"cheer","groupId":null,"createdAt":"2026-11-03T21:10:00+09:00"}],
         "page":0,"size":50,"totalPages":1,"totalElements":4}
        """#)
        let items = try await NotificationRepository(api: api).list()
        let query = URLComponents(url: try XCTUnwrap(StubProtocol.requests.first?.url), resolvingAgainstBaseURL: false)?.queryItems
        XCTAssertEqual(query?.first { $0.name == "includeBadge" }?.value, "true")
        // 그룹이 없어도 되는 건 업적 알림뿐 · 시각을 못 읽는 항목 · 모르는 종류는 빼요(목록은 깨지지 않아요)
        XCTAssertEqual(items.map(\.id), [4])
        XCTAssertEqual(items[0].type, .badge)
        XCTAssertNil(items[0].groupID)
        XCTAssertEqual(items[0].badgeCode, "FIRST_SUBMISSION")
        XCTAssertEqual(items[0].body, "새 업적을 달성했어요: 첫 제출")
    }

    func testBadgeNotificationsOpenAchievements() {
        var badge = item(.badge, from: nil, missionID: nil)
        badge.groupID = nil
        badge.groupName = ""
        badge.badgeCode = "STREAK_7"
        XCTAssertEqual(NotificationFormat.text(badge), "새 업적을 달성했어요")
        XCTAssertEqual(NotificationFormat.source(badge), "업적")
        XCTAssertEqual(NotificationFormat.source(item(.poke)), "컴공 동기")
        XCTAssertEqual(NotificationFormat.badgeIcon(.badge), .badgeTemp)
        // 그룹이 없어도 업적 화면(그 업적 상세)으로 가요
        XCTAssertEqual(NotificationFormat.target(badge, groupExists: false, canOpenResults: false), .achievement(code: "STREAK_7"))
        badge.badgeCode = nil
        XCTAssertEqual(NotificationFormat.target(badge, groupExists: false, canOpenResults: false), .achievement(code: nil))
        // 그룹 알림인데 그룹 번호가 없으면 열 수 없어요
        var orphan = item(.poke)
        orphan.groupID = nil
        XCTAssertEqual(NotificationFormat.target(orphan, groupExists: true, canOpenResults: true), .missing)
    }

    func testSplitsTodayAndEarlierBySeoulDate() {
        let today = item(.poke, at: ISO8601DateFormatter().date(from: "2026-10-18T15:30:00Z")) // 서울 10/19 00:30
        let yesterday = item(.poke, at: ISO8601DateFormatter().date(from: "2026-10-18T14:30:00Z")) // 서울 10/18 23:30
        let sections = NotificationFormat.sections([today, yesterday], now: now)
        XCTAssertEqual(sections.map(\.0), [.today, .earlier])
        XCTAssertEqual(sections.map(\.1), [[today], [yesterday]])
        XCTAssertEqual(NotificationFormat.relativeText(now.addingTimeInterval(-300), now: now), "5분 전")
    }
}
