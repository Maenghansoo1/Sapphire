package com.sapphire.hawe.core.net

import com.sapphire.hawe.core.model.BadgeChainStatus
import com.sapphire.hawe.core.model.BadgeTier
import java.time.Instant
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class BadgeRepositoryTest {
    private fun repository(server: MockWebServer) = BadgeRepository(ApiClient(server.url("/").toString(), InMemoryTokenStore()))

    @Test fun myBadgesMapStatusAndSkipUnreadableDates() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""[
                {"code":"FIRST_SUBMISSION","name":"첫 제출","description":"첫 번째 미션을 제출했어요.","tier":"COMMON",
                 "imageKey":"first_submission","earnedAt":"2026-11-03T21:10:00+09:00","status":"ON_CHAIN","tokenId":"7",
                 "explorerUrl":"https://explorer.example/token/0xabc?a=7","featured":true},
                {"code":"STREAK_7","name":"7일 연속","tier":"LEGENDARY","imageKey":"streak_7",
                 "earnedAt":"2026-11-04T09:00:00+09:00","status":"SOMETHING_NEW"},
                {"code":"BROKEN","name":"깨짐","earnedAt":"???"}]"""))
            val badges = repository(server).myBadges()
            assertEquals("/api/me/badges", server.takeRequest().path)
            assertEquals(listOf("FIRST_SUBMISSION", "STREAK_7"), badges.map { it.code })  // 시각을 못 읽는 항목만 버려요
            val first = badges[0]
            assertEquals(BadgeChainStatus.ON_CHAIN, first.status)
            assertEquals(Instant.parse("2026-11-03T12:10:00Z"), first.earnedAt)
            assertEquals("7", first.tokenId)
            assertTrue(first.featured)
            val second = badges[1]
            assertEquals(BadgeTier.COMMON, second.tier)  // 모르는 등급
            assertEquals(BadgeChainStatus.RECORDING, second.status)  // 모르는 상태는 기록 준비 중
            assertNull(second.explorerUrl)
            assertFalse(second.featured)
        }
    }

    @Test fun catalogKeepsProgressAndOptionalEarnedAt() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setBody("""[
                {"code":"SUBMISSIONS_10","name":"제출 10회","description":"미션을 10회 제출했어요.","tier":"COMMON",
                 "imageKey":"submissions_10","target":10,"progress":3,"earned":false,"earnedAt":null},
                {"code":"SUBMISSIONS_50","name":"제출 50회","tier":"RARE","imageKey":"submissions_50","target":50,
                 "progress":50,"earned":true,"earnedAt":"2026-11-05T10:00:00+09:00"}]"""))
            val catalog = repository(server).catalog()
            assertEquals("/api/badges/catalog", server.takeRequest().path)
            assertEquals(3, catalog[0].progress)
            assertEquals(10, catalog[0].target)
            assertNull(catalog[0].earnedAt)
            assertEquals(BadgeTier.RARE, catalog[1].tier)
            assertTrue(catalog[1].earned)
            assertEquals(Instant.parse("2026-11-05T01:00:00Z"), catalog[1].earnedAt)
        }
    }

    @Test fun featuredIsSetOrClearedWithPut() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(204))
            server.enqueue(MockResponse().setResponseCode(204))
            val repository = repository(server)
            repository.setFeatured("STREAK_7")
            repository.setFeatured(null)
            val set = server.takeRequest()
            assertEquals("PUT" to "/api/me/badges/featured", set.method to set.path)
            assertEquals("""{"code":"STREAK_7"}""", set.body.readUtf8())
            val clear = server.takeRequest()
            assertEquals("PUT", clear.method)
            assertEquals("{}", clear.body.readUtf8())  // code 없음 = 해제(서버가 null 로 읽어요)
        }
    }

    @Test fun notEarnedErrorKeepsItsCode() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(404).setBody("""{"code":"BADGE_NOT_EARNED","message":"획득하지 않은 업적입니다"}"""))
            val error = runCatching { repository(server).setFeatured("EPIC_THING") }.exceptionOrNull()
            assertEquals("BADGE_NOT_EARNED", (error as? ApiException)?.code)
            assertEquals("아직 받지 않은 업적이에요", error?.toUserMessage())
        }
    }
}
