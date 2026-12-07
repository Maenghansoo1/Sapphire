package com.sapphire.hawe.feature.achievements

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.sapphire.hawe.core.model.BadgeChainStatus
import com.sapphire.hawe.core.model.BadgeTier
import com.sapphire.hawe.core.net.BadgeRepository
import com.sapphire.hawe.designsystem.assets.HIconView
import com.sapphire.hawe.designsystem.components.*
import com.sapphire.hawe.designsystem.layout.ctaBottomPadding
import com.sapphire.hawe.designsystem.tokens.HColors
import com.sapphire.hawe.designsystem.tokens.HLayout
import com.sapphire.hawe.designsystem.tokens.HType
import kotlinx.coroutines.launch

/**
 * 업적(TODO_4/A1). 전체 업적을 받은 것(컬러)·못 받은 것(회색 + 진행도)으로 보여 주고, 누르면 상세 시트를 열어요.
 * [openCode] 가 있으면(업적 알림에서 들어옴) 불러온 뒤 그 업적 상세를 바로 열어요.
 * 지갑·코인·주소는 화면에 나오지 않아요. 임시 UI: Figma 확정 시 교체.
 */
@Composable
fun AchievementsScreen(repository: BadgeRepository, onBack: () -> Unit, openCode: String? = null) {
    val scope = rememberCoroutineScope()
    val controller = remember(repository, scope) {
        AchievementsController(scope, repository::catalog, repository::myBadges, repository::setFeatured)
    }
    val toast = rememberHToastState()
    val context = LocalContext.current
    var selectedCode by remember { mutableStateOf<String?>(null) }
    var pendingOpen by remember { mutableStateOf(openCode) }
    LaunchedEffect(controller) { controller.load() }
    val state = controller.state
    LaunchedEffect(state, pendingOpen) {
        val code = pendingOpen ?: return@LaunchedEffect
        if (state is AchievementsState.Loaded) {
            if (state.items.any { it.badge.code == code }) selectedCode = code
            pendingOpen = null
        }
    }

    Box(Modifier.fillMaxSize().background(HColors.bg)) {
        Column(Modifier.fillMaxSize().padding(horizontal = HLayout.screenPaddingCompact)) {
            HNavBar("업적", leading = HNavLeading.BACK, onLeading = onBack)
            when (state) {
                AchievementsState.Loading -> Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = HColors.accent, strokeWidth = 3.dp)
                }
                is AchievementsState.Failed -> Column(Modifier.fillMaxWidth().padding(top = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(if (state.offline) "네트워크 연결을 확인해 주세요" else "업적을 불러오지 못했어요",
                        style = HType.plex(15, FontWeight.SemiBold), color = HColors.ink)
                    HButton("다시 시도", height = 48.dp, onClick = controller::load)
                }
                is AchievementsState.Loaded -> AchievementGrid(state) { selectedCode = it.badge.code }
            }
        }
        HToastHost(toast)
    }

    val selected = (state as? AchievementsState.Loaded)?.items?.firstOrNull { it.badge.code == selectedCode }
    if (selected != null) AchievementSheet(selected, saving = controller.saving,
        onDismiss = { selectedCode = null },
        onExplorer = { url ->
            runCatching { openInCustomTab(context, url) }.onFailure { toast.show("링크를 열 수 없어요") }
        },
        onFeatured = { action ->
            scope.launch {
                controller.changeFeatured(if (action == FeaturedAction.SET) selected.badge.code else null)?.let(toast::show)
            }
        })
}

@Composable
private fun AchievementGrid(state: AchievementsState.Loaded, onOpen: (Achievement) -> Unit) {
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = ctaBottomPadding(24.dp)),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("받은 업적 ${state.earnedCount} / ${state.items.size}", style = HType.plex(15, FontWeight.SemiBold),
                    color = HColors.ink)
                if (state.earnedCount == 0) Text("미션을 제출하면 첫 업적을 받아요", style = HType.caption13,
                    color = HColors.textSecondary)
            }
        }
        items(state.items, key = { it.badge.code }) { item -> AchievementCell(item) { onOpen(item) } }
    }
}

