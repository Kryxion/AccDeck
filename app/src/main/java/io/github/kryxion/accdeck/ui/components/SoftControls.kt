package io.github.kryxion.accdeck.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kryxion.accdeck.ui.theme.AccDeckMonoStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckRoundedStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckStatusColors
import io.github.kryxion.accdeck.ui.theme.LocalAccDeckColors
import kotlin.math.roundToInt

@Composable
fun SoftHairline(modifier: Modifier = Modifier) {
    val colors = LocalAccDeckColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(colors.divider),
    )
}

enum class SoftPillStyle { SURFACE, PRIMARY, TONAL }

@Composable
fun SoftPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: SoftPillStyle = SoftPillStyle.SURFACE,
    small: Boolean = false,
    enabled: Boolean = true,
    contentPadding: PaddingValues? = null,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalAccDeckColors.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.97f else 1f,
        animationSpec = tween(120),
        label = "pillScale",
    )

    val bg = when (style) {
        SoftPillStyle.PRIMARY -> colors.accentPrimary
        SoftPillStyle.TONAL -> colors.bgSurface
        SoftPillStyle.SURFACE -> colors.bgSurfaceSoft
    }
    val padding = contentPadding ?: if (small) {
        PaddingValues(horizontal = 13.dp, vertical = 7.dp)
    } else {
        PaddingValues(horizontal = 16.dp, vertical = 11.dp)
    }
    val elevation = if (!enabled || style == SoftPillStyle.TONAL) 0.dp else 3.dp

    Row(
        modifier = modifier
            .scale(scale)
            .alpha(if (enabled) (if (pressed) 0.82f else 1f) else 0.42f)
            .shadow(elevation, RoundedCornerShape(999.dp), ambientColor = colors.shadowSoft, spotColor = colors.shadowSoft)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            )
            .padding(padding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        content = content,
    )
}

/**
 * 首页 64×36dp 放大水滴滑块 `accd` 守护开关：
 * - 无文字标签，开启状态绿渐变 / 关闭灰渐变 / 切换中暖琥珀微呼吸渐变
 * - 点击瞬间 0ms 滑向目标侧并显示柔和加载圈，防连点重入
 * - 支持单击切换与长按提示
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DropletSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    onLongPressHint: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    pendingTarget: Boolean? = null,
) {
    val colors = LocalAccDeckColors.current
    val visualChecked = if (busy && pendingTarget != null) pendingTarget else checked

    val thumbOffset by animateDpAsState(
        targetValue = if (visualChecked) 28.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = Spring.StiffnessMedium),
        label = "dropletThumbOffset",
    )
    val tilt = remember { Animatable(0f) }
    var initialized by remember { mutableStateOf(false) }

    LaunchedEffect(visualChecked) {
        if (!initialized) {
            initialized = true
            return@LaunchedEffect
        }
        val dir = if (visualChecked) 1f else -1f
        tilt.snapTo(0f)
        tilt.animateTo(dir * 14f, tween(120))
        tilt.animateTo(-dir * 4f, tween(120))
        tilt.animateTo(0f, spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium))
    }

    // 将脉冲动画读值延迟到 graphicsLayer 绘制阶段，避免 busy 过渡态每帧重组
    val pulseAlphaState = if (busy) {
        val inf = rememberInfiniteTransition(label = "dropletBusy")
        inf.animateFloat(
            initialValue = 1f,
            targetValue = 0.72f,
            animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
            label = "dropletPulse",
        )
    } else {
        null
    }

    val trackBrush = when {
        busy -> Brush.linearGradient(
            listOf(AccDeckStatusColors.Settling.liqTop, AccDeckStatusColors.Settling.liqBottom),
        )
        visualChecked -> Brush.linearGradient(
            listOf(AccDeckStatusColors.Charging.liqTop, AccDeckStatusColors.Charging.liqBottom),
        )
        else -> Brush.linearGradient(
            listOf(Color(0xFFD5D9DF), Color(0xFFB4BBC4)),
        )
    }

    Box(
        modifier = modifier
            .size(width = 64.dp, height = 36.dp)
            .graphicsLayer { alpha = pulseAlphaState?.value ?: 1f }
            .shadow(
                elevation = if (visualChecked || busy) 6.dp else 3.dp,
                shape = RoundedCornerShape(999.dp),
                ambientColor = when {
                    busy -> AccDeckStatusColors.Settling.liqBottom
                    visualChecked -> AccDeckStatusColors.Charging.liqBottom
                    else -> colors.shadowSoft
                },
                spotColor = when {
                    busy -> AccDeckStatusColors.Settling.liqBottom
                    visualChecked -> AccDeckStatusColors.Charging.liqBottom
                    else -> colors.shadowSoft
                },
            )
            .clip(RoundedCornerShape(999.dp))
            .background(trackBrush)
            .combinedClickable(
                enabled = !busy,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { onCheckedChange(!checked) },
                onLongClick = onLongPressHint,
            )
            .padding(4.dp),
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(28.dp)
                .rotate(if (busy) 0f else tilt.value),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size(26.dp)) {
                val u = size.minDimension / 28f
                val drop = Path().apply {
                    moveTo(14f * u, 2.8f * u)
                    cubicTo(14f * u, 2.8f * u, 22.4f * u, 11.8f * u, 22.4f * u, 17.5f * u)
                    cubicTo(22.4f * u, 22.2f * u, 18.6f * u, 25.6f * u, 14f * u, 25.6f * u)
                    cubicTo(9.4f * u, 25.6f * u, 5.6f * u, 22.2f * u, 5.6f * u, 17.5f * u)
                    cubicTo(5.6f * u, 11.8f * u, 14f * u, 2.8f * u, 14f * u, 2.8f * u)
                    close()
                }
                drawPath(drop, color = Color.White)
                if (!busy) {
                    val sheen = Path().apply {
                        moveTo(10.4f * u, 17.6f * u)
                        cubicTo(10.4f * u, 15.2f * u, 11.7f * u, 12.6f * u, 13.0f * u, 10.6f * u)
                    }
                    val sheenColor = if (visualChecked) {
                        Color(0x738EC9A8)
                    } else {
                        Color(0x6BA0A8B2)
                    }
                    drawPath(
                        sheen,
                        color = sheenColor,
                        style = Stroke(width = 2.1f * u, cap = StrokeCap.Round),
                    )
                }
            }
            if (busy) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .padding(top = 4.dp)
                        .size(12.dp),
                    strokeWidth = 1.8.dp,
                    color = AccDeckStatusColors.Settling.fg,
                )
            }
        }
    }
}

/**
 * 配置页 44×25dp 柔润开关。
 */
