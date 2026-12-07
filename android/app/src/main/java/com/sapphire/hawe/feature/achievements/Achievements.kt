package com.sapphire.hawe.feature.achievements

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sapphire.hawe.core.HaweTime
import com.sapphire.hawe.core.model.BadgeChainStatus
import com.sapphire.hawe.core.model.CatalogBadge
import com.sapphire.hawe.core.model.FeaturedBadge
import com.sapphire.hawe.core.model.MyBadge
import com.sapphire.hawe.core.net.NetworkException
import com.sapphire.hawe.core.net.toUserMessage
import com.sapphire.hawe.designsystem.assets.HIcon
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** 업적 한 칸: 전체 목록의 항목 + 내가 받았으면 그 기록(상태·대표 여부). */
data class Achievement(val badge: CatalogBadge, val owned: MyBadge?) {
    val earned: Boolean get() = owned != null || badge.earned
    val earnedAt: Instant? get() = owned?.earnedAt ?: badge.earnedAt
    val featured: Boolean get() = owned?.featured == true
}

/** 전체 목록에 내 기록을 붙이고 [sortAchievements] 순서로 늘어놔요. 전체 목록에 없는 내 기록은 보이지 않아요. */
fun mergeAchievements(catalog: List<CatalogBadge>, mine: List<MyBadge>): List<Achievement> {
    val owned = mine.associateBy { it.code }
    return sortAchievements(catalog.map { Achievement(it, owned[it.code]) })
}

/** 받은 업적을 먼저(최근에 받은 순), 그다음 아직 못 받은 업적(진행도가 높은 순). 같으면 서버 목록 순서 그대로예요. */
fun sortAchievements(items: List<Achievement>): List<Achievement> {
    val (earned, locked) = items.partition { it.earned }
    return earned.sortedByDescending { it.earnedAt ?: Instant.EPOCH } +
        locked.sortedByDescending { progressFraction(it.badge.progress, it.badge.target) }
}

/** 진행 막대 비율(0~1). 목표가 0 이하이거나 진행도가 범위를 벗어나도 막대가 넘치지 않아요. */
fun progressFraction(progress: Int, target: Int): Float =
    if (target <= 0) 0f else (progress.coerceIn(0, target).toFloat() / target)

/** "3 / 10" — 목표를 넘거나 음수인 진행도는 잘라서 보여요. */
fun progressText(progress: Int, target: Int): String {
    val goal = target.coerceAtLeast(0)
    return "${progress.coerceIn(0, goal)} / $goal"
}

/** 상세 시트의 기록 상태 문구. 비난·불안·과장 문구를 쓰지 않아요. */
fun chainStatusText(status: BadgeChainStatus): String = when (status) {
    BadgeChainStatus.RECORDING -> "기록 준비 중이에요"
    BadgeChainStatus.ON_CHAIN -> "블록체인에 기록됐어요"
    BadgeChainStatus.FAILED -> "기록을 다시 시도하고 있어요"
}

/** "블록체인에서 확인" 버튼으로 열 주소. 블록체인에 기록됐고 http(s) 주소일 때만 있어요. */
fun explorerLink(badge: MyBadge?): String? = badge?.takeIf { it.status == BadgeChainStatus.ON_CHAIN }?.explorerUrl
    ?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

/** "2026년 11월 3일" (서울 날짜) */
fun earnedDateText(at: Instant): String {
    val date = at.atZone(HaweTime.SEOUL).toLocalDate()
    return "${date.year}년 ${date.monthValue}월 ${date.dayOfMonth}일"
}

/** 상세 시트의 대표 배지 버튼. 받은 업적에만 보여요. */
enum class FeaturedAction(val label: String) { SET("대표 배지로 설정"), CLEAR("대표 해제") }

fun featuredAction(item: Achievement): FeaturedAction? = when {
    !item.earned -> null
    item.featured -> FeaturedAction.CLEAR
    else -> FeaturedAction.SET
}

/** 대표 배지가 누구에게 보이는지 한 번 알려요. */
const val FEATURED_NOTICE = "대표 배지는 같은 그룹 친구들에게 보여요"

