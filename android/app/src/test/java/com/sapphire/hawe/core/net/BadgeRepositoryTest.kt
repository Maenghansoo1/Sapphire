package com.sapphire.hawe.core.net

import com.sapphire.hawe.core.model.BadgeChainStatus
import com.sapphire.hawe.core.model.BadgeTier
import java.time.Instant
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.*
import org.junit.Test

class BadgeRepositoryTest {
    @Test fun mergesCatalogWithMyBadges() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when (request.path) {
                    "/api/badges/catalog" -> MockResponse().setBody("""[
                        {"code":"FIRST_SUBMISSION","name":"첫 제출","description":"첫 번째 미션을 제출했어요.","tier":"COMMON",
                         "imageKey":"first_submission","target":1,"progress":1,"earned":true,"earnedAt":"2026-11-30T10:00:00+09:00"},
                        {"code":"STREAK_7","name":"7일 연속","description":"7일 연속","tier":"RARE","imageKey":"streak_7",
                         "target":7,"progress":3,"earned":false,"earnedAt":null},
                        {"code":"NEW_ONE","name":"새 업적","description":"","tier":"LEGENDARY","target":5,"progress":0,"earned":false}]""")
                    "/api/me/badges" -> MockResponse().setBody("""[
                        {"code":"FIRST_SUBMISSION","name":"첫 제출","description":"","tier":"COMMON","imageKey":"first_submission",
                         "earnedAt":"2026-11-30T10:00:00+09:00","status":"ON_CHAIN","tokenId":"12",
                         "explorerUrl":"https://sepolia.basescan.org/token/0xabc?a=12","featured":true}]""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
            val items = BadgeRepository(ApiClient(server.url("/").toString(), InMemoryTokenStore())).achievements()
            assertEquals(listOf("FIRST_SUBMISSION", "STREAK_7", "NEW_ONE"), items.map { it.code })
            val first = items[0]
            assertTrue(first.earned)
            assertTrue(first.featured)
            assertEquals(BadgeChainStatus.ON_CHAIN, first.status)
            assertEquals("https://sepolia.basescan.org/token/0xabc?a=12", first.explorerUrl)
            assertEquals(Instant.parse("2026-11-30T01:00:00Z"), first.earnedAt)
            val locked = items[1]
            assertFalse(locked.earned)
            assertNull(locked.status)
            assertEquals(3, locked.progress)
            assertEquals(BadgeTier.RARE, locked.tier)
            assertEquals(BadgeTier.COMMON, items[2].tier) // 모르는 등급은 일반으로
        }
    }

    @Test fun explorerUrlOnlyWhenOnChainAndUnknownStatusIsRecording() {
        val catalog = listOf(BadgeCatalogDto("A", "a", target = 1, progress = 1, earned = true))
        val recording = mergeAchievements(catalog, listOf(MyBadgeDto("A", status = "RECORDING", explorerUrl = "https://x")))
        assertNull(recording.single().explorerUrl)
        assertEquals(BadgeChainStatus.RECORDING, recording.single().status)
        val unknown = mergeAchievements(catalog, listOf(MyBadgeDto("A", status = "SOMETHING_NEW")))
        assertEquals(BadgeChainStatus.RECORDING, unknown.single().status)
    }

    @Test fun setFeaturedSendsPutWithCodeOrClears() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(204))
            server.enqueue(MockResponse().setResponseCode(204))
            val repository = BadgeRepository(ApiClient(server.url("/").toString(), InMemoryTokenStore()))
            repository.setFeatured("STREAK_7")
            repository.setFeatured(null)
            val set = server.takeRequest(); val clear = server.takeRequest()
            assertEquals("PUT" to "/api/me/badges/featured", set.method to set.path)
            assertEquals("""{"code":"STREAK_7"}""", set.body.readUtf8())
            assertEquals("PUT", clear.method)
            assertFalse(clear.body.readUtf8().contains("STREAK_7"))
        }
    }
}
