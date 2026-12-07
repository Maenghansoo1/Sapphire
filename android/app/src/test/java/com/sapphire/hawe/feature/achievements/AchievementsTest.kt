package com.sapphire.hawe.feature.achievements

import com.sapphire.hawe.core.model.BadgeChainStatus
import com.sapphire.hawe.core.model.BadgeTier
import com.sapphire.hawe.core.model.CatalogBadge
import com.sapphire.hawe.core.model.FeaturedBadge
import com.sapphire.hawe.core.model.MyBadge
import com.sapphire.hawe.core.net.ApiException
import com.sapphire.hawe.core.net.NetworkException
import com.sapphire.hawe.designsystem.assets.HIcon
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AchievementsTest {
    private fun catalog(code: String, progress: Int = 0, target: Int = 10, earned: Boolean = false,
        earnedAt: Instant? = null, tier: BadgeTier = BadgeTier.COMMON) =
        CatalogBadge(code, code, "설명", tier, code.lowercase(), target, progress, earned, earnedAt)

    private fun mine(code: String, at: String, status: BadgeChainStatus = BadgeChainStatus.RECORDING,
        featured: Boolean = false, explorerUrl: String? = null) =
        MyBadge(code, code, "설명", BadgeTier.COMMON, code.lowercase(), Instant.parse(at), status, null, explorerUrl, featured)

    // ---- 합치기·정렬 ----

    @Test fun earnedFirstByRecencyThenLockedByProgress() {
        val items = mergeAchievements(
            listOf(catalog("A", progress = 2), catalog("B", earned = true), catalog("C", progress = 8),
                catalog("D", earned = true), catalog("E", progress = 2), catalog("F", progress = 0, target = 0)),
            listOf(mine("B", "2026-11-01T00:00:00Z"), mine("D", "2026-11-05T00:00:00Z")))
        // 받은 것(최근 순) → 진행도 높은 순, 같으면 서버 순서
        assertEquals(listOf("D", "B", "C", "A", "E", "F"), items.map { it.badge.code })
        assertTrue(items[0].earned)
        assertEquals(Instant.parse("2026-11-05T00:00:00Z"), items[0].earnedAt)
    }

    @Test fun ownedBadgesOutsideCatalogAreHiddenAndCatalogOnlyEarnedStillCounts() {
        val items = mergeAchievements(listOf(catalog("A", earned = true, earnedAt = Instant.parse("2026-11-02T00:00:00Z"))),
            listOf(mine("GONE", "2026-11-01T00:00:00Z")))
        assertEquals(listOf("A"), items.map { it.badge.code })
        assertTrue(items[0].earned)  // 내 기록이 아직 없어도(경합) 전체 목록이 받았다고 하면 받은 것
        assertNull(items[0].owned)
        assertEquals(FeaturedAction.SET, featuredAction(items[0]))
    }

    // ---- 진행도 ----

    @Test fun progressIsClamped() {
        assertEquals(0.3f, progressFraction(3, 10), 1e-6f)
        assertEquals(1f, progressFraction(15, 10), 1e-6f)
        assertEquals(0f, progressFraction(-2, 10), 1e-6f)
        assertEquals(0f, progressFraction(3, 0), 1e-6f)
        assertEquals("3 / 10", progressText(3, 10))
        assertEquals("10 / 10", progressText(15, 10))
        assertEquals("0 / 10", progressText(-1, 10))
        assertEquals("0 / 0", progressText(5, -3))
    }

    // ---- 상태 문구·링크 ----

    @Test fun statusTextsAreCalm() {
        assertEquals("기록 준비 중이에요", chainStatusText(BadgeChainStatus.RECORDING))
        assertEquals("블록체인에 기록됐어요", chainStatusText(BadgeChainStatus.ON_CHAIN))
        assertEquals("기록을 다시 시도하고 있어요", chainStatusText(BadgeChainStatus.FAILED))
    }

    @Test fun explorerButtonOnlyForOnChainHttpLinks() {
        val url = "https://explorer.example/token/0xabc?a=7"
        assertEquals(url, explorerLink(mine("A", "2026-11-01T00:00:00Z", BadgeChainStatus.ON_CHAIN, explorerUrl = url)))
        assertNull(explorerLink(mine("A", "2026-11-01T00:00:00Z", BadgeChainStatus.RECORDING, explorerUrl = url)))
        assertNull(explorerLink(mine("A", "2026-11-01T00:00:00Z", BadgeChainStatus.ON_CHAIN, explorerUrl = null)))
        assertNull(explorerLink(mine("A", "2026-11-01T00:00:00Z", BadgeChainStatus.ON_CHAIN, explorerUrl = "javascript:alert(1)")))
        assertNull(explorerLink(null))
    }

    @Test fun earnedDateIsSeoulDate() {
        assertEquals("2026년 11월 4일", earnedDateText(Instant.parse("2026-11-03T15:30:00Z")))  // 서울 00:30
    }

    // ---- 대표 배지·문구 ----

    @Test fun featuredActionDependsOnState() {
        assertNull(featuredAction(Achievement(catalog("A"), null)))
        assertEquals(FeaturedAction.SET, featuredAction(Achievement(catalog("A", earned = true), mine("A", "2026-11-01T00:00:00Z"))))
        assertEquals(FeaturedAction.CLEAR,
            featuredAction(Achievement(catalog("A", earned = true), mine("A", "2026-11-01T00:00:00Z", featured = true))))
    }

    @Test fun descriptionsAndLabels() {
        assertEquals("A, 아직 못 받음, 진행 3 / 10", achievementDescription(Achievement(catalog("A", progress = 3), null)))
        assertEquals("A, 받음, 대표 배지",
            achievementDescription(Achievement(catalog("A", earned = true), mine("A", "2026-11-01T00:00:00Z", featured = true))))
        assertEquals("30일 연속 · 희귀", featuredBadgeLabel(FeaturedBadge("STREAK_30", "30일 연속", BadgeTier.RARE, "streak_30")))
        assertEquals("1 / 3", earnedSummary(listOf(catalog("A", earned = true), catalog("B"), catalog("C"))))
    }

    @Test fun unknownImageKeyUsesDefaultIcon() {
        assertEquals(HIcon.BADGE_TEMP, badgeIcon("brand_new_badge"))
        assertEquals(HIcon.BADGE_TEMP, badgeIcon(""))
    }

    // ---- 화면 상태 ----

    @Test fun loadsCatalogAndMineTogether() = runTest {
        val controller = AchievementsController(this, { listOf(catalog("A", earned = true), catalog("B")) },
            { listOf(mine("A", "2026-11-01T00:00:00Z")) }, { })
        assertEquals(AchievementsState.Loading, controller.state)
        controller.load()
        advanceUntilIdle()
        val loaded = controller.state as AchievementsState.Loaded
        assertEquals(listOf("A", "B"), loaded.items.map { it.badge.code })
        assertEquals(1, loaded.earnedCount)
    }

    @Test fun nothingEarnedStillShowsTheGrid() = runTest {
        val controller = AchievementsController(this, { listOf(catalog("A"), catalog("B")) }, { emptyList() }, { })
        controller.load()
        advanceUntilIdle()
        assertEquals(0, (controller.state as AchievementsState.Loaded).earnedCount)
    }

    @Test fun failuresSayWhyAndRetryWorks() = runTest {
        var fail: Exception? = NetworkException(IOException("offline"))
        val controller = AchievementsController(this, { fail?.let { throw it }; listOf(catalog("A")) }, { emptyList() }, { })
        controller.load()
        advanceUntilIdle()
        assertEquals(AchievementsState.Failed(offline = true), controller.state)
        fail = ApiException(500, "HTTP_500", "server")
        controller.load()
        advanceUntilIdle()
        assertEquals(AchievementsState.Failed(offline = false), controller.state)
        fail = null
        controller.load()
        advanceUntilIdle()
        assertTrue(controller.state is AchievementsState.Loaded)
    }

    @Test fun featuredChangeReloadsServerChoice() = runTest {
        var featured: String? = null
        val saved = mutableListOf<String?>()
        val controller = AchievementsController(this,
            { listOf(catalog("A", earned = true), catalog("B", earned = true, tier = BadgeTier.EPIC)) },
            // 서버는 해제하면 가장 높은 등급(B)을 대표로 보여요
            { listOf(mine("A", "2026-11-01T00:00:00Z", featured = (featured ?: "B") == "A"),
                mine("B", "2026-11-02T00:00:00Z", featured = (featured ?: "B") == "B")) },
            { code -> saved += code; featured = code })
        controller.load()
        advanceUntilIdle()
        assertEquals("대표 배지로 설정했어요", controller.changeFeatured("A"))
        assertEquals(listOf("A"), (controller.state as AchievementsState.Loaded).items.filter { it.featured }.map { it.badge.code })
        assertEquals("대표를 해제했어요. 가장 높은 등급이 자동으로 보여요", controller.changeFeatured(null))
        assertEquals(listOf("B"), (controller.state as AchievementsState.Loaded).items.filter { it.featured }.map { it.badge.code })
        assertEquals(listOf("A", null), saved)
        assertFalse(controller.saving)
    }

    @Test fun featuredChangeErrorKeepsStateAndExplains() = runTest {
        val controller = AchievementsController(this, { listOf(catalog("A", earned = true)) },
            { listOf(mine("A", "2026-11-01T00:00:00Z")) },
            { throw ApiException(404, "BADGE_NOT_EARNED", "획득하지 않은 업적입니다") })
        controller.load()
        advanceUntilIdle()
        val before = controller.state
        assertEquals("아직 받지 않은 업적이에요", controller.changeFeatured("A"))
        assertEquals(before, controller.state)
        assertFalse(controller.saving)
    }

    @Test fun featuredChangeWithoutReloadUpdatesLocally() = runTest {
        var reloads = 0
        val controller = AchievementsController(this, { listOf(catalog("A", earned = true), catalog("B", earned = true)) },
            { if (reloads++ > 0) throw NetworkException(IOException("offline")); listOf(mine("A", "2026-11-01T00:00:00Z"),
                mine("B", "2026-11-02T00:00:00Z", featured = true)) }, { })
        controller.load()
        advanceUntilIdle()
        controller.changeFeatured("A")
        assertEquals(listOf("A"), (controller.state as AchievementsState.Loaded).items.filter { it.featured }.map { it.badge.code })
    }
}
