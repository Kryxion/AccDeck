package io.github.kryxion.accdeck.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kryxion.accdeck.R
import io.github.kryxion.accdeck.ui.AccDeckUiState
import io.github.kryxion.accdeck.ui.ChargeOncePolicy
import io.github.kryxion.accdeck.ui.HomeVisualState
import io.github.kryxion.accdeck.ui.components.DropletSwitch
import io.github.kryxion.accdeck.ui.components.QuickOnceBatteryIcon
import io.github.kryxion.accdeck.ui.components.SoftHairline
import io.github.kryxion.accdeck.ui.components.SoftPillButton
import io.github.kryxion.accdeck.ui.components.SoftPillStyle
import io.github.kryxion.accdeck.ui.components.SoftRangeSlider
import io.github.kryxion.accdeck.ui.components.StatusBadgeIcon
import io.github.kryxion.accdeck.ui.components.StatusBadgeIconType
import io.github.kryxion.accdeck.ui.components.TelemetryCurrentIcon
import io.github.kryxion.accdeck.ui.components.TelemetryTempIcon
import io.github.kryxion.accdeck.ui.components.TelemetryVoltageIcon
import io.github.kryxion.accdeck.ui.theme.AccDeckMonoStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckRoundedStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckStatusColors
import io.github.kryxion.accdeck.ui.theme.LocalAccDeckColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: AccDeckUiState,
    onToggleDaemon: (Boolean) -> Unit,
    onDaemonLongPressHint: () -> Unit,
    onActivateChargeOnce: (Int) -> Unit,
    onCancelChargeOnce: () -> Unit,
    onSetSlotVisibility: (Boolean?, Boolean?) -> Unit,
    onResetLayout: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    var showCustomOnceSheet by remember { mutableStateOf(false) }
    var showStatusEvidenceSheet by remember { mutableStateOf(false) }
    var customOnceTarget by remember { mutableIntStateOf(85) }

    val showTelemetry = state.preferences.showHomeTelemetryRow
    val showQuickOnce = state.preferences.showHomeQuickOnce

    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        // 整理模式横幅
        AnimatedVisibility(visible = state.organizingHome, enter = fadeIn(), exit = fadeOut()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.bgSurface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.home_organize_title),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.home_organize_note),
                        fontSize = 11.sp,
                        color = colors.textSecondary,
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                SoftPillButton(
                    onClick = onResetLayout,
                    style = SoftPillStyle.SURFACE,
                    small = true,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.home_organize_show_all),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                }
            }
        }

        // 头部：定宽居中两列防抖（左 150dp 液面容器+30s流式外环 / 右 176dp 三行中轴居中）
        HomeHeroSection(
            state = state,
            onToggleDaemon = onToggleDaemon,
            onDaemonLongPressHint = onDaemonLongPressHint,
            onBadgeClick = { showStatusEvidenceSheet = true },
        )

        if (!state.organizingHome) {
            SoftHairline()
        }

        // 模块 1：实时数据行（电流 / 电压 / 温度）
        if (state.organizingHome || showTelemetry) {
            OrganizableSlot(
                organizing = state.organizingHome,
                visible = showTelemetry,
                slotName = stringResource(R.string.home_slot_telemetry),
                onToggleVisible = { onSetSlotVisibility(!showTelemetry, null) },
            ) {
                TelemetryStrip(state = state, compact = state.organizingHome)
            }
        }

        if (!state.organizingHome && showTelemetry) {
            SoftHairline()
        }

        // 模块 2：单次充至浅色圆角块
        if (state.organizingHome || showQuickOnce) {
            OrganizableSlot(
                organizing = state.organizingHome,
                visible = showQuickOnce,
                slotName = stringResource(R.string.home_slot_quick_once),
                onToggleVisible = { onSetSlotVisibility(null, !showQuickOnce) },
            ) {
                QuickOnceBlock(
                    onceTarget = state.onceTargetPercent,
                    busy = state.chargeOnceBusy,
                    pendingTarget = state.chargeOncePendingTarget,
                    daemonBusy = state.daemonBusy,
                    compact = state.organizingHome,
                    onSelectPreset = onActivateChargeOnce,
                    onOpenCustom = {
                        if (state.chargeOnceBusy || state.daemonBusy) return@QuickOnceBlock
                        customOnceTarget = state.onceTargetPercent ?: ChargeOncePolicy.suggestedInitialTarget(
                            currentBatteryPercent = state.telemetry.capacityPercent,
                            pauseCapacity = state.savedDraft.pc,
                        )
                        showCustomOnceSheet = true
                    },
                    onCancelOnce = onCancelChargeOnce,
                )
            }
        }
    }

    if (showCustomOnceSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val floorPercent = ChargeOncePolicy.effectiveFloorPercent(
            currentBatteryPercent = state.telemetry.capacityPercent,
            pauseCapacity = state.savedDraft.pc,
        )
        val customTargetActionable = ChargeOncePolicy.isCustomTargetActionable(
            targetPercent = customOnceTarget,
            currentBatteryPercent = state.telemetry.capacityPercent,
            pauseCapacity = state.savedDraft.pc,
        )
        ModalBottomSheet(
            onDismissRequest = { showCustomOnceSheet = false },
            sheetState = sheetState,
            containerColor = colors.bgCanvas,
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 22.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = stringResource(R.string.home_custom_once_title),
                        style = AccDeckRoundedStyle.copy(fontSize = 17.sp),
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "$customOnceTarget%",
                        style = AccDeckMonoStyle.copy(fontSize = 20.sp, fontWeight = FontWeight.Bold),
                        color = if (customTargetActionable) colors.accentStroke else colors.textMuted,
                    )
                }

                Text(
                    text = stringResource(R.string.home_custom_once_desc),
                    fontSize = 12.5.sp,
                    color = colors.textSecondary,
                )

                SoftRangeSlider(
                    value = customOnceTarget,
                    trackMin = ChargeOncePolicy.CUSTOM_MIN_PERCENT,
                    trackMax = ChargeOncePolicy.CUSTOM_MAX_PERCENT,
                    dragMin = ChargeOncePolicy.CUSTOM_MIN_PERCENT,
                    dragMax = ChargeOncePolicy.CUSTOM_MAX_PERCENT,
                    step = 1,
                    trackBackgroundColor = colors.bgSurface,
                    onValueChange = { customOnceTarget = it },
                )

                if (!customTargetActionable) {
                    Text(
                        text = stringResource(R.string.home_custom_once_ineligible_fmt, floorPercent),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AccDeckStatusColors.Settling.fg,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SoftPillButton(
                        onClick = { showCustomOnceSheet = false },
                        style = SoftPillStyle.SURFACE,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            text = stringResource(R.string.action_not_now),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                        )
                    }
                    SoftPillButton(
                        onClick = {
                            showCustomOnceSheet = false
                            onActivateChargeOnce(customOnceTarget)
                        },
                        style = SoftPillStyle.PRIMARY,
                        enabled = customTargetActionable && !state.chargeOnceBusy && !state.daemonBusy,
                        modifier = Modifier.weight(1.4f),
                    ) {
                        Text(
                            text = stringResource(R.string.home_custom_once_apply),
                            style = AccDeckRoundedStyle.copy(fontSize = 13.sp),
                            color = colors.onAccent,
                        )
                    }
                }
            }
        }
    }

    if (showStatusEvidenceSheet) {
        StatusEvidenceBottomSheet(
            state = state,
            onDismiss = { showStatusEvidenceSheet = false },
        )
    }
}