@Composable
fun SoftToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalAccDeckColors.current
    val trackColor by animateColorAsState(
        targetValue = if (checked) colors.accentPrimary else Color(0x38787276),
        animationSpec = tween(220),
        label = "softToggleBg",
    )
    val knobOffset by animateDpAsState(
        targetValue = if (checked) 19.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "softToggleKnob",
    )

    Box(
        modifier = modifier
            .size(width = 44.dp, height = 25.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(RoundedCornerShape(999.dp))
            .background(trackColor)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onCheckedChange(!checked) }
            .padding(3.dp),
    ) {
        Box(
            modifier = Modifier
                .offset(x = knobOffset)
                .size(19.dp)
                .shadow(2.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/**
 * 充电开关板块标题右侧内嵌「已锁定 / 未锁定」78×28dp 胶囊开关。
 */
@Composable
fun LockPillSwitch(
    checked: Boolean,
    lockedText: String,
    unlockedText: String,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    val trackColor by animateColorAsState(
        targetValue = if (checked && enabled) colors.accentPrimary else Color(0x33787276),
        animationSpec = tween(240),
        label = "lockPillBg",
    )
    val knobOffset by animateDpAsState(
        targetValue = if (checked && enabled) 50.dp else 0.dp,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium),
        label = "lockPillKnob",
    )

    Box(
        modifier = modifier
            .size(width = 78.dp, height = 28.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(RoundedCornerShape(999.dp))
            .background(trackColor)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { onCheckedChange(!checked) }
            .padding(3.dp),
    ) {
        if (checked && enabled) {
            Text(
                text = lockedText,
                style = AccDeckRoundedStyle.copy(fontSize = 10.5.sp),
                color = colors.onAccent,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 7.dp),
            )
        } else {
            Text(
                text = unlockedText,
                style = AccDeckRoundedStyle.copy(fontSize = 10.5.sp),
                color = colors.textSecondary,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 7.dp),
            )
        }

        Box(
            modifier = Modifier
                .offset(x = knobOffset)
                .size(22.dp)
                .shadow(2.dp, CircleShape)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

/**
 * 柔和滑杆：支持「视觉刻度量程（trackMin..trackMax）」与「有效拖动范围（dragMin..dragMax）」分离，
 * 与原型 0–100% 刻度对齐（如 pc 40–100、rc 10–95、sc 0–20）100% 一致。
 */
@Composable
fun SoftRangeSlider(
    value: Int,
    trackMin: Int,
    trackMax: Int,
    dragMin: Int = trackMin,
    dragMax: Int = trackMax,
    step: Int = 1,
    trackBackgroundColor: Color = Color.White.copy(alpha = 0.72f),
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    var widthPx by remember { mutableStateOf(1f) }

    fun positionToValue(xPx: Float): Int {
        val ratio = (xPx / widthPx.coerceAtLeast(1f)).coerceIn(0f, 1f)
        val raw = trackMin + ratio * (trackMax - trackMin)
        val stepped = if (step > 1) {
            (((raw - trackMin) / step).roundToInt() * step) + trackMin
        } else {
            raw.roundToInt()
        }
        return stepped.coerceIn(dragMin, dragMax)
    }

    val clampedVisual = value.coerceIn(trackMin, trackMax)
    val fraction = if (trackMax > trackMin) {
        ((clampedVisual - trackMin).toFloat() / (trackMax - trackMin).toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(trackMin, trackMax, dragMin, dragMax, step) {
                detectTapGestures { offset ->
                    onValueChange(positionToValue(offset.x))
                }
            }
            .pointerInput(trackMin, trackMax, dragMin, dragMax, step) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onValueChange(positionToValue(change.position.x))
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp),
        ) {
            val thumbRadius = 11.dp.toPx()
            val trackHeight = 7.dp.toPx()
            val trackY = size.height / 2f - trackHeight / 2f
            val usableWidth = (size.width - thumbRadius * 2f).coerceAtLeast(1f)
            val thumbCx = thumbRadius + usableWidth * fraction

            drawRoundRect(
                color = trackBackgroundColor,
                topLeft = Offset(thumbRadius, trackY),
                size = Size(usableWidth, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
            )
            drawRoundRect(
                color = colors.accentPrimary,
                topLeft = Offset(thumbRadius, trackY),
                size = Size(usableWidth * fraction, trackHeight),
                cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f),
            )

            // 柔和圆滑块 + 3.5dp 浅色外描边
            drawCircle(
                color = colors.shadowSoft,
                radius = thumbRadius + 1.5.dp.toPx(),
                center = Offset(thumbCx, size.height / 2f + 1.5.dp.toPx()),
            )
            drawCircle(
                color = colors.bgSurfaceSoft,
                radius = thumbRadius,
                center = Offset(thumbCx, size.height / 2f),
            )
            drawCircle(
                color = colors.accentPrimary,
                radius = thumbRadius - 3.5.dp.toPx(),
                center = Offset(thumbCx, size.height / 2f),
            )
        }
    }
}

/**
 * 配置页双模数值输入 + 滑杆控件（支持居中数字胶囊、非法态柔珊瑚红框、可选头部开关）。
 */
@Composable
fun DualParamControl(
    label: String,
    paramKey: String,
    value: Int,
    unit: String,
    trackMin: Int,
    trackMax: Int,
    dragMin: Int,
    dragMax: Int,
    step: Int = 1,
    isInvalid: Boolean = false,
    wideInput: Boolean = false,
    maxInputDigits: Int = if (wideInput) 4 else 3,
    enabledToggle: Boolean? = null,
    offHintText: String? = null,
    helperHintText: String? = null,
    onToggleChange: ((Boolean) -> Unit)? = null,
    onValueChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val isActive = enabledToggle ?: true
    var textBuffer by remember(value) { mutableStateOf(value.toString()) }
    var isFocused by remember { mutableStateOf(false) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                )
                Text(
                    text = paramKey,
                    style = AccDeckMonoStyle.copy(fontSize = 10.5.sp),
                    color = colors.textMuted,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!isActive && offHintText != null) {
                    Text(
                        text = offHintText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textMuted,
                    )
                }

                if (isActive) {
                    val borderColor = if (isInvalid) AccDeckStatusColors.Anomaly.fg else Color.Transparent
                    val pillBg = if (isInvalid) AccDeckStatusColors.Anomaly.bg else colors.bgSurfaceSoft
                    val pillMinWidth = when {
                        maxInputDigits >= 5 -> 108.dp
                        wideInput -> 98.dp
                        else -> 72.dp
                    }
                    val fieldMinWidth = when {
                        maxInputDigits >= 5 -> 52.dp
                        wideInput -> 44.dp
                        else -> 28.dp
                    }
                    val fieldMaxWidth = when {
                        maxInputDigits >= 5 -> 62.dp
                        wideInput -> 52.dp
                        else -> 36.dp
                    }
                    Row(
                        modifier = Modifier
                            .defaultMinSize(minWidth = pillMinWidth)
                            .clip(RoundedCornerShape(14.dp))
                            .background(pillBg)
                            .border(1.5.dp, borderColor, RoundedCornerShape(14.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
                    ) {
                        BasicTextField(
                            value = textBuffer,
                            onValueChange = { raw ->
                                val filtered = raw.filter { it.isDigit() }.take(maxInputDigits)
                                textBuffer = filtered
                                filtered.toIntOrNull()?.let { onValueChange(it) }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    focusManager.clearFocus()
                                    keyboardController?.hide()
                                },
                            ),
                            textStyle = AccDeckMonoStyle.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                textAlign = TextAlign.Center,
                            ),
                            cursorBrush = SolidColor(colors.accentStroke),
                            modifier = Modifier
                                .widthIn(min = fieldMinWidth, max = fieldMaxWidth)
                                .onFocusChanged { focusState ->
                                    val wasFocused = isFocused
                                    isFocused = focusState.isFocused
                                    if (wasFocused && !focusState.isFocused && textBuffer.isEmpty()) {
                                        textBuffer = value.toString()
                                    }
                                },
                        )
                        Text(
                            text = unit,
                            style = AccDeckMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                            color = colors.textSecondary,
                        )
                    }
                }

                if (enabledToggle != null && onToggleChange != null) {
                    SoftToggle(checked = enabledToggle, onCheckedChange = onToggleChange)
                }
            }
        }

        if (isActive) {
            SoftRangeSlider(
                value = value,
                trackMin = trackMin,
                trackMax = trackMax,
                dragMin = dragMin,
                dragMax = dragMax,
                step = step,
                onValueChange = { newVal ->
                    if (isFocused) {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    }
                    textBuffer = newVal.toString()
                    onValueChange(newVal)
                },
            )
            if (!helperHintText.isNullOrBlank()) {
                Text(
                    text = helperHintText,
                    fontSize = 11.sp,
                    color = AccDeckStatusColors.Settling.fg,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
    }
}

/**
 * 底部悬浮 Toast（位于底栏上方，绝不遮挡按钮）。
 */
@Composable
fun SoftToastOverlay(
    message: String?,
    bottomOffset: Dp = 98.dp,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp)
            .padding(bottom = bottomOffset),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = !message.isNullOrBlank(),
            enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 2 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(200)) { it / 2 },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(10.dp, RoundedCornerShape(18.dp), ambientColor = colors.shadowSoft)
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.textPrimary)
                    .padding(horizontal = 16.dp, vertical = 11.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = message.orEmpty(),
                    color = colors.bgCanvas,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

enum class FloatBarType { ERROR, SAVING, SUCCESS, ROLLBACK }

data class FloatBarState(
    val type: FloatBarType,
    val message: String,
    val fixLabel: String? = null,
    val onFix: (() -> Unit)? = null,
)

/**
 * 配置页底部悬浮校验 / 事务写入三态提示条（绝不挤压上方内容）。
 */
@Composable
fun BottomFloatBar(
    state: FloatBarState?,
    bottomOffset: Dp = 98.dp,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = bottomOffset),
        contentAlignment = Alignment.BottomCenter,
    ) {
        AnimatedVisibility(
            visible = state != null,
            enter = fadeIn(tween(200)) + slideInVertically(tween(260)) { it / 2 },
            exit = fadeOut(tween(180)) + slideOutVertically(tween(200)) { it / 2 },
        ) {
            if (state != null) {
                val (bg, fg, border) = when (state.type) {
                    FloatBarType.ERROR, FloatBarType.ROLLBACK -> Triple(
                        Color(0xF5FFE8E2),
                        AccDeckStatusColors.Anomaly.fg,
                        AccDeckStatusColors.Anomaly.fg.copy(alpha = 0.26f),
                    )
                    FloatBarType.SAVING -> Triple(
                        Color(0xF5FCF0E1),
                        AccDeckStatusColors.Settling.fg,
                        AccDeckStatusColors.Settling.fg.copy(alpha = 0.22f),
                    )
                    FloatBarType.SUCCESS -> Triple(
                        Color(0xF5E2F4E9),
                        AccDeckStatusColors.Charging.fg,
                        AccDeckStatusColors.Charging.fg.copy(alpha = 0.22f),
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(12.dp, RoundedCornerShape(18.dp), ambientColor = colors.shadowSoft)
                        .clip(RoundedCornerShape(18.dp))
                        .background(bg)
                        .border(1.dp, border, RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (state.type == FloatBarType.SAVING) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = fg,
                            )
                        }
                        Text(
                            text = state.message,
                            color = fg,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 17.sp,
                        )
                    }

                    if (state.fixLabel != null && state.onFix != null) {
                        Spacer(modifier = Modifier.width(8.dp))
                        SoftPillButton(
                            onClick = state.onFix,
                            style = SoftPillStyle.SURFACE,
                            small = true,
                            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = state.fixLabel,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                            )
                        }
                    }
                }
            }
        }
    }
}
