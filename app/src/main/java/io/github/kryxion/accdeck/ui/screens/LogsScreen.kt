package io.github.kryxion.accdeck.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalOverscrollFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kryxion.accdeck.R
import io.github.kryxion.accdeck.ui.AccDeckUiState
import io.github.kryxion.accdeck.ui.AppLogEntry
import io.github.kryxion.accdeck.ui.LogFilter
import io.github.kryxion.accdeck.ui.LogLevel
import io.github.kryxion.accdeck.ui.components.SoftHairline
import io.github.kryxion.accdeck.ui.theme.AccDeckMonoStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckStatusColors
import io.github.kryxion.accdeck.ui.theme.LocalAccDeckColors
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

private val LogRowDashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)

/**
 * 实时日志页（严格对齐原型 Item 11）：
 * - 等宽分色流式日志（不堆卡片），每条支持长按复制
 * - 顶栏级别筛选 + 暂停/清空/导出
 * - 独立呼吸状态指示隔离重绘 + 触顶/触底弹簧橡皮筋弹性滚动
 * - 底部固定实时监听状态提示，上方用分割线与日志区分隔
 */
@Composable
fun LogsScreen(
    state: AccDeckUiState,
    onSelectFilter: (LogFilter) -> Unit,
    onTogglePause: () -> Unit,
    onClearLogs: () -> Unit,
    onExportLogs: () -> Unit,
    onCopyLogEntry: (AppLogEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val maxOverscrollPx = with(LocalDensity.current) { 84.dp.toPx() }
    val overscrollY = remember { Animatable(0f) }

    val filteredLogs = remember(state.logs, state.logFilter) {
        state.logs.filter { item ->
            when (state.logFilter) {
                LogFilter.ALL -> true
                LogFilter.INFO -> item.level == LogLevel.INFO || item.level == LogLevel.OK
                LogFilter.WARN -> item.level == LogLevel.WARN
                LogFilter.ERR -> item.level == LogLevel.ERR
            }
        }
    }

    val rubberBandConnection = remember(maxOverscrollPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                val current = overscrollY.value
                // 已经处于触顶/触底拉伸态且用户反向回拉时，先平滑收回弹性位移
                if (current != 0f && sign(available.y) != sign(current)) {
                    val delta = available.y
                    val next = if (abs(delta) >= abs(current)) 0f else current + delta
                    val consumedY = next - current
                    scope.launch { overscrollY.snapTo(next) }
                    return Offset(0f, consumedY)
                }
                return Offset.Zero
            }

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource,
            ): Offset {
                if (source != NestedScrollSource.UserInput || available.y == 0f) return Offset.Zero
                val current = overscrollY.value
                val progress = (abs(current) / maxOverscrollPx).coerceIn(0f, 1f)
                // 渐进阻尼：越拉阻力越大，保持柔和橡皮筋手感
                val resistance = 0.42f * (1f - progress * 0.72f)
                val next = (current + available.y * resistance).coerceIn(-maxOverscrollPx, maxOverscrollPx)
                scope.launch { overscrollY.snapTo(next) }
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (overscrollY.value != 0f) {
                    overscrollY.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.68f,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    )
                    return Velocity(0f, available.y)
                }
                return Velocity.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val residualY = available.y
                if (abs(residualY) > 180f) {
                    val impulse = (residualY * 0.016f).coerceIn(-maxOverscrollPx * 0.55f, maxOverscrollPx * 0.55f)
                    overscrollY.animateTo(
                        targetValue = impulse,
                        animationSpec = tween(durationMillis = 90),
                    )
                }
                if (overscrollY.value != 0f) {
                    overscrollY.animateTo(
                        targetValue = 0f,
                        animationSpec = spring(
                            dampingRatio = 0.66f,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    )
                }
                return Velocity.Zero
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // 顶栏筛选与操作
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                val filters = listOf(
                    LogFilter.ALL to stringResource(R.string.logs_filter_all),
                    LogFilter.INFO to stringResource(R.string.logs_filter_info),
                    LogFilter.WARN to stringResource(R.string.logs_filter_warn),
                    LogFilter.ERR to stringResource(R.string.logs_filter_err),
                )
                filters.forEach { (filter, label) ->
                    val active = state.logFilter == filter
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(if (active) colors.bgSurface else Color.Transparent)
                            .clickable { onSelectFilter(filter) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (active) colors.textPrimary else colors.textSecondary,
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LogOpButton(
                    label = stringResource(if (state.logPaused) R.string.logs_op_resume else R.string.logs_op_pause),
                    highlighted = state.logPaused,
                    onClick = onTogglePause,
                )
                LogOpButton(
                    label = stringResource(R.string.logs_op_clear),
                    highlighted = false,
                    onClick = onClearLogs,
                )
                LogOpButton(
                    label = stringResource(R.string.logs_op_export),
                    highlighted = false,
                    onClick = onExportLogs,
                )
            }
        }

        SoftHairline()

        // 中部日志流区域（裁剪弹性位移，禁止系统硬拉伸改用柔和弹簧回弹）
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clipToBounds()
                .nestedScroll(rubberBandConnection),
        ) {
            if (filteredLogs.isEmpty()) {
                Text(
                    text = stringResource(R.string.logs_empty),
                    fontSize = 12.sp,
                    color = colors.textMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center),
                )
            } else {
                CompositionLocalProvider(LocalOverscrollFactory provides null) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { translationY = overscrollY.value }
                            .padding(vertical = 8.dp),
                    ) {
                        itemsIndexed(filteredLogs, key = { _, item -> item.id }) { idx, item ->
                            LogEntryRow(
                                item = item,
                                showDivider = idx < filteredLogs.lastIndex,
                                onLongPressCopy = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onCopyLogEntry(item)
                                },
                            )
                        }
                    }
                }
            }
        }

        // 底部固定实时监听状态提示（呼吸动画独立隔离，不触发日志列表重组）
        LiveLogFooter(paused = state.logPaused)
    }
}

