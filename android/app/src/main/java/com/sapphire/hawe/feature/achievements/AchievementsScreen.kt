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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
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
import com.sapphire.hawe.core.model.Achievement
import com.sapphire.hawe.core.model.BadgeTier
import com.sapphire.hawe.core.net.BadgeRepository
import com.sapphire.hawe.designsystem.assets.HIcon
import com.sapphire.hawe.designsystem.assets.HIconView
import com.sapphire.hawe.designsystem.components.HButton
import com.sapphire.hawe.designsystem.components.HButtonKind
import com.sapphire.hawe.designsystem.components.HNavBar
import com.sapphire.hawe.designsystem.components.HNavLeading
import com.sapphire.hawe.designsystem.components.HToastHost
import com.sapphire.hawe.designsystem.components.openInCustomTab
import com.sapphire.hawe.designsystem.components.rememberHToastState
import com.sapphire.hawe.designsystem.layout.ctaBottomPadding
import com.sapphire.hawe.designsystem.tokens.HColors
import com.sapphire.hawe.designsystem.tokens.HLayout
import com.sapphire.hawe.designsystem.tokens.HRadius
import com.sapphire.hawe.designsystem.tokens.HType

/** 등급 색(서버 배지 이미지 `BadgeMetadataService` 와 같은 색). 임시 UI: Figma 확정 시 교체. */
fun tierColor(tier: BadgeTier): Color = when (tier) {
    BadgeTier.COMMON -> Color(0xFF64748B)
    BadgeTier.RARE -> Color(0xFF2563EB)
    BadgeTier.EPIC -> Color(0xFF9333EA)
}

/** 배지 동그라미. 받은 업적은 등급 색, 못 받은 업적은 회색 + 자물쇠. */
@Composable
fun BadgeMedal(tier: BadgeTier, earned: Boolean, size: Dp) {
    val color = if (earned) tierColor(tier) else HColors.textDisabled
    Box(Modifier.size(size).background(if (earned) color.copy(alpha = 0.12f) else HColors.surface, CircleShape)
        .border(2.dp, color, CircleShape), contentAlignment = Alignment.Center) {
        HIconView(if (earned) HIcon.BADGE_TEMP else HIcon.LOCK, size = size * 0.5f, color = color)
    }
}

/**
 * 업적 화면(TODO_4/A1). 받은 업적과 받을 업적을 진행도와 함께 보여 주고, 눌러서 상세·대표 배지 설정을 해요.
 * 지갑·코인·주소는 보이지 않아요. [focusCode] 가 있으면(알림에서 들어옴) 불러온 뒤 그 업적 상세를 바로 열어요.
 * 임시 UI: Figma 확정 시 교체.
 */
@Composable
fun AchievementsScreen(repository: BadgeRepository, focusCode: String? = null, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val toast = rememberHToastState()
    val controller = remember(repository, scope) {
        AchievementsController(scope, repository::achievements, repository::setFeatured, onMessage = toast::show)
    }
    var selectedCode by remember { mutableStateOf<String?>(null) }
    var focusHandled by remember { mutableStateOf(false) }
    LaunchedEffect(controller) { controller.refresh() }
    val state = controller.state
    LaunchedEffect(state, focusCode) {
        if (!focusHandled && focusCode != null && state is AchievementsState.Loaded) {
            focusHandled = true
            if (state.items.any { it.code == focusCode }) selectedCode = focusCode
        }
    }

    Box(Modifier.fillMaxSize().background(HColors.bg)) {
        Column(Modifier.fillMaxSize().padding(horizontal = HLayout.screenPaddingCompact)) {
            HNavBar("업적", leading = HNavLeading.BACK, onLeading = onBack)
            when (state) {
                AchievementsState.Loading -> Box(Modifier.fillMaxWidth().padding(top = 64.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(28.dp), color = HColors.accent, strokeWidth = 3.dp)
                }
                is AchievementsState.Failed -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (state.offline) "네트워크 연결을 확인해 주세요" else "업적을 불러오지 못했어요",
                        style = HType.sectionTitle, color = HColors.ink)
                    Spacer(Modifier.height(16.dp))
                    HButton("다시 시도", height = 48.dp, onClick = controller::refresh)
                }
                is AchievementsState.Loaded -> if (state.items.isEmpty()) Message("아직 준비된 업적이 없어요")
                    else AchievementGrid(state) { selectedCode = it.code }
            }
        }
        HToastHost(toast)
    }

    val selected = (state as? AchievementsState.Loaded)?.items?.firstOrNull { it.code == selectedCode }
    if (selected != null) AchievementSheet(selected, saving = controller.saving,
        onToggleFeatured = { controller.toggleFeatured(selected.code) },
        onDismiss = { selectedCode = null })
}

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxWidth().padding(top = 64.dp), contentAlignment = Alignment.Center) {
        Text(text, style = HType.plex(15, FontWeight.SemiBold), color = HColors.ink, textAlign = TextAlign.Center)
    }
}

