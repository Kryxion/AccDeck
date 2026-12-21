package io.github.kryxion.accdeck.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.kryxion.accdeck.R
import io.github.kryxion.accdeck.domain.model.AccVersion
import io.github.kryxion.accdeck.ui.AppGateState
import io.github.kryxion.accdeck.ui.components.GateLowAccIcon
import io.github.kryxion.accdeck.ui.components.GateNoAccIcon
import io.github.kryxion.accdeck.ui.components.GateRootIcon
import io.github.kryxion.accdeck.ui.components.SoftHairline
import io.github.kryxion.accdeck.ui.components.SoftPillButton
import io.github.kryxion.accdeck.ui.components.SoftPillStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckMonoStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckRoundedStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckStatusColors
import io.github.kryxion.accdeck.ui.theme.LocalAccDeckColors

const val ACC_OFFICIAL_REPO_URL = "https://github.com/VR-25/acc"

/**
 * 三种引导异常态 + 探测加载态（严格对齐原型 Items 1, 2, 3）：
 * 无步骤清单与管理器 Tab，三页统一双按钮（上 tonal / 下 primary）。
 */
@Composable
fun OnboardingGateView(
    gate: AppGateState,
    onRequestRoot: () -> Unit,
    onRecheck: () -> Unit,
    onOpenAccRepo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 64.dp, start = 10.dp, end = 10.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        when (gate) {
            AppGateState.Checking -> {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .shadow(12.dp, RoundedCornerShape(30.dp), ambientColor = colors.shadowSoft)
                        .clip(RoundedCornerShape(30.dp))
                        .background(colors.bgSurface),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(28.dp),
                        strokeWidth = 3.dp,
                        color = colors.accentStroke,
                    )
                }
                Text(
                    text = stringResource(R.string.gate_checking_title),
                    style = AccDeckRoundedStyle.copy(fontSize = 18.sp),
                    color = colors.textPrimary,
                )
            }

            AppGateState.NoRoot -> {
                GateHalo { GateRootIcon() }
                Text(
                    text = stringResource(R.string.gate_no_root_title),
                    style = AccDeckRoundedStyle.copy(fontSize = 21.sp, letterSpacing = (-0.4).sp),
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.gate_no_root_copy),
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                    color = colors.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                SoftHairline()
                GateButtonStack(
                    topLabel = stringResource(R.string.gate_no_root_btn_request),
                    bottomLabel = stringResource(R.string.gate_no_root_btn_retry),
                    onTopClick = onRequestRoot,
                    onBottomClick = onRecheck,
                )
            }

            AppGateState.NoAcc -> {
                GateHalo { GateNoAccIcon() }
                Text(
                    text = stringResource(R.string.gate_no_acc_title),
                    style = AccDeckRoundedStyle.copy(fontSize = 21.sp, letterSpacing = (-0.4).sp),
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.gate_no_acc_copy),
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                    color = colors.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                SoftHairline()
                GateButtonStack(
                    topLabel = stringResource(R.string.gate_btn_open_acc_repo),
                    bottomLabel = stringResource(R.string.gate_no_acc_btn_retry),
                    onTopClick = onOpenAccRepo,
                    onBottomClick = onRecheck,
                )
            }

            is AppGateState.LowAcc -> {
                GateHalo { GateLowAccIcon() }
                Text(
                    text = stringResource(R.string.gate_low_acc_title),
                    style = AccDeckRoundedStyle.copy(fontSize = 21.sp, letterSpacing = (-0.4).sp),
                    color = colors.textPrimary,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = stringResource(R.string.gate_low_acc_copy),
                    fontSize = 13.sp,
                    lineHeight = 21.sp,
                    color = colors.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )

                // 版本对比条
                Column(modifier = Modifier.fillMaxWidth()) {
                    SoftHairline()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.gate_low_acc_detected),
                                fontSize = 11.sp,
                                color = colors.textMuted,
                            )
                            Text(
                                text = gate.currentVersion,
                                style = AccDeckMonoStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                color = AccDeckStatusColors.Settling.fg,
                            )
                        }
                        Text(
                            text = "→",
                            style = AccDeckMonoStyle.copy(fontSize = 14.sp),
                            color = colors.textMuted,
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.gate_low_acc_required),
                                fontSize = 11.sp,
                                color = colors.textMuted,
                            )
                            Text(
                                text = "≥ ${AccVersion.MIN_SUPPORTED_VERSION_LABEL}",
                                style = AccDeckMonoStyle.copy(fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                color = AccDeckStatusColors.Charging.fg,
                            )
                        }
                    }
                    SoftHairline()
                }

                GateButtonStack(
                    topLabel = stringResource(R.string.gate_btn_open_acc_repo),
                    bottomLabel = stringResource(R.string.gate_low_acc_btn_retry),
                    onTopClick = onOpenAccRepo,
                    onBottomClick = onRecheck,
                )
            }

            is AppGateState.Ready -> Unit
        }
    }
}

@Composable
private fun GateHalo(content: @Composable () -> Unit) {
    val colors = LocalAccDeckColors.current
    Box(
        modifier = Modifier
            .size(84.dp)
            .shadow(12.dp, RoundedCornerShape(30.dp), ambientColor = colors.shadowSoft, spotColor = colors.shadowSoft)
            .clip(RoundedCornerShape(30.dp))
            .background(colors.bgSurface),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

@Composable
private fun GateButtonStack(
    topLabel: String,
    bottomLabel: String,
    onTopClick: () -> Unit,
    onBottomClick: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        SoftPillButton(
            onClick = onTopClick,
            style = SoftPillStyle.TONAL,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = topLabel,
                style = AccDeckRoundedStyle.copy(fontSize = 13.5.sp),
                color = colors.textPrimary,
            )
        }
        SoftPillButton(
            onClick = onBottomClick,
            style = SoftPillStyle.PRIMARY,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                text = bottomLabel,
                style = AccDeckRoundedStyle.copy(fontSize = 13.5.sp),
                color = colors.onAccent,
            )
        }
    }
}
