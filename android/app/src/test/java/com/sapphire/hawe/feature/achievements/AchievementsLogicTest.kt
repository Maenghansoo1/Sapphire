package com.sapphire.hawe.feature.achievements

import com.sapphire.hawe.core.model.Achievement
import com.sapphire.hawe.core.model.BadgeChainStatus
import com.sapphire.hawe.core.model.BadgeTier
import com.sapphire.hawe.core.net.ApiException
import com.sapphire.hawe.core.net.NetworkException
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AchievementsLogicTest {
    private fun badge(code: String, earned: Boolean = false, progress: Int = 0, target: Int = 10, at: String? = null,
        status: BadgeChainStatus? = if (earned) BadgeChainStatus.RECORDING else null, url: String? = null, featured: Boolean = false) =
        Achievement(code, code, "", BadgeTier.COMMON, target, progress, earned, at?.let(Instant::parse), status, url, featured)

    @Test fun statusTextIsCalm() {
        assertEquals("기록 준비 중이에요", badgeStatusText(BadgeChainStatus.RECORDING))
        assertEquals("블록체인에 기록됐어요", badgeStatusText(BadgeChainStatus.ON_CHAIN))
        assertEquals("기록을 다시 시도하고 있어요", badgeStatusText(BadgeChainStatus.FAILED))
    }

    @Test fun progressIsClamped() {
        assertEquals(0.3f, progressFraction(badge("a", progress = 3)), 0.0001f)
        assertEquals(1f, progressFraction(badge("a", progress = 99)), 0f)
        assertEquals(0f, progressFraction(badge("a", progress = -2)), 0f)
        assertEquals(0f, progressFraction(badge("a", target = 0)), 0f)
        assertEquals(1f, progressFraction(badge("a", earned = true, progress = 0)), 0f)
        assertEquals("10 / 10", progressText(badge("a", progress = 99)))
        assertEquals("0 / 10", progressText(badge("a", progress = -1)))
        assertEquals("10 / 10", progressText(badge("a", earned = true, progress = 2)))
    }

    @Test fun earnedNewestFirstThenLockedByProgress() {
        val items = listOf(badge("locked-low", progress = 1), badge("old", earned = true, at = "2026-11-01T00:00:00Z"),
            badge("locked-high", progress = 8), badge("new", earned = true, at = "2026-11-20T00:00:00Z"),
            badge("locked-tie", progress = 1))
        assertEquals(listOf("new", "old", "locked-high", "locked-low", "locked-tie"), sortAchievements(items).map { it.code })
    }

    @Test fun explorerLinkOnlyForOnChainHttp() {
        assertEquals("https://x/token", explorerLink(badge("a", true, status = BadgeChainStatus.ON_CHAIN, url = "https://x/token")))
        assertNull(explorerLink(badge("a", true, status = BadgeChainStatus.RECORDING, url = "https://x/token")))
        assertNull(explorerLink(badge("a", true, status = BadgeChainStatus.ON_CHAIN, url = "javascript:alert(1)")))
        assertNull(explorerLink(badge("a", true, status = BadgeChainStatus.ON_CHAIN)))
    }

    @Test fun withFeaturedKeepsOnlyOneEarned() {
        val items = listOf(badge("a", true, featured = true), badge("b", true), badge("c"))
        assertEquals(listOf(false, true, false), withFeatured(items, "b").map { it.featured })
        assertEquals(listOf(false, false, false), withFeatured(items, "c").map { it.featured })
        assertEquals(listOf(false, false, false), withFeatured(items, null).map { it.featured })
    }

    @Test fun descriptionReadsStateAndProgress() {
        assertEquals("a, 일반 등급, 아직 못 받음 3 / 10", achievementDescription(badge("a", progress = 3)))
        assertEquals("a, 일반 등급, 획득함, 대표 배지", achievementDescription(badge("a", true, featured = true)))
    }

    @Test fun controllerLoadsSortsAndFails() = runTest {
        var calls = 0
        val controller = AchievementsController(this, {
            calls++
            if (calls == 1) throw NetworkException(IOException("offline"))
            listOf(badge("x", progress = 1), badge("y", true, at = "2026-11-01T00:00:00Z"))
        }, { })
        assertEquals(AchievementsState.Loading, controller.state)
        controller.refresh(); advanceUntilIdle()
        assertEquals(AchievementsState.Failed(offline = true), controller.state)
        controller.refresh(); advanceUntilIdle()
        val loaded = controller.state as AchievementsState.Loaded
        assertEquals(listOf("y", "x"), loaded.items.map { it.code })
        assertEquals(1, loaded.earnedCount)
    }

    @Test fun refreshFailureKeepsLoadedListAndShowsMessage() = runTest {
        var fail = false
        val messages = mutableListOf<String>()
        val controller = AchievementsController(this, { if (fail) throw ApiException(500, "X", "서버 오류") else listOf(badge("a")) },
            { }, messages::add)
        controller.refresh(); advanceUntilIdle()
        fail = true
        controller.refresh(); advanceUntilIdle()
        assertTrue(controller.state is AchievementsState.Loaded)
        assertEquals(1, messages.size)
    }

    @Test fun toggleFeaturedIsOptimisticAndRollsBack() = runTest {
        val saved = mutableListOf<String?>()
        val gate = CompletableDeferred<Unit>()
        var reject = false
        val messages = mutableListOf<String>()
        val controller = AchievementsController(this, { listOf(badge("a", true, featured = true), badge("b", true), badge("c")) },
            { code -> gate.await(); if (reject) throw ApiException(400, "BADGE_NOT_EARNED", "아직 받지 않은 배지예요"); saved += code },
            messages::add)
        controller.refresh(); advanceUntilIdle()

        controller.toggleFeatured("b"); runCurrent()
        assertTrue(controller.saving)
        assertEquals(listOf("b"), (controller.state as AchievementsState.Loaded).items.filter { it.featured }.map { it.code })
        controller.toggleFeatured("a") // 저장 중에는 무시
        gate.complete(Unit); advanceUntilIdle()
        assertFalse(controller.saving)
        assertEquals(listOf<String?>("b"), saved)
        assertEquals("대표 배지로 정했어요", messages.last())

        controller.toggleFeatured("b"); advanceUntilIdle() // 이미 대표면 해제
        assertEquals(listOf<String?>("b", null), saved)
        assertTrue((controller.state as AchievementsState.Loaded).items.none { it.featured })

        controller.toggleFeatured("c"); advanceUntilIdle() // 받지 않은 업적은 무시
        assertEquals(2, saved.size)

        reject = true
        controller.toggleFeatured("a"); advanceUntilIdle()
        assertTrue((controller.state as AchievementsState.Loaded).items.none { it.featured })
        assertEquals("아직 받지 않은 배지예요", messages.last())
    }
}
