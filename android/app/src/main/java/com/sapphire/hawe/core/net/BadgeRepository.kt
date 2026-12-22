package com.sapphire.hawe.core.net

import com.sapphire.hawe.core.model.Achievement
import com.sapphire.hawe.core.model.BadgeChainStatus
import com.sapphire.hawe.core.model.BadgeTier
import com.sapphire.hawe.core.model.FeaturedBadge
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable

@Serializable internal data class BadgeCatalogDto(val code: String, val name: String = "", val description: String = "",
    val tier: String? = null, val imageKey: String? = null, val target: Int = 0, val progress: Int = 0,
    val earned: Boolean = false, val earnedAt: String? = null)
@Serializable internal data class MyBadgeDto(val code: String, val name: String = "", val description: String = "",
    val tier: String? = null, val imageKey: String? = null, val earnedAt: String? = null, val status: String? = null,
    val tokenId: String? = null, val explorerUrl: String? = null, val featured: Boolean = false)
@Serializable internal data class FeaturedBadgeDto(val code: String, val name: String = "", val tier: String? = null,
    val imageKey: String? = null)
@Serializable internal data class FeaturedBadgeRequestDto(val code: String?)

/** 업적(TODO_4/A1, 서버 TODO_3/A4). 지갑·주소·키는 다루지 않아요. */
class BadgeRepository(private val api: ApiClient) {
    /** 전체 업적과 진행도에 내가 받은 배지 정보(기록 상태·대표 여부)를 합쳐요. 순서는 서버 카탈로그 순서예요. */
    suspend fun achievements(): List<Achievement> = coroutineScope {
        val catalog = async { api.get<List<BadgeCatalogDto>>("/api/badges/catalog") }
        val mine = async { api.get<List<MyBadgeDto>>("/api/me/badges") }
        mergeAchievements(catalog.await(), mine.await())
    }

    /** 대표 배지를 정해요. [code] 가 null 이면 해제(서버가 가장 높은 등급을 대신 보여 줘요). */
    suspend fun setFeatured(code: String?) {
        api.execute("PUT", "/api/me/badges/featured", api.json.encodeToString(FeaturedBadgeRequestDto.serializer(),
            FeaturedBadgeRequestDto(code)), true)
    }
}

internal fun mergeAchievements(catalog: List<BadgeCatalogDto>, mine: List<MyBadgeDto>): List<Achievement> {
    val owned = mine.associateBy { it.code }
    return catalog.map { item ->
        val badge = owned[item.code]
        val earned = item.earned || badge != null
        Achievement(item.code, item.name.ifBlank { badge?.name.orEmpty() }, item.description.ifBlank { badge?.description.orEmpty() },
            BadgeTier.fromServer(item.tier), item.target, item.progress, earned,
            earnedAt = parseInstant(badge?.earnedAt ?: item.earnedAt),
            status = if (earned) BadgeChainStatus.fromServer(badge?.status) else null,
            explorerUrl = badge?.explorerUrl?.takeIf { badge.status == BadgeChainStatus.ON_CHAIN.name },
            featured = badge?.featured == true)
    }
}

internal fun FeaturedBadgeDto.toModel(): FeaturedBadge = FeaturedBadge(code, name, BadgeTier.fromServer(tier))

private fun parseInstant(value: String?): Instant? = value?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }
