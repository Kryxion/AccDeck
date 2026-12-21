package io.github.kryxion.accdeck.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kryxion.accdeck.R
import io.github.kryxion.accdeck.ui.theme.LocalAccDeckColors
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.min

/**
 * 底部悬浮 4 栏胶囊导航（严格落地阶段 3A 拍板动效：甲 · 液滴飞移）。
 * - 彩色水滴从旧图标 SVG 中心抛物线飞向新图标 SVG 中心（340ms）
 * - 约 175ms 落地时目标图标内部液面弹性满填（100%）
 * - 配置页有未保存草稿时在配置图标右上角显示微小柔和提示点
 */
@Composable
fun FloatingCapsuleNavBar(
    activeTab: AccDeckNavTab,
    hasUnsavedConfig: Boolean,
    onSelectTab: (AccDeckNavTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    val density = LocalDensity.current

    fun tabColor(tab: AccDeckNavTab): Color = when (tab) {
        AccDeckNavTab.HOME -> colors.tabHome
        AccDeckNavTab.CONFIG -> colors.tabConfig
        AccDeckNavTab.LOGS -> colors.tabLogs
        AccDeckNavTab.SETTINGS -> colors.tabSettings
    }

    var previousTab by remember { mutableStateOf(activeTab) }
    var filledTab by remember { mutableStateOf(activeTab) }
    val dropletProgress = remember { Animatable(1f) }
    var flyingFrom by remember { mutableStateOf<AccDeckNavTab?>(null) }
    var flyingTo by remember { mutableStateOf<AccDeckNavTab?>(null) }

    val iconCenters = remember { mutableStateMapOf<AccDeckNavTab, Offset>() }
    var capsuleTopLeft by remember { mutableStateOf(Offset.Zero) }

    LaunchedEffect(activeTab) {
        if (activeTab != previousTab) {
            flyingFrom = previousTab
            flyingTo = activeTab
            filledTab = activeTab
            // 同步启动抛物线飞行，约 175ms 落地前后触发目标图标液面满填
            dropletProgress.snapTo(0f)
            previousTab = activeTab
            dropletProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 340, easing = FastOutSlowInEasing),
            )
            flyingFrom = null
            flyingTo = null
        } else {
            filledTab = activeTab
        }
    }

    // 延迟 160ms 触发目标图标液面满填，与原型的 175ms 落地衔接一致
    var delayedActiveTab by remember { mutableStateOf(activeTab) }
    LaunchedEffect(activeTab) {
        if (delayedActiveTab != activeTab) {
            delay(150L)
            delayedActiveTab = activeTab
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
                .shadow(
                    elevation = 16.dp,
                    shape = RoundedCornerShape(999.dp),
                    ambientColor = colors.shadowSoft,
                    spotColor = colors.shadowSoft,
                )
                .clip(RoundedCornerShape(999.dp))
                .background(colors.bgCapsule)
                .border(1.5.dp, Color.White.copy(alpha = 0.72f), RoundedCornerShape(999.dp))
                .onGloballyPositioned { coords ->
                    capsuleTopLeft = coords.positionInParent()
                },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                val tabs = listOf(
                    AccDeckNavTab.HOME to stringResource(R.string.nav_home),
                    AccDeckNavTab.CONFIG to stringResource(R.string.nav_config),
                    AccDeckNavTab.LOGS to stringResource(R.string.nav_logs),
                    AccDeckNavTab.SETTINGS to stringResource(R.string.nav_settings),
                )

                tabs.forEach { (tab, label) ->
                    val isSelected = tab == activeTab
                    val isFilled = tab == delayedActiveTab && isSelected

                    val fillProgress by animateFloatAsState(
                        targetValue = if (isFilled) 1f else 0f,
                        animationSpec = spring(
                            dampingRatio = 0.62f,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                        label = "tabFill_${tab.name}",
                    )
                    val strokeColor by animateColorAsState(
                        targetValue = if (isSelected) colors.iconActiveStroke else colors.iconInactive,
                        animationSpec = tween(240),
                        label = "tabStroke_${tab.name}",
                    )
                    val labelColor by animateColorAsState(
                        targetValue = if (isSelected) colors.textPrimary else colors.textMuted,
                        animationSpec = tween(220),
                        label = "tabLabel_${tab.name}",
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onSelectTab(tab) },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .onGloballyPositioned { coords ->
                                    // 记录相对于胶囊容器内部的图标中心坐标
                                    val pos = coords.positionInParent()
                                    val parentPos = coords.parentCoordinates?.positionInParent() ?: Offset.Zero
                                    val grandParentPos = coords.parentCoordinates?.parentCoordinates?.positionInParent()
                                        ?: Offset.Zero
                                    val centerX = grandParentPos.x + parentPos.x + pos.x + coords.size.width / 2f
                                    val centerY = grandParentPos.y + parentPos.y + pos.y + coords.size.height / 2f
                                    iconCenters[tab] = Offset(centerX, centerY)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            NavTabHandDrawnIcon(
                                tab = tab,
                                fillProgress = fillProgress,
                                strokeColor = strokeColor,
                                fillColor = tabColor(tab),
                                gearCenterCutColor = colors.bgCapsuleSolid,
                            )

                            if (tab == AccDeckNavTab.CONFIG && hasUnsavedConfig && !isSelected) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 2.dp, y = (-1).dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(colors.accentStroke),
                                )
                            }
                        }

                        Text(
                            text = label,
                            color = labelColor,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }

            // 抛物线飞移的彩色液滴层
            val from = flyingFrom
            val to = flyingTo
            val p = dropletProgress.value
            if (from != null && to != null && p < 0.999f) {
                val c1 = iconCenters[from]
                val c2 = iconCenters[to]
                if (c1 != null && c2 != null) {
                    val startColor = tabColor(from)
                    val endColor = tabColor(to)
                    val dropRadiusPx = with(density) { 7.dp.toPx() }
                    val maxLiftPx = with(density) { 22.dp.toPx() }
                    val baseLiftPx = with(density) { 10.dp.toPx() }

                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val arcLift = min(maxLiftPx, baseLiftPx + abs(c2.x - c1.x) * 0.07f)
                        val curX = c1.x + (c2.x - c1.x) * p
                        // 二次抛物线顶点在 p = 0.5
                        val arcFactor = 4f * p * (1f - p)
                        val curY = c1.y + (c2.y - c1.y) * p - arcLift * arcFactor

                        val sx = when {
                            p < 0.5f -> 0.55f + (1.36f - 0.55f) * (p / 0.5f)
                            p < 0.86f -> 1.36f - (1.36f - 0.95f) * ((p - 0.5f) / 0.36f)
                            else -> 0.95f - (0.95f - 0.32f) * ((p - 0.86f) / 0.14f)
                        }
                        val sy = when {
                            p < 0.5f -> 0.55f + (0.72f - 0.55f) * (p / 0.5f)
                            p < 0.86f -> 0.72f + (1.12f - 0.72f) * ((p - 0.5f) / 0.36f)
                            else -> 1.12f - (1.12f - 0.32f) * ((p - 0.86f) / 0.14f)
                        }
                        val alpha = if (p > 0.86f) ((1f - p) / 0.14f).coerceIn(0f, 1f) else 0.96f
                        val dropColor = lerp(startColor, endColor, ((p - 0.3f) / 0.35f).coerceIn(0f, 1f))

                        scale(scaleX = sx, scaleY = sy, pivot = Offset(curX, curY)) {
                            drawCircle(
                                color = dropColor.copy(alpha = alpha),
                                radius = dropRadiusPx,
                                center = Offset(curX, curY),
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = alpha * 0.45f),
                                radius = dropRadiusPx * 0.34f,
                                center = Offset(curX - dropRadiusPx * 0.25f, curY - dropRadiusPx * 0.25f),
                            )
                        }
                    }
                }
            }
        }
    }
}
