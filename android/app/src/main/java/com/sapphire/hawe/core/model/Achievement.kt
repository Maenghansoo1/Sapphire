package com.sapphire.hawe.core.model

import java.time.Instant

/** 업적 등급(서버 `BadgeTier`). 앱이 모르는 값은 [COMMON] 으로 봐요. */
enum class BadgeTier(val label: String) {
    COMMON("일반"), RARE("희귀"), EPIC("특별");

    companion object {
        fun fromServer(value: String?): BadgeTier = entries.firstOrNull { it.name == value } ?: COMMON
    }
}

/**
 * 블록체인 기록 상태(서버 `MyBadgeResponse.status` 정규화값). 체인 연동이 꺼져 있으면 늘 [RECORDING] 이에요.
 * 앱이 모르는 값도 [RECORDING] 으로 봐요.
 */
enum class BadgeChainStatus {
    RECORDING, ON_CHAIN, FAILED;

    companion object {
        fun fromServer(value: String?): BadgeChainStatus = entries.firstOrNull { it.name == value } ?: RECORDING
    }
}

/** 그룹 멤버 목록에 보이는 그 멤버의 대표 배지(서버 `FeaturedBadgeView`). 이름·등급만 보여요. */
data class FeaturedBadge(val code: String, val name: String, val tier: BadgeTier)

/**
 * 업적 한 개(카탈로그 + 내 배지). 받은 업적만 [earnedAt]·[status]·[featured] 가 의미 있어요.
 * [explorerUrl] 은 블록체인에 기록됐을 때만 있어요(TODO_4/A1).
 */
data class Achievement(
    val code: String,
    val name: String,
    val description: String,
    val tier: BadgeTier,
    val target: Int,
    val progress: Int,
    val earned: Boolean,
    val earnedAt: Instant? = null,
    val status: BadgeChainStatus? = null,
    val explorerUrl: String? = null,
    val featured: Boolean = false,
)