/** 화면 낭독용: 이름, 받았는지(또는 진행도), 대표인지 */
fun achievementDescription(item: Achievement): String = listOfNotNull(
    item.badge.name,
    if (item.earned) "받음" else "아직 못 받음, 진행 ${progressText(item.badge.progress, item.badge.target)}",
    "대표 배지".takeIf { item.featured },
).joinToString(", ")

/** 멤버 이름 옆 대표 배지를 눌렀을 때·프로필 시트: 이름과 등급만 */
fun featuredBadgeLabel(badge: FeaturedBadge): String = "${badge.name} · ${badge.tier.label}"

/**
 * 업적 그림. 디자인이 나오면 `imageKey` 별 아이콘을 [BADGE_ICONS] 에 넣어요.
 * 서버에 새 업적이 생겨 앱이 모르는 키가 와도 기본 아이콘으로 보여요.
 */
fun badgeIcon(imageKey: String): HIcon = BADGE_ICONS[imageKey] ?: HIcon.BADGE_TEMP

private val BADGE_ICONS: Map<String, HIcon> = emptyMap()

/** 전체 업적 중 받은 수 — 마이페이지 "업적 3 / 13" */
fun earnedSummary(catalog: List<CatalogBadge>): String = "${catalog.count { it.earned }} / ${catalog.size}"

sealed interface AchievementsState {
    data object Loading : AchievementsState
    data class Loaded(val items: List<Achievement>) : AchievementsState {
        /** 하나도 못 받았으면 "미션을 제출하면 첫 업적을 받아요" 안내를 보여요. */
        val earnedCount: Int get() = items.count { it.earned }
    }
    /** [offline] 이면 네트워크 문제, 아니면 서버 문제 */
    data class Failed(val offline: Boolean) : AchievementsState
}

/**
 * 업적 화면 상태(TODO_4/A1). 전체 목록과 내 기록을 함께 받아 합쳐요. 메인 스레드에서만 불러 주세요.
 * 대표 배지를 바꾸면 서버가 정한 대표(직접 고른 것 또는 가장 높은 등급)를 다시 받아 와요.
 */
class AchievementsController(
    private val scope: CoroutineScope,
    private val loadCatalog: suspend () -> List<CatalogBadge>,
    private val loadMine: suspend () -> List<MyBadge>,
    private val saveFeatured: suspend (code: String?) -> Unit,
) {
    var state by mutableStateOf<AchievementsState>(AchievementsState.Loading)
        private set
    /** 대표 배지를 바꾸는 중 — 버튼을 잠가요 */
    var saving by mutableStateOf(false)
        private set
    private var job: Job? = null

    fun load() {
        job?.cancel()
        if (state !is AchievementsState.Loaded) state = AchievementsState.Loading
        job = scope.launch {
            state = try {
                coroutineScope {
                    val catalog = async { loadCatalog() }
                    val mine = async { loadMine() }
                    AchievementsState.Loaded(mergeAchievements(catalog.await(), mine.await()))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                (state as? AchievementsState.Loaded) ?: AchievementsState.Failed(offline = error is NetworkException)
            }
        }
    }

    /** 대표 배지를 [code] 로 바꾸거나(null 이면 해제) 결과 안내 문구를 돌려줘요. 바꾸는 중이면 null. */
    suspend fun changeFeatured(code: String?): String? {
        if (saving) return null
        saving = true
        try {
            saveFeatured(code)
            val mine = try { loadMine() } catch (error: CancellationException) { throw error } catch (error: Exception) { null }
            (state as? AchievementsState.Loaded)?.let { loaded ->
                state = AchievementsState.Loaded(if (mine != null) mergeAchievements(loaded.items.map { it.badge }, mine)
                    else loaded.items.map { it.copy(owned = it.owned?.copy(featured = code != null && it.badge.code == code)) })
            }
            return if (code == null) "대표를 해제했어요. 가장 높은 등급이 자동으로 보여요" else "대표 배지로 설정했어요"
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            return error.toUserMessage()
        } finally {
            saving = false
        }
    }
}
