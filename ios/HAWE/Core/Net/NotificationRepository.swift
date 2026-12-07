import Foundation

/// 앱 안 알림 종류. rawValue 는 서버 `type` 값 (CONTRACT_DECISIONS §8-3, `reaction` 은 추가 요청, `badge` 는 업적 TODO_3/A4).
enum NotificationType: String, CaseIterable, Hashable {
    case topic, poke, comment, mention, reaction, badge
}

/// 알림 목록 한 줄. `from` 은 그 그룹의 표시 프로필이고, 미션 도착(`topic`)처럼 보낸 사람이 없으면 nil.
/// 업적 알림(`badge`)은 그룹이 없어서 `groupID` 가 nil 이고 `badgeCode` 가 있어요.
struct AppNotification: Identifiable, Hashable {
    var id: Int
    var type: NotificationType
    var groupID: Int?
    var groupName: String
    var from: Profile?
    var missionID: Int?
    var submissionID: Int?
    var body: String?
    var isRead: Bool
    var createdAt: Date
    var badgeCode: String? = nil
}

struct NotificationFromDTO: Decodable {
    let userId: Int
    let nickname: String
    let characterKey: String?
    let profileImageUrl: String?
}

/// 업적 알림처럼 그룹이 없는 종류가 있어서 `groupId` 는 null 일 수 있어요(목록 전체가 깨지지 않게).
struct NotificationDTO: Decodable {
    let id: Int
    let type: String
    let groupId: Int?
    let groupName: String?
    let fromUser: NotificationFromDTO?
    let missionId: Int?
    let submissionId: Int?
    let body: String?
    let isRead: Bool?
    let createdAt: String
    let badgeCode: String?
}

struct NotificationPageDTO: Decodable {
    let content: [NotificationDTO]
}

/// 앱 안 알림 목록 (`GET /api/notifications`) — 앱이 모르는 종류는 빼요.
/// 업적 알림은 `includeBadge=true` 를 보낸 앱에만 와요(구버전 앱 보호, TODO_3/A4).
final class NotificationRepository: Sendable {
    private let api: APIClient

    init(api: APIClient) {
        self.api = api
    }

    func list(page: Int = 0, size: Int = 50) async throws -> [AppNotification] {
        let dto: NotificationPageDTO = try await api.get("/api/notifications?page=\(page)&size=\(size)&includeBadge=true")
        return dto.content.compactMap { item in
            // 모르는 종류, 그룹이 있어야 하는데 없는 항목, 시각을 못 읽는 항목은 빼요(크래시 없음)
            guard let type = NotificationType(rawValue: item.type), type == .badge || item.groupId != nil,
                  let createdAt = ServerDate.instant(item.createdAt) else { return nil }
            let from = item.fromUser.map {
                Profile(avatar: api.avatar(characterKey: $0.characterKey, profileImageURL: $0.profileImageUrl), nickname: $0.nickname)
            }
            let body = item.body?.trimmingCharacters(in: .whitespaces).isEmpty == false ? item.body : nil
            return AppNotification(
                id: item.id, type: type, groupID: item.groupId, groupName: item.groupName ?? "", from: from,
                missionID: item.missionId, submissionID: item.submissionId, body: body,
                isRead: item.isRead ?? false, createdAt: createdAt,
                badgeCode: item.badgeCode?.isEmpty == false ? item.badgeCode : nil
            )
        }
    }

    func markRead(id: Int) async throws {
        try await api.patchNoContent("/api/notifications/\(id)/read")
    }

    func markAllRead() async throws {
        try await api.patchNoContent("/api/notifications/read-all")
    }
}
