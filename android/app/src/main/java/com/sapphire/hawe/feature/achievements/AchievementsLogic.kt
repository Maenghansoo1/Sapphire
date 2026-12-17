package com.sapphire.hawe.feature.achievements

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sapphire.hawe.core.HaweTime
import com.sapphire.hawe.core.model.Achievement
import com.sapphire.hawe.core.model.BadgeChainStatus
import com.sapphire.hawe.core.net.NetworkException
import com.sapphire.hawe.core.net.toUserMessage
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 대표 배지를 고르지 않았을 때 다른 사람에게 보이는 배지 안내(서버 `FeaturedBadgeSelector`). */
const val FEATURED_AUTO_NOTE = "대표 배지를 고르지 않으면 가장 높은 등급의 배지가 보여요"
/** 대표 배지가 누구에게 보이는지 한 번 알려요. */
const val FEATURED_PUBLIC_NOTE = "대표 배지는 같은 그룹 친구들에게 보여요"

/** 상세 시트의 기록 상태 문구. 과장하거나 불안하게 하는 말은 쓰지 않아요. */
fun badgeStatusText(status: BadgeChainStatus): String = when (status) {
    BadgeChainStatus.RECORDING -> "기록 준비 중이에요"
    BadgeChainStatus.ON_CHAIN -> "블록체인에 기록됐어요"
    BadgeChainStatus.FAILED -> "기록을 다시 시도하고 있어요"
}

/** 진행 막대 비율 0~1. 받은 업적은 늘 1, 목표가 0 이하면 0. */
fun progressFraction(achievement: Achievement): Float = when {
    achievement.earned -> 1f
    achievement.target <= 0 -> 0f
    else -> (achievement.progress.toFloat() / achievement.target).coerceIn(0f, 1f)
}

/** "3 / 10". 진행도는 0 ~ 목표로 잘라요. */
fun progressText(achievement: Achievement): String {
    val target = achievement.target.coerceAtLeast(0)
    val progress = if (achievement.earned) target else achievement.progress.coerceIn(0, target)
    return "$progress / $target"
}

/** 받은 업적 최신순 → 못 받은 업적은 진행률 높은 순. 같으면 서버 카탈로그 순서 그대로예요. */
fun sortAchievements(items: List<Achievement>): List<Achievement> {
    val (earned, locked) = items.partition { it.earned }
    return earned.sortedByDescending { it.earnedAt ?: Instant.EPOCH } + locked.sortedByDescending { progressFraction(it) }
}

/** "2026.11.30 획득" (서울 날짜) */
fun earnedDateText(instant: Instant): String {
    val date = instant.atZone(HaweTime.SEOUL).toLocalDate()
    return "${date.year}.${date.monthValue}.${date.dayOfMonth} 획득"
}

/** 화면 낭독용: 이름, 등급, 받았는지, 진행도, 대표 여부 */
fun achievementDescription(achievement: Achievement): String = listOfNotNull(
    achievement.name, "${achievement.tier.label} 등급",
    if (achievement.earned) "획득함" else "아직 못 받음 ${progressText(achievement)}",
    "대표 배지".takeIf { achievement.featured },
).joinToString(", ")

/** "블록체인에서 확인" 버튼을 보일지. 기록됐고 http(s) 주소가 있을 때만 보여요. */
fun explorerLink(achievement: Achievement): String? = achievement.explorerUrl
    ?.takeIf { achievement.status == BadgeChainStatus.ON_CHAIN }
    ?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

/** 대표 배지를 [code] 로 바꾼 목록(null 이면 모두 해제). 서버 응답을 기다리지 않고 바로 보여 줄 때 써요. */
fun withFeatured(items: List<Achievement>, code: String?): List<Achievement> =
    items.map { it.copy(featured = code != null && it.code == code && it.earned) }

sealed interface AchievementsState {
    data object Loading : AchievementsState
    data class Loaded(val items: List<Achievement>) : AchievementsState {
        val earnedCount: Int get() = items.count { it.earned }
    }
    /** [offline] 이면 네트워크 문제, 아니면 서버 문제 */
    data class Failed(val offline: Boolean) : AchievementsState
}

/**
 * 업적 화면 상태(TODO_4/A1). 불러오기·다시 시도·대표 배지 설정을 맡아요. 메인 스레드에서만 불러 주세요.
 * 대표 배지는 먼저 화면에 반영하고, 서버가 거절하면 되돌린 뒤 [onMessage] 로 알려요.
 */
class AchievementsController(
    private val scope: CoroutineScope,
    private val load: suspend () -> List<Achievement>,
    private val saveFeatured: suspend (code: String?) -> Unit,
    private val onMessage: (String) -> Unit = {},
) {
    var state by mutableStateOf<AchievementsState>(AchievementsState.Loading)
        private set
    var saving by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun refresh() {
        job?.cancel()
        if (state !is AchievementsState.Loaded) state = AchievementsState.Loading
        job = scope.launch {
            state = try {
                AchievementsState.Loaded(sortAchievements(load()))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (state is AchievementsState.Loaded) { onMessage(error.toUserMessage()); state }
                else AchievementsState.Failed(offline = error is NetworkException)
            }
        }
    }

    /** [code] 를 대표로 정하거나, 이미 대표면 해제해요. 받지 않은 업적은 무시해요. */
    fun toggleFeatured(code: String) {
        val loaded = state as? AchievementsState.Loaded ?: return
        val target = loaded.items.firstOrNull { it.code == code }?.takeIf { it.earned } ?: return
        if (saving) return
        val next = if (target.featured) null else code
        val before = loaded.items
        state = AchievementsState.Loaded(withFeatured(before, next))
        saving = true
        scope.launch {
            try {
                saveFeatured(next)
                onMessage(if (next == null) "대표 배지를 해제했어요" else "대표 배지로 정했어요")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                (state as? AchievementsState.Loaded)?.let { state = it.copy(items = before) }
                onMessage(error.toUserMessage())
            } finally {
                saving = false
            }
        }
    }
}
