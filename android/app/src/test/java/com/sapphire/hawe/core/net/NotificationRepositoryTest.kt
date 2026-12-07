package com.sapphire.hawe.core.net

import com.sapphire.hawe.core.model.AvatarContent
import com.sapphire.hawe.core.model.NotificationType
import com.sapphire.hawe.designsystem.assets.ProfileCharacter
import java.time.Instant
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class NotificationRepositoryTest {
    @Test fun mapsListAndSkipsUnknownTypes() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"content":[
                {"id":1,"type":"poke","groupId":3,"groupName":"컴공 동기",
                 "fromUser":{"userId":7,"nickname":"서연","characterKey":"mulbangul","profileImageUrl":null},
                 "missionId":10,"submissionId":null,"body":"서연님이 콕 찔렀어요","isRead":false,
                 "createdAt":"2026-10-19T15:41:48+09:00"},
                {"id":2,"type":"topic","groupId":3,"groupName":"컴공 동기","fromUser":null,"missionId":11,
                 "isRead":true,"createdAt":"2026-10-19T09:00:00+09:00"},
                {"id":3,"type":"hug","groupId":3,"createdAt":"2026-10-19T09:00:00+09:00"}],
                "page":0,"size":50,"totalPages":1,"totalElements":3}"""))
            val items = NotificationRepository(ApiClient(server.url("/").toString(), InMemoryTokenStore())).list()
            assertEquals("/api/notifications?page=0&size=50&includeBadge=true", server.takeRequest().path)
            assertEquals(listOf(1L, 2L), items.map { it.id })
            val poke = items[0]
            assertEquals(NotificationType.POKE, poke.type)
            assertEquals("서연", poke.from?.nickname)
            assertEquals(AvatarContent.Character(ProfileCharacter.MULBANGUL), poke.from?.avatar)
            assertEquals(Instant.parse("2026-10-19T06:41:48Z"), poke.createdAt)
            assertFalse(poke.isRead)
            assertNull(items[1].from)
            assertNull(items[1].body)
        }
    }

    @Test fun badgeNotificationsHaveNoGroupAndBrokenRowsAreSkipped() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""{"content":[
                {"id":4,"type":"badge","groupId":null,"groupName":null,"fromUser":null,"missionId":null,
                 "body":"새 업적을 달성했어요: 첫 제출","isRead":false,"createdAt":"2026-11-03T21:10:00+09:00",
                 "badgeCode":"FIRST_SUBMISSION"},
                {"id":5,"type":"poke","createdAt":"2026-11-03T21:10:00+09:00"},
                {"id":6,"type":"topic","groupId":3,"createdAt":"어제"},
                {"id":7,"type":"cheer","createdAt":"2026-11-03T21:10:00+09:00"}],
                "page":0,"size":50,"totalPages":1,"totalElements":4}"""))
            val items = NotificationRepository(ApiClient(server.url("/").toString(), InMemoryTokenStore())).list()
            // 그룹이 없어도 되는 건 업적 알림뿐 · 시각을 못 읽는 항목 · 모르는 종류는 빼요(목록은 깨지지 않아요)
            assertEquals(listOf(4L), items.map { it.id })
            val badge = items.single()
            assertEquals(NotificationType.BADGE, badge.type)
            assertNull(badge.groupId)
            assertEquals("FIRST_SUBMISSION", badge.badgeCode)
            assertEquals("새 업적을 달성했어요: 첫 제출", badge.body)
        }
    }

    @Test fun marksReadWithPatch() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(204))
            server.enqueue(MockResponse().setResponseCode(204))
            val repository = NotificationRepository(ApiClient(server.url("/").toString(), InMemoryTokenStore()))
            repository.markRead(5)
            repository.markAllRead()
            val first = server.takeRequest(); val second = server.takeRequest()
            assertEquals("PATCH" to "/api/notifications/5/read", first.method to first.path)
            assertEquals("PATCH" to "/api/notifications/read-all", second.method to second.path)
        }
    }
}
