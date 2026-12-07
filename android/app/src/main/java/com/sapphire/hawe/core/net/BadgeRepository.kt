package com.sapphire.hawe.core.net

import com.sapphire.hawe.core.model.BadgeChainStatus
import com.sapphire.hawe.core.model.BadgeTier
import com.sapphire.hawe.core.model.CatalogBadge
import com.sapphire.hawe.core.model.FeaturedBadge
import com.sapphire.hawe.core.model.MyBadge
import java.time.OffsetDateTime
import kotlinx.serialization.Serializable

@Serializable internal data class MyBadgeDto(val code: String, val name: String, val description: String = "",
    val tier: String? = null, val imageKey: String = "", val earnedAt: String, val status: String? = null,
    val tokenId: String? = null, val explorerUrl: String? = null, val featured: Boolean = false)

@Serializable internal data class BadgeCatalogDto(val code: String, val name: String, val description: String = "",
    val tier: String? = null, val imageKey: String = "", val target: Int = 0, val progress: Int = 0,
    val earned: Boolean = false, val earnedAt: String? = null)

@Serializable internal data class FeaturedBadgeDto(val code: String, val name: String, val tier: String? = null,
    val imageKey: String = "")

/** `code` 가 null 이면 대표 해제 — 가장 높은 등급이 자동으로 보여요. */
@Serializable internal data class FeaturedBadgeRequestDto(val code: String?)

/** 업적(TODO_3/A4 API). 지갑·주소·키는 앱에 오지 않고 저장하지도 않아요. */
class BadgeRepository(private val api: ApiClient) {
    suspend fun myBadges(): List<MyBadge> =
        api.get<List<MyBadgeDto>>("/api/me/badges").mapNotNull { it.toModel() }

    suspend fun catalog(): List<CatalogBadge> =
        api.get<List<BadgeCatalogDto>>("/api/badges/catalog").map { it.toModel() }

    /** 대표 배지를 바꿔요(204). [code] 가 null 이면 해제. 받지 않은 업적이면 서버가 `BADGE_NOT_EARNED` 를 줘요. */
    suspend fun setFeatured(code: String?) {
        api.execute("PUT", "/api/me/badges/featured", api.json.encodeToString(FeaturedBadgeRequestDto.serializer(),
            FeaturedBadgeRequestDto(code)), true)
    }
}

/** 받은 시각을 못 읽는 항목만 버려요(크래시 없음). */
internal fun MyBadgeDto.toModel(): MyBadge? {
    val earned = runCatching { OffsetDateTime.parse(earnedAt).toInstant() }.getOrNull() ?: return null
    return MyBadge(code, name, description, BadgeTier.fromWire(tier), imageKey, earned, BadgeChainStatus.fromWire(status),
        tokenId, explorerUrl, featured)
}

internal fun BadgeCatalogDto.toModel(): CatalogBadge = CatalogBadge(code, name, description, BadgeTier.fromWire(tier),
    imageKey, target, progress, earned, earnedAt?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() })

internal fun FeaturedBadgeDto.toModel(): FeaturedBadge = FeaturedBadge(code, name, BadgeTier.fromWire(tier), imageKey)
