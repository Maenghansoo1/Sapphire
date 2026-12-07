package com.sapphire.hawe.core.model

import java.time.Instant

/** 업적 등급(서버 `tier`). 모르는 값은 [COMMON] 으로 봐요. */
enum class BadgeTier(val label: String) {
    COMMON("일반"), RARE("희귀"), EPIC("영웅");
    companion object { fun fromWire(value: String?): BadgeTier = entries.firstOrNull { it.name == value } ?: COMMON }
}

/**
 * 블록체인 기록 상태(서버가 정규화한 `status`). 지갑·코인 같은 개념은 화면에 내보이지 않아요.
 * 모르는 값은 [RECORDING](기록 준비 중)으로 봐요.
 */
enum class BadgeChainStatus {
    RECORDING, ON_CHAIN, FAILED;
    companion object { fun fromWire(value: String?): BadgeChainStatus = entries.firstOrNull { it.name == value } ?: RECORDING }
}

/** 내가 받은 업적(`GET /api/me/badges`). [tokenId]·[explorerUrl] 은 [BadgeChainStatus.ON_CHAIN] 일 때만 있어요. */
data class MyBadge(
    val code: String,
    val name: String,
    val description: String,
    val tier: BadgeTier,
    val imageKey: String,
    val earnedAt: Instant,
    val status: BadgeChainStatus,
    val tokenId: String?,
    val explorerUrl: String?,
    /** 그룹 친구들에게 보이는 대표 배지(직접 고른 것, 안 골랐으면 가장 높은 등급) */
    val featured: Boolean,
)

/** 전체 업적과 내 진행도(`GET /api/badges/catalog`). [progress] 는 받기 전에는 [target] 보다 작아요. */
data class CatalogBadge(
    val code: String,
    val name: String,
    val description: String,
    val tier: BadgeTier,
    val imageKey: String,
    val target: Int,
    val progress: Int,
    val earned: Boolean,
    val earnedAt: Instant?,
)

/** 그룹 멤버의 대표 배지(`GroupMemberResponse.featuredBadge`). 이름·등급만 보여요(상태·체인 정보 없음). */
data class FeaturedBadge(val code: String, val name: String, val tier: BadgeTier, val imageKey: String)