@Composable
private fun OrganizableSlot(
    organizing: Boolean,
    visible: Boolean,
    slotName: String,
    onToggleVisible: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    if (!organizing) {
        content()
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .alpha(if (visible) 1f else 0.56f)
            .clip(RoundedCornerShape(22.dp))
            .background(Color.White.copy(alpha = 0.28f))
            .border(1.5.dp, colors.divider, RoundedCornerShape(22.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = if (visible) 8.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = slotName,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textSecondary,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (visible) colors.bgSurfaceSoft else Color(0x0F000000))
                    .clickable(onClick = onToggleVisible)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                Text(
                    text = stringResource(if (visible) R.string.home_slot_visible else R.string.home_slot_hidden),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (visible) colors.textPrimary else colors.textMuted,
                )
            }
        }
        if (visible) {
            content()
        }
    }
}

@Composable
private fun HomeHeroSection(
    state: AccDeckUiState,
    onToggleDaemon: (Boolean) -> Unit,
    onDaemonLongPressHint: () -> Unit,
    onBadgeClick: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    val visual = state.homeVisualState
    val isWarningAnomaly = visual == HomeVisualState.ANOMALY_BYPASS
    val palette = when (visual) {
        HomeVisualState.IDLE -> AccDeckStatusColors.Idle
        HomeVisualState.SETTLING -> AccDeckStatusColors.Settling
        HomeVisualState.CHARGING -> AccDeckStatusColors.Charging
        HomeVisualState.DISCHARGING -> AccDeckStatusColors.Discharging
        HomeVisualState.ANOMALY_BYPASS -> AccDeckStatusColors.Anomaly
        HomeVisualState.ACCD_STOPPED -> AccDeckStatusColors.Stopped
    }

    val soc = state.telemetry.capacityPercent ?: state.savedDraft.pc
    val eval = state.idleEvaluation
    val windowSec = eval?.windowDurationSeconds ?: state.preferences.idleWindowSeconds
    val baseElapsedSec = (eval?.elapsedSettlingSeconds ?: 0).coerceIn(0, windowSec)

    // 右侧胶囊保持 1 秒平滑递进显示（底层仍保持 2s 省电轮询），避免 2s 跳变感且不倒退、不抢跑
    var displayElapsedSec by remember { mutableIntStateOf(0) }
    LaunchedEffect(visual, baseElapsedSec) {
        if (visual != HomeVisualState.SETTLING) {
            displayElapsedSec = 0
        } else if (baseElapsedSec == 0 || baseElapsedSec > displayElapsedSec || baseElapsedSec < displayElapsedSec - 1) {
            displayElapsedSec = baseElapsedSec
        }
    }
    LaunchedEffect(visual, windowSec) {
        if (visual != HomeVisualState.SETTLING) return@LaunchedEffect
        val maxTick = (windowSec - 1).coerceAtLeast(0)
        while (true) {
            delay(1_000L)
            if (displayElapsedSec < maxTick) {
                displayElapsedSec += 1
            }
        }
    }
    val elapsedSec = if (visual == HomeVisualState.SETTLING) displayElapsedSec else baseElapsedSec

    // 外围进度环：流式连续匀速增长至 0.985 悬停等待后端收敛，读值严格限制在 Canvas 绘制阶段
    val smoothRingProgress = remember { Animatable(0f) }
    var ringAnchorNonce by remember { mutableIntStateOf(0) }
    LaunchedEffect(visual, baseElapsedSec, windowSec) {
        if (visual == HomeVisualState.SETTLING) {
            val baseFrac = (baseElapsedSec.toFloat() / windowSec.coerceAtLeast(1).toFloat()).coerceIn(0f, 0.985f)
            val currentVal = smoothRingProgress.value
            val isResetToZero = baseElapsedSec == 0 && currentVal > 0.08f
            val isLargeDrift = abs(baseFrac - currentVal) > (3.5f / windowSec.coerceAtLeast(1).toFloat())
            if (isResetToZero || isLargeDrift) {
                ringAnchorNonce += 1
            }
        }
    }
    LaunchedEffect(visual, windowSec, state.showBypassCompletionRing, ringAnchorNonce) {
        when {
            visual == HomeVisualState.SETTLING -> {
                val ceiling = 0.985f
                val startFrac = (baseElapsedSec.toFloat() / windowSec.coerceAtLeast(1).toFloat()).coerceIn(0f, ceiling)
                smoothRingProgress.snapTo(startFrac)
                val remainingMs = (((ceiling - startFrac) * windowSec.coerceAtLeast(1) * 1000f).roundToInt())
                    .coerceAtLeast(300)
                smoothRingProgress.animateTo(
                    targetValue = ceiling,
                    animationSpec = tween(durationMillis = remainingMs, easing = LinearEasing),
                )
            }
            visual == HomeVisualState.IDLE && state.showBypassCompletionRing -> {
                smoothRingProgress.animateTo(1f, tween(durationMillis = 180, easing = LinearEasing))
            }
            isWarningAnomaly -> {
                smoothRingProgress.snapTo(1f)
            }
            else -> {
                smoothRingProgress.snapTo(0f)
            }
        }
    }

    val ringVisible = visual == HomeVisualState.SETTLING ||
        isWarningAnomaly ||
        (visual == HomeVisualState.IDLE && state.showBypassCompletionRing)
    val ringShowTrack = visual == HomeVisualState.SETTLING
    val ringColor = when {
        isWarningAnomaly -> AccDeckStatusColors.Anomaly.liqBottom
        visual == HomeVisualState.IDLE -> AccDeckStatusColors.Idle.liqBottom
        else -> AccDeckStatusColors.Settling.liqBottom
    }

    val badgeIcon = when (visual) {
        HomeVisualState.IDLE -> StatusBadgeIconType.IDLE
        HomeVisualState.SETTLING -> StatusBadgeIconType.SETTLING
        HomeVisualState.CHARGING -> StatusBadgeIconType.CHARGING
        HomeVisualState.DISCHARGING -> StatusBadgeIconType.DISCHARGING
        HomeVisualState.ACCD_STOPPED -> StatusBadgeIconType.STOPPED
        HomeVisualState.ANOMALY_BYPASS -> StatusBadgeIconType.ANOMALY
    }

    val badgeText = when (visual) {
        HomeVisualState.IDLE -> stringResource(R.string.state_idle)
        HomeVisualState.SETTLING -> {
            val elapStr = elapsedSec.toString().padStart(2, '0')
            stringResource(R.string.state_settling_fmt, elapStr, windowSec)
        }
        HomeVisualState.CHARGING -> {
            val once = state.onceTargetPercent
            if (once != null) stringResource(R.string.state_charging_once_fmt, once)
            else stringResource(R.string.state_charging)
        }
        HomeVisualState.DISCHARGING -> stringResource(R.string.state_discharging)
        HomeVisualState.ANOMALY_BYPASS -> stringResource(R.string.state_anomaly_bypass)
        HomeVisualState.ACCD_STOPPED -> stringResource(R.string.state_anomaly_accd)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
    ) {
        // 左列固定 150dp：液面电量容器 + 30s 流式连续外环
        BatteryLiquidVesselWithRing(
            socPercent = soc,
            pcThreshold = state.savedDraft.pc,
            rcThreshold = state.savedDraft.rc,
            visualState = visual,
            liqTop = palette.liqTop,
            liqBottom = palette.liqBottom,
            ringVisible = ringVisible,
            ringShowTrack = ringShowTrack,
            ringProgressProvider = { smoothRingProgress.value },
            ringColor = ringColor,
        )

        // 右列固定 176dp、高 136dp 中轴垂直居中三行
        Column(
            modifier = Modifier
                .width(176.dp)
                .height(136.dp)
                .padding(vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // 1. 自适应宽度状态胶囊（轻点可查看真实判定依据；accd 切换中立即切过渡态反馈）
            val badgeBgTarget = if (state.daemonBusy) AccDeckStatusColors.Settling.bg else palette.bg
            val badgeFgTarget = if (state.daemonBusy) AccDeckStatusColors.Settling.fg else palette.fg
            val effectiveBadgeText = if (state.daemonBusy) {
                stringResource(
                    if (state.daemonPendingTarget == true) R.string.state_accd_starting else R.string.state_accd_stopping,
                )
            } else {
                badgeText
            }
            val animatedBadgeBg by animateColorAsState(badgeBgTarget, tween(220), label = "badgeBg")
            val animatedBadgeFg by animateColorAsState(badgeFgTarget, tween(220), label = "badgeFg")
            Row(
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(animatedBadgeBg)
                    .then(
                        if (isWarningAnomaly && !state.daemonBusy) {
                            Modifier.border(
                                1.dp,
                                AccDeckStatusColors.Anomaly.fg.copy(alpha = 0.24f),
                                RoundedCornerShape(999.dp),
                            )
                        } else {
                            Modifier
                        },
                    )
                    .clickable(enabled = !state.daemonBusy, onClick = onBadgeClick)
                    .padding(horizontal = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (state.daemonBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(13.dp),
                        strokeWidth = 2.dp,
                        color = animatedBadgeFg,
                    )
                } else {
                    StatusBadgeIcon(type = badgeIcon, tint = animatedBadgeFg)
                }
                Text(
                    text = effectiveBadgeText,
                    style = AccDeckRoundedStyle.copy(fontSize = 12.5.sp),
                    color = animatedBadgeFg,
                    maxLines = 1,
                )
            }

            // 2. 64×36dp 水滴滑块 accd 开关（点击 0ms 即时响应切换中态）
            DropletSwitch(
                checked = state.daemonRunning,
                busy = state.daemonBusy,
                pendingTarget = state.daemonPendingTarget,
                onCheckedChange = onToggleDaemon,
                onLongPressHint = onDaemonLongPressHint,
            )

            // 3. 策略轻提示：停充 60% · 恢复 50%
            val policyStr = buildAnnotatedString {
                append(stringResource(R.string.home_policy_pause_prefix))
                append(" ")
                withStyle(
                    SpanStyle(
                        fontFamily = AccDeckMonoStyle.fontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    ),
                ) {
                    append("${state.savedDraft.pc}%")
                }
                append(" · ")
                append(stringResource(R.string.home_policy_resume_prefix))
                append(" ")
                withStyle(
                    SpanStyle(
                        fontFamily = AccDeckMonoStyle.fontFamily,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    ),
                ) {
                    append("${state.savedDraft.rc}%")
                }
            }
            Text(
                text = policyStr,
                fontSize = 12.sp,
                color = colors.textSecondary,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BatteryLiquidVesselWithRing(
    socPercent: Int,
    pcThreshold: Int,
    rcThreshold: Int,
    visualState: HomeVisualState,
    liqTop: Color,
    liqBottom: Color,
    ringVisible: Boolean,
    ringShowTrack: Boolean,
    ringProgressProvider: () -> Float,
    ringColor: Color,
) {
    val colors = LocalAccDeckColors.current
    val isWarningAnomaly = visualState == HomeVisualState.ANOMALY_BYPASS
    val isIdleFlat = visualState == HomeVisualState.IDLE || visualState == HomeVisualState.ACCD_STOPPED
    val isCharging = visualState == HomeVisualState.CHARGING

    val animatedSoc by animateFloatAsState(
        targetValue = socPercent.coerceIn(0, 100).toFloat(),
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessLow),
        label = "socLevel",
    )
    val animatedRingAlpha by animateFloatAsState(
        targetValue = if (ringVisible) 1f else 0f,
        animationSpec = tween(550),
        label = "ringAlpha",
    )
    val animatedLiqTop by animateColorAsState(liqTop, tween(360), label = "liqTop")
    val animatedLiqBot by animateColorAsState(liqBottom, tween(360), label = "liqBot")
    val animatedRingColor by animateColorAsState(ringColor, tween(350), label = "ringColor")

    val infiniteTransition = rememberInfiniteTransition(label = "liquidWave")
    val wavePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (Math.PI * 2.0).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "wavePhase",
    )
    val bubblePhase by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "bubblePhase",
    )

    Box(
        modifier = Modifier.size(150.dp),
        contentAlignment = Alignment.Center,
    ) {
        // 同心外圈 150×150dp 30s 稳态进度环（从顶中点顺时针）
        if (animatedRingAlpha > 0.01f) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val inset = 4.dp.toPx()
                val corner = 39.dp.toPx()
                val strokeW = 3.5.dp.toPx()
                val w = size.width - inset * 2f
                val h = size.height - inset * 2f
                val left = inset
                val top = inset
                val right = left + w
                val bottom = top + h
                val cx = size.width / 2f

                val ringPath = Path().apply {
                    moveTo(cx, top)
                    lineTo(right - corner, top)
                    quadraticTo(right, top, right, top + corner)
                    lineTo(right, bottom - corner)
                    quadraticTo(right, bottom, right - corner, bottom)
                    lineTo(left + corner, bottom)
                    quadraticTo(left, bottom, left, bottom - corner)
                    lineTo(left, top + corner)
                    quadraticTo(left, top, left + corner, top)
                    close()
                }

                if (ringShowTrack) {
                    drawPath(
                        path = ringPath,
                        color = Color(0x38E8B37A).copy(alpha = 0.22f * animatedRingAlpha),
                        style = Stroke(width = strokeW, cap = StrokeCap.Round),
                    )
                }

                val currentProg = ringProgressProvider().coerceIn(0f, 1f)
                val measure = PathMeasure()
                measure.setPath(ringPath, false)
                val segPath = Path()
                measure.getSegment(0f, measure.length * currentProg, segPath, true)
                drawPath(
                    path = segPath,
                    color = animatedRingColor.copy(alpha = animatedRingAlpha),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round),
                )
            }
        }

        // 136×136dp 圆角正方形液面容器（仅真正旁路失效时使用珊瑚红警示框）
        val vesselBg = if (isWarningAnomaly) Color(0xFFFFF5F2) else colors.bgSurfaceSoft
        val vesselBorder = if (isWarningAnomaly) Color(0x61FF9682) else colors.bgSurface

        Box(
            modifier = Modifier
                .size(136.dp)
                .shadow(
                    elevation = 14.dp,
                    shape = RoundedCornerShape(34.dp),
                    ambientColor = if (isWarningAnomaly) Color(0x24D96C57) else colors.shadowSoft,
                    spotColor = if (isWarningAnomaly) Color(0x24D96C57) else colors.shadowSoft,
                )
                .clip(RoundedCornerShape(34.dp))
                .background(vesselBg)
                .border(2.dp, vesselBorder, RoundedCornerShape(34.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val inset = 2.dp.toPx()
                val clipRadius = 32.dp.toPx()
                val innerPath = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = inset,
                            top = inset,
                            right = size.width - inset,
                            bottom = size.height - inset,
                            cornerRadius = CornerRadius(clipRadius, clipRadius),
                        ),
                    )
                }

                val liquidTopY = size.height - inset - (animatedSoc / 100f) * (size.height - inset * 2f)

                clipPath(innerPath) {
                    if (isIdleFlat) {
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(animatedLiqTop, animatedLiqBot),
                                startY = liquidTopY,
                                endY = size.height,
                            ),
                            topLeft = Offset(0f, liquidTopY),
                            size = Size(size.width, (size.height - liquidTopY).coerceAtLeast(0f)),
                        )
                        if (visualState == HomeVisualState.IDLE) {
                            drawLine(
                                color = Color.White.copy(alpha = 0.72f),
                                start = Offset(8.dp.toPx(), liquidTopY + 0.8.dp.toPx()),
                                end = Offset(size.width - 8.dp.toPx(), liquidTopY + 0.8.dp.toPx()),
                                strokeWidth = 2.dp.toPx(),
                                cap = StrokeCap.Round,
                            )
                        }
                    } else {
                        val amp = 4.dp.toPx()
                        val backWave = Path().apply {
                            moveTo(0f, liquidTopY)
                            var x = 0f
                            while (x <= size.width + 6f) {
                                val rad = (x / size.width) * (Math.PI * 2.0).toFloat() - wavePhase * 0.85f
                                val y = liquidTopY + 1.5.dp.toPx() + sin(rad) * amp
                                lineTo(x, y)
                                x += 6f
                            }
                            lineTo(size.width, size.height)
                            lineTo(0f, size.height)
                            close()
                        }
                        drawPath(backWave, color = animatedLiqTop.copy(alpha = 0.58f))

                        val frontWave = Path().apply {
                            moveTo(0f, liquidTopY)
                            var x = 0f
                            while (x <= size.width + 6f) {
                                val rad = (x / size.width) * (Math.PI * 2.0).toFloat() + wavePhase
                                val y = liquidTopY + sin(rad) * amp
                                lineTo(x, y)
                                x += 6f
                            }
                            lineTo(size.width, size.height)
                            lineTo(0f, size.height)
                            close()
                        }
                        drawPath(
                            frontWave,
                            brush = Brush.verticalGradient(
                                colors = listOf(animatedLiqTop, animatedLiqBot),
                                startY = liquidTopY,
                                endY = size.height,
                            ),
                        )

                        // 充电态上升微气泡
                        if (isCharging) {
                            val bubbles = listOf(
                                Triple(0.25f, 4.2f, 0.0f),
                                Triple(0.52f, 5.0f, 0.28f),
                                Triple(0.72f, 3.4f, 0.56f),
                                Triple(0.38f, 3.0f, 0.78f),
                            )
                            bubbles.forEach { (xFrac, rDp, offset) ->
                                val t = (bubblePhase + offset) % 1f
                                val alpha = when {
                                    t < 0.25f -> t / 0.25f * 0.75f
                                    t > 0.80f -> (1f - t) / 0.20f * 0.75f
                                    else -> 0.65f
                                }
                                val by = (size.height - 8.dp.toPx()) - t * (size.height - liquidTopY).coerceAtLeast(24.dp.toPx())
                                if (by > liquidTopY + 4.dp.toPx()) {
                                    drawCircle(
                                        color = Color.White.copy(alpha = alpha),
                                        radius = rDp.dp.toPx() * (0.7f + 0.35f * t),
                                        center = Offset(size.width * xFrac, by),
                                    )
                                }
                            }
                        }
                    }

                    // 右侧 pc / rc 策略水位微刻度
                    val pcY = size.height - inset - (pcThreshold.coerceIn(0, 100) / 100f) * (size.height - inset * 2f)
                    val rcY = size.height - inset - (rcThreshold.coerceIn(0, 100) / 100f) * (size.height - inset * 2f)
                    drawLine(
                        color = colors.textPrimary.copy(alpha = 0.26f),
                        start = Offset(size.width - 18.dp.toPx(), pcY),
                        end = Offset(size.width - 8.dp.toPx(), pcY),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = colors.textPrimary.copy(alpha = 0.16f),
                        start = Offset(size.width - 15.dp.toPx(), rcY),
                        end = Offset(size.width - 8.dp.toPx(), rcY),
                        strokeWidth = 1.8.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                }

                // 顶部柔和反光弧
                val gloss = Path().apply {
                    moveTo(24.dp.toPx(), 14.dp.toPx())
                    quadraticTo(size.width / 2f, 9.dp.toPx(), size.width - 24.dp.toPx(), 14.dp.toPx())
                }
                drawPath(
                    gloss,
                    color = Color.White.copy(alpha = 0.68f),
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                )
            }

            // 居中大号电量数字
            val socColor = if (isWarningAnomaly) Color(0xFF8E4436) else colors.textPrimary
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = socPercent.toString(),
                    style = AccDeckRoundedStyle.copy(fontSize = 44.sp, letterSpacing = (-1.6).sp),
                    color = socColor,
                )
                Text(
                    text = "%",
                    style = AccDeckRoundedStyle.copy(fontSize = 18.sp),
                    color = socColor.copy(alpha = 0.78f),
                    modifier = Modifier.padding(bottom = 6.dp, start = 1.dp),
                )
            }
        }
    }
}