@Composable
private fun LiveLogFooter(paused: Boolean) {
    val colors = LocalAccDeckColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        SoftHairline()
        Row(
            modifier = Modifier.padding(bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            val breath = rememberInfiniteTransition(label = "logBreath")
            val dotAlpha by breath.animateFloat(
                initialValue = 1f,
                targetValue = 0.25f,
                animationSpec = infiniteRepeatable(
                    animation = tween(1000),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "dotAlpha",
            )
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .graphicsLayer { alpha = if (paused) 1f else dotAlpha }
                    .clip(CircleShape)
                    .background(if (paused) colors.textMuted else AccDeckStatusColors.Charging.fg),
            )
            Text(
                text = stringResource(
                    if (paused) R.string.logs_footer_paused else R.string.logs_footer_live,
                ),
                fontSize = 11.sp,
                color = colors.textMuted,
            )
        }
    }
}

@Composable
private fun LogOpButton(
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (highlighted) AccDeckStatusColors.Settling.bg else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
    ) {
        Text(
            text = label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            color = if (highlighted) AccDeckStatusColors.Settling.fg else colors.textSecondary,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LogEntryRow(
    item: AppLogEntry,
    showDivider: Boolean,
    onLongPressCopy: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    val (lvlFg, lvlBg) = when (item.level) {
        LogLevel.INFO -> AccDeckStatusColors.Idle.fg to AccDeckStatusColors.Idle.bg
        LogLevel.OK -> AccDeckStatusColors.Charging.fg to AccDeckStatusColors.Charging.bg
        LogLevel.WARN -> AccDeckStatusColors.Settling.fg to AccDeckStatusColors.Settling.bg
        LogLevel.ERR -> AccDeckStatusColors.Anomaly.fg to AccDeckStatusColors.Anomaly.bg
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .combinedClickable(
                    onClick = {},
                    onLongClick = onLongPressCopy,
                )
                .padding(vertical = 8.dp, horizontal = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Text(
                text = item.timestamp,
                style = AccDeckMonoStyle.copy(fontSize = 10.5.sp),
                color = colors.textMuted,
                modifier = Modifier.width(54.dp),
            )
            Box(
                modifier = Modifier
                    .width(42.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(lvlBg)
                    .padding(vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = item.level.name,
                    style = AccDeckMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = lvlFg,
                )
            }
            Text(
                text = item.message,
                style = AccDeckMonoStyle.copy(fontSize = 11.2.sp, lineHeight = 17.sp),
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
        }
        if (showDivider) {
            val dividerColor = colors.divider
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp),
            ) {
                drawLine(
                    color = dividerColor,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = LogRowDashEffect,
                )
            }
        }
    }
}
