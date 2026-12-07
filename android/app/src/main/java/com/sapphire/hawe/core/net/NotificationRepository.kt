package com.sapphire.hawe.core.net

import com.sapphire.hawe.core.model.AppNotification
import com.sapphire.hawe.core.model.NotificationType
import com.sapphire.hawe.core.model.Profile
import java.time.OffsetDateTime

/**
 * 앱 안 알림 목록(`GET /api/notifications`, CONTRACT_DECISIONS §8-3). 앱이 모르는 종류는 빼요.
 * 업적 알림은 `includeBadge=true` 를 보낸 앱에만 와요(구버전 앱 보호, TODO_3/A4).
 */
class NotificationRepository(private val api: ApiClient) {
    suspend fun list(page: Int = 0, size: Int = 50): List<AppNotification> {
        val dto: NotificationPageDto = api.get("/api/notifications?page=$page&size=$size&includeBadge=true")
        return dto.content.mapNotNull { it.toModel() }
    }

    suspend fun markRead(id: Long) {
        api.execute("PATCH", "/api/notifications/$id/read", "{}", true)
    }

    suspend fun markAllRead() {
        api.execute("PATCH", "/api/notifications/read-all", "{}", true)
    }

    /** 모르는 종류, 그룹이 있어야 하는데 없는 항목, 시각을 못 읽는 항목은 빼요(크래시 없음). */
    private fun NotificationDto.toModel(): AppNotification? {
        val kind = NotificationType.fromWire(type) ?: return null
        if (kind != NotificationType.BADGE && groupId == null) return null
        val at = runCatching { OffsetDateTime.parse(createdAt).toInstant() }.getOrNull() ?: return null
        val from = fromUser?.let { Profile(api.avatarOf(it.characterKey, it.profileImageUrl), it.nickname) }
        return AppNotification(id, kind, groupId, groupName.orEmpty(), from, missionId, submissionId,
            body?.takeIf(String::isNotBlank), isRead, at, badgeCode?.takeIf(String::isNotBlank))
    }
}