@Composable
private fun TelemetryStrip(
    state: AccDeckUiState,
    compact: Boolean,
) {
    val colors = LocalAccDeckColors.current
    val t = state.telemetry

    val currentText = t.currentMa?.let { ma ->
        val rounded = ma.roundToInt()
        when {
            rounded > 0 -> "+$rounded mA"
            else -> "$rounded mA"
        }
    } ?: "-- mA"

    val currentSub = when (state.homeVisualState) {
        HomeVisualState.IDLE -> stringResource(R.string.home_note_near_zero)
        HomeVisualState.SETTLING -> stringResource(R.string.home_note_settling)
        HomeVisualState.CHARGING -> stringResource(R.string.home_note_charging)
        HomeVisualState.DISCHARGING -> stringResource(R.string.home_note_discharging)
        HomeVisualState.ANOMALY_BYPASS -> stringResource(R.string.home_note_bypass_drain)
        HomeVisualState.ACCD_STOPPED -> stringResource(R.string.home_note_uncontrolled)
    }

    val voltageText = t.voltageMv?.let { mv ->
        String.format(Locale.US, "%.2f V", mv / 1000.0)
    } ?: "-- V"
    val voltageSub = when {
        t.voltageMv != null && t.voltageMv >= 6000.0 -> stringResource(R.string.home_note_dual_cell)
        t.voltageMv != null -> stringResource(R.string.home_note_single_cell)
        else -> "--"
    }

    val tempText = t.temperatureCelsius?.let { c ->
        String.format(Locale.US, "%.1f°C", c)
    } ?: "--°C"
    val tempSub = when {
        t.temperatureCelsius == null -> "--"
        t.temperatureCelsius < 31.0 -> stringResource(R.string.home_note_temp_cool)
        t.temperatureCelsius < 36.0 -> stringResource(R.string.home_note_temp_mild)
        t.temperatureCelsius < 41.0 -> stringResource(R.string.home_note_temp_warm)
        else -> stringResource(R.string.home_note_temp_hot)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = if (compact) 8.dp else 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TelemetryColumn(
            icon = { TelemetryCurrentIcon() },
            label = stringResource(R.string.label_current),
            value = currentText,
            sub = currentSub,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(44.dp)
                .background(colors.divider),
        )
        TelemetryColumn(
            icon = { TelemetryVoltageIcon() },
            label = stringResource(R.string.label_voltage),
            value = voltageText,
            sub = voltageSub,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .width(1.dp)
                .height(44.dp)
                .background(colors.divider),
        )
        TelemetryColumn(
            icon = { TelemetryTempIcon() },
            label = stringResource(R.string.label_temperature),
            value = tempText,
            sub = tempSub,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TelemetryColumn(
    icon: @Composable () -> Unit,
    label: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            icon()
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textSecondary,
            )
        }
        Text(
            text = value,
            style = AccDeckMonoStyle.copy(
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
            ),
            color = colors.textPrimary,
            maxLines = 1,
        )
        Text(
            text = sub,
            fontSize = 11.sp,
            color = colors.textMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun QuickOnceBlock(
    onceTarget: Int?,
    busy: Boolean,
    pendingTarget: Int?,
    daemonBusy: Boolean,
    compact: Boolean,
    onSelectPreset: (Int) -> Unit,
    onOpenCustom: () -> Unit,
    onCancelOnce: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    val interactionEnabled = !busy && !daemonBusy
    val isCancelling = busy && pendingTarget == null
    val isStarting = busy && pendingTarget != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (compact) 4.dp else 20.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(colors.bgSurface)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickOnceBatteryIcon()
                Text(
                    text = stringResource(R.string.home_quick_once_title),
                    style = AccDeckRoundedStyle.copy(fontSize = 15.sp),
                    color = colors.textPrimary,
                )
            }
            Text(
                text = stringResource(R.string.home_quick_once_custom),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = colors.accentStroke,
                modifier = Modifier
                    .alpha(if (interactionEnabled) 1f else 0.48f)
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(enabled = interactionEnabled, onClick = onOpenCustom)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val presets = listOf(
                80 to stringResource(R.string.home_once_preset_80),
                90 to stringResource(R.string.home_once_preset_90),
                100 to stringResource(R.string.home_once_preset_100),
            )
            presets.forEach { (pct, caption) ->
                val isPendingThis = isStarting && pendingTarget == pct
                val active = onceTarget == pct && !isPendingThis
                val targetBg = when {
                    isPendingThis -> AccDeckStatusColors.Settling.bg
                    active -> colors.accentPrimary
                    else -> colors.bgSurfaceSoft
                }
                val animatedBg by animateColorAsState(targetBg, tween(180), label = "oncePresetBg_$pct")
                val fgPrimary = when {
                    isPendingThis -> AccDeckStatusColors.Settling.fg
                    active -> colors.onAccent
                    else -> colors.textPrimary
                }
                val fgSub = when {
                    isPendingThis -> AccDeckStatusColors.Settling.fg.copy(alpha = 0.85f)
                    active -> colors.onAccent.copy(alpha = 0.86f)
                    else -> colors.textSecondary
                }
                val dimmed = !interactionEnabled && !isPendingThis

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .alpha(if (dimmed) 0.58f else 1f)
                        .shadow(
                            elevation = 3.dp,
                            shape = RoundedCornerShape(18.dp),
                            ambientColor = colors.shadowSoft,
                            spotColor = colors.shadowSoft,
                        )
                        .clip(RoundedCornerShape(18.dp))
                        .background(animatedBg)
                        .clickable(enabled = interactionEnabled) { onSelectPreset(pct) }
                        .padding(vertical = 13.dp, horizontal = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (isPendingThis) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(13.dp),
                                strokeWidth = 2.dp,
                                color = fgPrimary,
                            )
                        }
                        Text(
                            text = "$pct%",
                            style = AccDeckRoundedStyle.copy(fontSize = 16.sp),
                            color = fgPrimary,
                        )
                    }
                    Text(
                        text = if (isPendingThis) stringResource(R.string.home_once_starting_short) else caption,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = fgSub,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                }
            }
        }

        AnimatedVisibility(visible = onceTarget != null || busy) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(13.dp),
                            strokeWidth = 2.dp,
                            color = AccDeckStatusColors.Settling.fg,
                        )
                    }
                    Text(
                        text = when {
                            busy && pendingTarget != null ->
                                stringResource(R.string.home_once_starting_bar_fmt, pendingTarget)
                            isCancelling ->
                                stringResource(R.string.home_once_cancelling_bar)
                            onceTarget != null ->
                                stringResource(R.string.home_once_active_bar_fmt, onceTarget)
                            else -> ""
                        },
                        fontSize = 12.sp,
                        color = if (busy) AccDeckStatusColors.Settling.fg else colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onceTarget != null && !busy) {
                    Spacer(modifier = Modifier.width(8.dp))
                    SoftPillButton(
                        onClick = onCancelOnce,
                        style = SoftPillStyle.SURFACE,
                        small = true,
                        enabled = interactionEnabled,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.action_cancel),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatusEvidenceBottomSheet(
    state: AccDeckUiState,
    onDismiss: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val telemetry = state.telemetry
    val eval = state.idleEvaluation
    val visual = state.homeVisualState

    val palette = when (visual) {
        HomeVisualState.IDLE -> AccDeckStatusColors.Idle
        HomeVisualState.SETTLING -> AccDeckStatusColors.Settling
        HomeVisualState.CHARGING -> AccDeckStatusColors.Charging
        HomeVisualState.DISCHARGING -> AccDeckStatusColors.Discharging
        HomeVisualState.ANOMALY_BYPASS -> AccDeckStatusColors.Anomaly
        HomeVisualState.ACCD_STOPPED -> AccDeckStatusColors.Stopped
    }
    val badgeIcon = when (visual) {
        HomeVisualState.IDLE -> StatusBadgeIconType.IDLE
        HomeVisualState.SETTLING -> StatusBadgeIconType.SETTLING
        HomeVisualState.CHARGING -> StatusBadgeIconType.CHARGING
        HomeVisualState.DISCHARGING -> StatusBadgeIconType.DISCHARGING
        HomeVisualState.ACCD_STOPPED -> StatusBadgeIconType.STOPPED
        HomeVisualState.ANOMALY_BYPASS -> StatusBadgeIconType.ANOMALY
    }
    val badgeLabel = when (visual) {
        HomeVisualState.IDLE -> stringResource(R.string.state_idle)
        HomeVisualState.SETTLING -> {
            val w = eval?.windowDurationSeconds ?: state.preferences.idleWindowSeconds
            val e = (eval?.elapsedSettlingSeconds ?: 0).coerceIn(0, w)
            stringResource(R.string.state_settling_fmt, e.toString().padStart(2, '0'), w)
        }
        HomeVisualState.CHARGING -> {
            val once = state.onceTargetPercent
            if (once != null) stringResource(R.string.state_charging_once_fmt, once)
            else stringResource(R.string.state_charging)
        }
        HomeVisualState.DISCHARGING -> stringResource(R.string.state_discharging)
        HomeVisualState.ANOMALY_BYPASS -> stringResource(R.string.state_anomaly_bypass)
        HomeVisualState.ACCD_STOPPED -> stringResource(R.string.state_anomaly_accd)
    }

    val androidStatusText = when (telemetry.androidBatteryStatus) {
        2 -> stringResource(R.string.home_evidence_android_charging)
        3 -> stringResource(R.string.home_evidence_android_discharging)
        4 -> stringResource(R.string.home_evidence_android_not_charging)
        5 -> stringResource(R.string.home_evidence_android_full)
        null -> stringResource(R.string.home_evidence_android_na)
        else -> telemetry.androidBatteryStatus.toString()
    }

    val suppliesText = if (telemetry.activeOnlineSupplies.isNotEmpty()) {
        val base = telemetry.activeOnlineSupplies.joinToString(" / ")
        val ct = telemetry.chargeType?.takeIf { it.isNotBlank() }
        if (ct != null) "$base ($ct)" else base
    } else if (telemetry.isExternalPowerOnline && !telemetry.chargeType.isNullOrBlank()) {
        telemetry.chargeType
    } else {
        stringResource(R.string.home_evidence_no_supply)
    }

    val liveCurrentText = telemetry.currentMa?.let { ma ->
        val r = ma.roundToInt()
        if (r > 0) "+$r mA" else "$r mA"
    } ?: "-- mA"

    val steadyText = when {
        eval == null -> "--"
        eval.state == io.github.kryxion.accdeck.domain.PowerSemanticState.SETTLING ->
            stringResource(
                R.string.home_evidence_settling_progress_fmt,
                eval.elapsedSettlingSeconds,
                eval.windowDurationSeconds,
            )
        eval.steadyAbsCurrentMa != null -> String.format(Locale.US, "%.1f mA", eval.steadyAbsCurrentMa)
        else -> "--"
    }

    val thresholdText = if (state.preferences.verifyIdleCurrentWindow) {
        stringResource(
            R.string.home_evidence_threshold_fmt,
            state.preferences.idleCurrentThresholdMa.roundToInt(),
            state.preferences.idleWindowSeconds,
        )
    } else {
        stringResource(R.string.home_evidence_threshold_raw)
    }

    val summaryText = when {
        !state.daemonRunning -> stringResource(R.string.home_evidence_stopped_summary)
        state.onceTargetPercent != null -> stringResource(R.string.home_evidence_once_summary_fmt, state.onceTargetPercent)
        eval != null -> eval.evidenceSummary
        else -> "--"
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.bgCanvas,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.home_evidence_title),
                    style = AccDeckRoundedStyle.copy(fontSize = 17.sp),
                    color = colors.textPrimary,
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(palette.bg)
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    StatusBadgeIcon(type = badgeIcon, tint = palette.fg, modifier = Modifier.size(14.dp))
                    Text(
                        text = badgeLabel,
                        style = AccDeckRoundedStyle.copy(fontSize = 11.5.sp),
                        color = palette.fg,
                        maxLines = 1,
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(22.dp))
                    .background(colors.bgSurface)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                EvidenceKeyValueRow(
                    label = stringResource(R.string.home_evidence_daemon),
                    value = stringResource(
                        if (state.daemonRunning) R.string.home_evidence_daemon_running else R.string.home_evidence_daemon_stopped,
                    ),
                )
                SoftHairline()
                EvidenceKeyValueRow(
                    label = stringResource(R.string.home_evidence_acc_status),
                    value = telemetry.status ?: "--",
                )
                SoftHairline()
                EvidenceKeyValueRow(
                    label = stringResource(R.string.home_evidence_android_status),
                    value = androidStatusText,
                )
                SoftHairline()
                EvidenceKeyValueRow(
                    label = stringResource(R.string.home_evidence_supplies),
                    value = suppliesText,
                )
                SoftHairline()
                EvidenceKeyValueRow(
                    label = stringResource(R.string.home_evidence_current),
                    value = liveCurrentText,
                )
                SoftHairline()
                EvidenceKeyValueRow(
                    label = stringResource(R.string.home_evidence_steady),
                    value = steadyText,
                )
                SoftHairline()
                EvidenceKeyValueRow(
                    label = stringResource(R.string.home_evidence_threshold),
                    value = thresholdText,
                )
                if (state.onceTargetPercent != null) {
                    SoftHairline()
                    EvidenceKeyValueRow(
                        label = stringResource(R.string.home_evidence_once_active),
                        value = stringResource(R.string.home_evidence_once_active_val_fmt, state.onceTargetPercent),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.bgSurfaceSoft)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(
                    text = summaryText,
                    style = AccDeckMonoStyle.copy(fontSize = 11.5.sp, lineHeight = 17.sp),
                    color = colors.textSecondary,
                )
            }

            SoftPillButton(
                onClick = onDismiss,
                style = SoftPillStyle.PRIMARY,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.action_close),
                    style = AccDeckRoundedStyle.copy(fontSize = 13.sp),
                    color = colors.onAccent,
                )
            }
        }
    }
}

@Composable
private fun EvidenceKeyValueRow(
    label: String,
    value: String,
) {
    val colors = LocalAccDeckColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textSecondary,
        )
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = value,
            style = AccDeckMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}