@Composable
private fun AchievementGrid(state: AchievementsState.Loaded, onOpen: (Achievement) -> Unit) {
    LazyVerticalGrid(GridCells.Fixed(3), Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = ctaBottomPadding(24.dp)),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${state.earnedCount} / ${state.items.size}개 획득", style = HType.plex(17, FontWeight.Bold), color = HColors.ink)
                Text(if (state.earnedCount == 0) "미션을 제출하면 첫 업적을 받아요" else FEATURED_AUTO_NOTE,
                    style = HType.caption13, color = HColors.textSecondary)
            }
        }
        items(state.items, key = { it.code }) { achievement -> AchievementCell(achievement) { onOpen(achievement) } }
    }
}

@Composable
private fun AchievementCell(achievement: Achievement, onClick: () -> Unit) {
    val description = achievementDescription(achievement)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(HRadius.card)).background(HColors.surface)
        .clickable(onClick = onClick).clearAndSetSemantics { contentDescription = description; role = Role.Button }
        .padding(horizontal = 8.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        BadgeMedal(achievement.tier, achievement.earned, 52.dp)
        Text(achievement.name, style = HType.plex(13, FontWeight.SemiBold),
            color = if (achievement.earned) HColors.ink else HColors.textSecondary,
            maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        when {
            achievement.featured -> Text("대표", Modifier.background(HColors.accentSubtle, CircleShape)
                .padding(horizontal = 8.dp, vertical = 2.dp), style = HType.caption12, color = HColors.accentPressed)
            !achievement.earned -> ProgressBar(achievement)
            else -> Text(achievement.tier.label, style = HType.caption12, color = tierColor(achievement.tier))
        }
    }
}

@Composable
private fun ProgressBar(achievement: Achievement) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.width(64.dp).height(4.dp).background(HColors.line, CircleShape)) {
            Box(Modifier.fillMaxWidth(progressFraction(achievement)).fillMaxHeight().background(HColors.accent, CircleShape))
        }
        Text(progressText(achievement), style = HType.caption12, color = HColors.textTertiary)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AchievementSheet(achievement: Achievement, saving: Boolean, onToggleFeatured: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = HColors.bg) {
        Column(Modifier.fillMaxWidth().padding(horizontal = HLayout.screenPaddingCompact).padding(bottom = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            BadgeMedal(achievement.tier, achievement.earned, 88.dp)
            Text(achievement.name, style = HType.plex(20, FontWeight.Bold), color = HColors.ink,
                maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(achievement.tier.label + " 등급", style = HType.caption13, color = tierColor(achievement.tier))
            Text(achievement.description, style = HType.body15, color = HColors.textBody, textAlign = TextAlign.Center)
            if (!achievement.earned) {
                ProgressBar(achievement)
                Text("아직 받지 않은 업적이에요", style = HType.caption13, color = HColors.textSecondary)
                return@Column
            }
            achievement.earnedAt?.let { Text(earnedDateText(it), style = HType.caption13, color = HColors.textSecondary) }
            achievement.status?.let { Text(badgeStatusText(it), style = HType.caption13, color = HColors.textSecondary) }
            explorerLink(achievement)?.let { url ->
                HButton("블록체인에서 확인", Modifier.fillMaxWidth(), kind = HButtonKind.SECONDARY, height = 48.dp) {
                    openInCustomTab(context, url)
                }
            }
            Spacer(Modifier.height(4.dp))
            HButton(if (achievement.featured) "대표 해제" else "대표 배지로 설정", Modifier.fillMaxWidth(),
                kind = if (achievement.featured) HButtonKind.GRAY else HButtonKind.PRIMARY, height = 48.dp,
                enabled = !saving, onClick = onToggleFeatured)
            Text(if (achievement.featured) FEATURED_AUTO_NOTE else FEATURED_PUBLIC_NOTE,
                style = HType.caption12, color = HColors.textTertiary, textAlign = TextAlign.Center)
        }
    }
}
