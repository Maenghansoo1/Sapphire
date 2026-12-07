package com.sapphire.hawe.core.net

import kotlinx.serialization.Serializable

@Serializable internal data class NotificationFromDto(val userId: Long, val nickname: String,
    val characterKey: String? = null, val profileImageUrl: String? = null)

/**
 * 업적 알림처럼 그룹이 없는 종류가 있어서 [groupId]·[groupName] 은 비어 있을 수 있어요.
 * 서버는 null 도 `"groupName":null` 로 보내서 null 을 받아야 목록 전체가 깨지지 않아요.
 */
@Serializable internal data class NotificationDto(val id: Long, val type: String, val groupId: Long? = null,
    val groupName: String? = null, val fromUser: NotificationFromDto? = null, val missionId: Long? = null,
    val submissionId: Long? = null, val body: String? = null, val isRead: Boolean = false, val createdAt: String,
    val badgeCode: String? = null)

@Serializable internal data class NotificationPageDto(val content: List<NotificationDto>, val page: Int = 0,
    val size: Int = 0, val totalPages: Int = 1, val totalElements: Long = 0)