@Composable
private fun AchievementCell(item: Achievement, onClick: () -> Unit) {
    val description = achievementDescription(item)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)
        .clearAndSetSemantics { contentDescription = description; role = Role.Button }
        .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BadgeMedal(item.badge.imageKey, item.badge.tier, item.earned, 64.dp)
        Text(item.badge.name, style = HType.plex(13, FontWeight.SemiBold),
            color = if (item.earned) HColors.ink else HColors.textTertiary,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        if (item.featured) Text("대표", Modifier.background(HColors.accentSubtle, CircleShape).padding(horizontal = 8.dp, vertical = 2.dp),
            style = HType.caption12, color = HColors.accentPressed)
        if (!item.earned) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            ProgressBar(progressFraction(item.badge.progress, item.badge.target), Modifier.width(56.dp))
            Text(progressText(item.badge.progress, item.badge.target), style = HType.caption12, color = HColors.textTertiary,
                maxLines = 1)
        }
    }
}

/** 업적 그림. 받은 것은 컬러 + 등급 테두리, 못 받은 것은 회색. 임시: 등급 색은 Figma 확정 시 교체 */
@Composable
fun BadgeMedal(imageKey: String, tier: BadgeTier, earned: Boolean, size: Dp) {
    val ring = when {
        !earned -> HColors.border
        tier == BadgeTier.EPIC -> HColors.ink
        tier == BadgeTier.RARE -> HColors.accent
        else -> HColors.controlBorder
    }
    Box(Modifier.size(size).background(if (earned) HColors.accentSubtle else HColors.surface, CircleShape)
        .border(if (earned && tier != BadgeTier.COMMON) 2.5.dp else 1.dp, ring, CircleShape),
        contentAlignment = Alignment.Center) {
        HIconView(badgeIcon(imageKey), size = size * 0.5f, color = if (earned) HColors.accentPressed else HColors.textDisabled)
    }
}

@Composable
private fun ProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.height(4.dp).background(HColors.line, CircleShape)) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(HColors.accent, CircleShape))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AchievementSheet(item: Achievement, saving: Boolean, onDismiss: () -> Unit, onExplorer: (String) -> Unit,
    onFeatured: (FeaturedAction) -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = HColors.bg) {
        Column(Modifier.fillMaxWidth().padding(horizontal = HLayout.screenPaddingCompact).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BadgeMedal(item.badge.imageKey, item.badge.tier, item.earned, 96.dp)
            Text(item.badge.name, style = HType.plex(20, FontWeight.Bold), color = HColors.ink, textAlign = TextAlign.Center,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.badge.tier.label, style = HType.caption13, color = HColors.textSecondary)
            if (item.badge.description.isNotBlank()) Text(item.badge.description, style = HType.body15, color = HColors.textBody,
                textAlign = TextAlign.Center)
            if (item.earned) {
                item.earnedAt?.let { Text("${earnedDateText(it)}에 받았어요", style = HType.caption13, color = HColors.textSecondary) }
                StatusLine(item.owned?.status ?: BadgeChainStatus.RECORDING)
                explorerLink(item.owned)?.let { url ->
                    HButton("블록체인에서 확인", Modifier.fillMaxWidth(), HButtonKind.SECONDARY, height = 48.dp) { onExplorer(url) }
                }
                featuredAction(item)?.let { action ->
                    HButton(action.label, Modifier.fillMaxWidth(),
                        if (action == FeaturedAction.SET) HButtonKind.PRIMARY else HButtonKind.GRAY, height = 48.dp,
                        enabled = !saving) { onFeatured(action) }
                    Text(FEATURED_NOTICE, style = HType.caption12, color = HColors.textSecondary, textAlign = TextAlign.Center)
                }
            } else {
                ProgressBar(progressFraction(item.badge.progress, item.badge.target), Modifier.fillMaxWidth(0.6f))
                Text("진행 ${progressText(item.badge.progress, item.badge.target)}", style = HType.caption13,
                    color = HColors.textSecondary)
            }
        }
    }
}

@Composable
private fun StatusLine(status: BadgeChainStatus) {
    Row(Modifier.background(HColors.surface, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(8.dp).background(if (status == BadgeChainStatus.ON_CHAIN) HColors.accent else HColors.textDisabled, CircleShape))
        Text(chainStatusText(status), style = HType.caption13, color = HColors.textBody)
    }
}
