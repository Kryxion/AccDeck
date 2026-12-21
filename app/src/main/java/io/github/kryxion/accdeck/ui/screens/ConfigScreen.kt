package io.github.kryxion.accdeck.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import io.github.kryxion.accdeck.R
import io.github.kryxion.accdeck.data.acc.SwitchTestGuardViolation
import io.github.kryxion.accdeck.domain.model.SwitchCapabilityTag
import io.github.kryxion.accdeck.ui.AccDeckUiState
import io.github.kryxion.accdeck.ui.ConfigDraft
import io.github.kryxion.accdeck.ui.ConfigDraftIssueField
import io.github.kryxion.accdeck.ui.ConfigDraftMapper
import io.github.kryxion.accdeck.ui.SwitchDisplayItem
import io.github.kryxion.accdeck.ui.SwitchSelectionMode
import io.github.kryxion.accdeck.ui.SwitchTestDialogState
import io.github.kryxion.accdeck.ui.components.CheckMarkIcon
import io.github.kryxion.accdeck.ui.components.ChevronDownIcon
import io.github.kryxion.accdeck.ui.components.DualParamControl
import io.github.kryxion.accdeck.ui.components.EditPenIcon
import io.github.kryxion.accdeck.ui.components.LockPillSwitch
import io.github.kryxion.accdeck.ui.components.ShieldCheckIcon
import io.github.kryxion.accdeck.ui.components.SoftHairline
import io.github.kryxion.accdeck.ui.components.SoftPillButton
import io.github.kryxion.accdeck.ui.components.SoftPillStyle
import io.github.kryxion.accdeck.ui.components.SoftToggle
import io.github.kryxion.accdeck.ui.theme.AccDeckMonoStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckRoundedStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckStatusColors
import io.github.kryxion.accdeck.ui.theme.LocalAccDeckColors

/**
 * 配置页（7 大浅色圆角块，块内不套框，滑杆范围与刻度严格对齐阶段 3A 原型 v2.2）。
 */
@Composable
fun ConfigScreen(
    state: AccDeckUiState,
    onUpdateDraft: ((ConfigDraft) -> ConfigDraft) -> Unit,
    onToggleTempControl: (Boolean) -> Unit,
    onSelectSingleSwitch: (String) -> Unit,
    onToggleMultiSwitch: (String) -> Unit,
    onSwitchBackToSingleMode: () -> Unit,
    onSaveSwitchRemark: (String, String) -> Unit,
    onReorderSwitches: (Int, Int) -> Unit,
    onOpenSwitchTest: () -> Unit,
    onSetTestPresence: (Boolean) -> Unit,
    onStartSwitchTest: () -> Unit,
    onAbortSwitchTest: () -> Unit,
    onCloseSwitchTest: () -> Unit,
    scrollState: ScrollState? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAccDeckColors.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val d = state.draft
    val invalid = state.draftValidation.invalidFields
    val caps = state.capabilities

    var showAllSwitchesModal by remember { mutableStateOf(false) }
    var advExpanded by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            focusManager.clearFocus(force = true)
            keyboardController?.hide()
        }
    }

    LaunchedEffect(advExpanded) {
        if (advExpanded && scrollState != null) {
            delay(250L)
            scrollState.animateScrollTo(
                value = scrollState.maxValue,
                animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    },
                )
            }
            .padding(top = 4.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. 电量阈值 + 电池闲置优先（常用区）
        ConfigGroupBlock {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Text(
                    text = stringResource(R.string.cfg_sec_capacity),
                    style = AccDeckRoundedStyle.copy(fontSize = 15.5.sp),
                    color = colors.textPrimary,
                )
                if (state.accVersionLabel.isNotEmpty()) {
                    Text(
                        text = "ACC ${state.accVersionLabel}",
                        style = AccDeckMonoStyle.copy(fontSize = 11.5.sp),
                        color = colors.textMuted,
                    )
                }
            }

            DualParamControl(
                label = stringResource(R.string.cfg_pc_label),
                paramKey = "pc",
                value = d.pc,
                unit = "%",
                trackMin = 0,
                trackMax = 100,
                dragMin = 40,
                dragMax = 100,
                isInvalid = ConfigDraftIssueField.PC in invalid,
                onValueChange = { v -> onUpdateDraft { it.copy(pc = v) } },
            )

            DualParamControl(
                label = stringResource(R.string.cfg_rc_label),
                paramKey = "rc",
                value = d.rc,
                unit = "%",
                trackMin = 0,
                trackMax = 100,
                dragMin = 10,
                dragMax = 95,
                isInvalid = ConfigDraftIssueField.RC in invalid,
                onValueChange = { v -> onUpdateDraft { it.copy(rc = v) } },
            )

            DualParamControl(
                label = stringResource(R.string.cfg_sc_label),
                paramKey = "sc",
                value = d.sc,
                unit = "%",
                trackMin = 0,
                trackMax = 100,
                dragMin = 0,
                dragMax = 20,
                isInvalid = ConfigDraftIssueField.SC in invalid,
                onValueChange = { v -> onUpdateDraft { it.copy(sc = v) } },
            )

            SoftHairline()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = stringResource(R.string.cfg_pbim_label),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = "pbim",
                        style = AccDeckMonoStyle.copy(fontSize = 10.5.sp),
                        color = colors.textMuted,
                    )
                }
                SoftToggle(
                    checked = d.idlePriority,
                    onCheckedChange = { checked ->
                        onUpdateDraft {
                            it.copy(
                                idlePriority = checked,
                                idlePriorityTouched = true,
                            )
                        }
                    },
                )
            }
        }

        // 2. 充电开关（常用区：仅自动模式 / 自选模式 + 右上内嵌锁定开关 + 查看全部 / 单开关测试）
        ConfigGroupBlock {
            val isAuto = d.swMode == SwitchSelectionMode.AUTO
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.cfg_sec_switch),
                    style = AccDeckRoundedStyle.copy(fontSize = 15.5.sp),
                    color = colors.textPrimary,
                )
                LockPillSwitch(
                    checked = if (isAuto) false else d.swLock,
                    lockedText = stringResource(R.string.cfg_switch_locked),
                    unlockedText = stringResource(R.string.cfg_switch_unlocked),
                    enabled = !isAuto,
                    onCheckedChange = { locked -> onUpdateDraft { it.copy(swLock = locked) } },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SwitchOptionRow(
                    title = stringResource(R.string.cfg_switch_auto),
                    summary = null,
                    selected = isAuto,
                    onClick = { onUpdateDraft { it.copy(swMode = SwitchSelectionMode.AUTO, swLock = false) } },
                )

                val customSummary = when (d.swMode) {
                    SwitchSelectionMode.SINGLE -> {
                        val item = state.switchList.firstOrNull { it.id == d.singleSwId }
                        when {
                            item != null && item.remark.isNotEmpty() -> "${item.remark} · ${item.id}"
                            d.singleSwId.isNotEmpty() -> d.singleSwId
                            else -> null
                        }
                    }
                    SwitchSelectionMode.MULTI -> stringResource(R.string.cfg_switch_multi_summary, d.multiSwIds.size)
                    SwitchSelectionMode.AUTO -> null
                }

                SwitchOptionRow(
                    title = stringResource(R.string.cfg_switch_custom),
                    summary = customSummary,
                    selected = !isAuto,
                    onClick = {
                        if (isAuto) {
                            val defaultId = d.singleSwId.ifEmpty { state.switchList.firstOrNull()?.id.orEmpty() }
                            if (defaultId.isNotEmpty()) {
                                onUpdateDraft { it.copy(swMode = SwitchSelectionMode.SINGLE, singleSwId = defaultId) }
                            }
                        }
                        showAllSwitchesModal = true
                    },
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                SoftPillButton(
                    onClick = { showAllSwitchesModal = true },
                    style = SoftPillStyle.SURFACE,
                    small = true,
                ) {
                    Text(
                        text = stringResource(R.string.cfg_switch_view_all),
                        style = AccDeckRoundedStyle.copy(fontSize = 12.sp),
                        color = colors.textPrimary,
                    )
                }
                SoftPillButton(
                    onClick = onOpenSwitchTest,
                    style = SoftPillStyle.SURFACE,
                    small = true,
                ) {
                    ShieldCheckIcon(tint = colors.textPrimary)
                    Text(
                        text = stringResource(R.string.cfg_switch_single_test),
                        style = AccDeckRoundedStyle.copy(fontSize = 12.sp),
                        color = colors.textPrimary,
                    )
                }
            }
        }

        // 3. 功率控制（mcc / mcv，均默认关闭）
        ConfigGroupBlock {
            Text(
                text = stringResource(R.string.cfg_sec_power),
                style = AccDeckRoundedStyle.copy(fontSize = 15.5.sp),
                color = colors.textPrimary,
            )

            DualParamControl(
                label = stringResource(R.string.cfg_mcc_label),
                paramKey = "mcc",
                value = d.mcc,
                unit = "mA",
                trackMin = 0,
                trackMax = 6000,
                dragMin = 500,
                dragMax = 6000,
                step = 100,
                wideInput = true,
                maxInputDigits = 5,
                isInvalid = ConfigDraftIssueField.MCC in invalid,
                enabledToggle = d.mccOn,
                offHintText = stringResource(R.string.cfg_unlimited),
                onToggleChange = { on -> onUpdateDraft { it.copy(mccOn = on) } },
                onValueChange = { v -> onUpdateDraft { it.copy(mcc = v) } },
            )

            SoftHairline()

            DualParamControl(
                label = stringResource(R.string.cfg_mcv_label),
                paramKey = "mcv",
                value = d.mcv,
                unit = "mV",
                trackMin = 3800,
                trackMax = 4600,
                dragMin = 3800,
                dragMax = 4600,
                step = 10,
                wideInput = true,
                isInvalid = ConfigDraftIssueField.MCV in invalid,
                enabledToggle = d.mcvOn,
                offHintText = stringResource(R.string.cfg_unlimited),
                onToggleChange = { on -> onUpdateDraft { it.copy(mcvOn = on) } },
                onValueChange = { v -> onUpdateDraft { it.copy(mcv = v) } },
            )
        }

        // 4. 温度控制（整块可开关，默认关闭；第 3 项随能力矩阵切换 mtp / rt）
        ConfigGroupBlock(spacing = 0.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.cfg_sec_temp),
                    style = AccDeckRoundedStyle.copy(fontSize = 15.5.sp),
                    color = colors.textPrimary,
                )
                SoftToggle(checked = d.tempOn, onCheckedChange = onToggleTempControl)
            }

            AnimatedVisibility(
                visible = d.tempOn,
                enter = expandVertically(tween(240, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(150)),
            ) {
                Column(
                    modifier = Modifier.padding(top = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    DualParamControl(
                        label = stringResource(R.string.cfg_ct_label),
                        paramKey = "ct",
                        value = d.ct,
                        unit = "°C",
                        trackMin = 30,
                        trackMax = 60,
                        dragMin = 30,
                        dragMax = 50,
                        isInvalid = ConfigDraftIssueField.CT in invalid,
                        onValueChange = { v -> onUpdateDraft { it.copy(ct = v) } },
                    )

                    DualParamControl(
                        label = stringResource(R.string.cfg_mt_label),
                        paramKey = "mt",
                        value = d.mt,
                        unit = "°C",
                        trackMin = 30,
                        trackMax = 60,
                        dragMin = 40,
                        dragMax = 60,
                        isInvalid = ConfigDraftIssueField.MT in invalid,
                        helperHintText = if (state.draftValidation.highMaxTempWarning) {
                            stringResource(R.string.cfg_mt_high_warn)
                        } else {
                            null
                        },
                        onValueChange = { v ->
                            onUpdateDraft { ConfigDraftMapper.updateMaxTempWithResumeLink(it, v) }
                        },
                    )

                    if (caps.supportsResumeTemp) {
                        DualParamControl(
                            label = stringResource(R.string.cfg_rt_label),
                            paramKey = "rt",
                            value = d.rt,
                            unit = "°C",
                            trackMin = 30,
                            trackMax = 60,
                            dragMin = 30,
                            dragMax = 59,
                            isInvalid = ConfigDraftIssueField.RT in invalid,
                            onValueChange = { v -> onUpdateDraft { it.copy(rt = v) } },
                        )
                    } else {
                        DualParamControl(
                            label = stringResource(R.string.cfg_mtp_label),
                            paramKey = "mtp",
                            value = d.mtp,
                            unit = "s",
                            trackMin = 0,
                            trackMax = 300,
                            dragMin = 10,
                            dragMax = 300,
                            step = 5,
                            isInvalid = ConfigDraftIssueField.MTP in invalid,
                            onValueChange = { v -> onUpdateDraft { it.copy(mtp = v) } },
                        )
                    }
                }
            }
        }

        // 5. 周期冷却（整块可开关，默认关闭）
        ConfigGroupBlock(spacing = 0.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.cfg_sec_cooldown),
                    style = AccDeckRoundedStyle.copy(fontSize = 15.5.sp),
                    color = colors.textPrimary,
                )
                SoftToggle(
                    checked = d.cooldownOn,
                    onCheckedChange = { on ->
                        onUpdateDraft { cur ->
                            if (on && cur.cc >= cur.pc) {
                                cur.copy(
                                    cooldownOn = true,
                                    cc = ConfigDraftMapper.defaultCooldownCapacityFor(cur.pc),
                                )
                            } else {
                                cur.copy(cooldownOn = on)
                            }
                        }
                    },
                )
            }

            AnimatedVisibility(
                visible = d.cooldownOn,
                enter = expandVertically(tween(240, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(150)),
            ) {
                Column(
                    modifier = Modifier.padding(top = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    DualParamControl(
                        label = stringResource(R.string.cfg_cc_label),
                        paramKey = "cc",
                        value = d.cc,
                        unit = "%",
                        trackMin = 0,
                        trackMax = 100,
                        dragMin = 20,
                        dragMax = 95,
                        isInvalid = ConfigDraftIssueField.CC in invalid,
                        helperHintText = if (state.draftValidation.cooldownAbovePauseWarning) {
                            stringResource(R.string.cfg_cc_above_pc_hint)
                        } else {
                            null
                        },
                        onValueChange = { v -> onUpdateDraft { it.copy(cc = v) } },
                    )
                    DualParamControl(
                        label = stringResource(R.string.cfg_cch_label),
                        paramKey = "cch",
                        value = d.cch,
                        unit = "s",
                        trackMin = 0,
                        trackMax = 300,
                        dragMin = 10,
                        dragMax = 300,
                        step = 5,
                        isInvalid = ConfigDraftIssueField.CCH in invalid,
                        onValueChange = { v -> onUpdateDraft { it.copy(cch = v) } },
                    )
                    DualParamControl(
                        label = stringResource(R.string.cfg_cp_label),
                        paramKey = "cp",
                        value = d.cp,
                        unit = "s",
                        trackMin = 0,
                        trackMax = 300,
                        dragMin = 10,
                        dragMax = 300,
                        step = 5,
                        isInvalid = ConfigDraftIssueField.CP in invalid,
                        onValueChange = { v -> onUpdateDraft { it.copy(cp = v) } },
                    )
                }
            }
        }

        // 6. 杂项设置（resetBattStats 三元组）
        ConfigGroupBlock {
            Text(
                text = stringResource(R.string.cfg_sec_misc),
                style = AccDeckRoundedStyle.copy(fontSize = 15.5.sp),
                color = colors.textPrimary,
            )

            InlineSwitchRow(
                label = stringResource(R.string.cfg_reset_pause),
                checked = d.resetPause,
                onCheckedChange = { on -> onUpdateDraft { it.copy(resetPause = on) } },
            )
            SoftHairline()
            InlineSwitchRow(
                label = stringResource(R.string.cfg_reset_unplug),
                checked = d.resetUnplug,
                onCheckedChange = { on -> onUpdateDraft { it.copy(resetUnplug = on) } },
            )
            if (caps.supportsResetBattStatsOnPlug || state.configSnapshot == null) {
                SoftHairline()
                InlineSwitchRow(
                    label = stringResource(R.string.cfg_reset_plug),
                    checked = d.resetPlug,
                    onCheckedChange = { on -> onUpdateDraft { it.copy(resetPlug = on) } },
                )
            }
        }

        // 7. 高级设置（默认收起：开机 / 插电脚本；间距内聚进 AnimatedVisibility 杜绝收起二段跳动）
        ConfigGroupBlock(spacing = 0.dp) {
            val chevRot by animateFloatAsState(
                targetValue = if (advExpanded) 180f else 0f,
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                label = "advChev",
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { advExpanded = !advExpanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.cfg_sec_advanced),
                    style = AccDeckRoundedStyle.copy(fontSize = 15.5.sp),
                    color = colors.textPrimary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = stringResource(R.string.cfg_adv_subtitle),
                        fontSize = 11.5.sp,
                        color = colors.textMuted,
                    )
                    ChevronDownIcon(
                        tint = colors.textSecondary,
                        modifier = Modifier
                            .size(16.dp)
                            .rotate(chevRot),
                    )
                }
            }

            AnimatedVisibility(
                visible = advExpanded,
                enter = expandVertically(tween(240, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(220, easing = FastOutSlowInEasing)) + fadeOut(tween(150)),
            ) {
                Column(
                    modifier = Modifier.padding(top = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp),
                ) {
                    SoftHairline()

                    ScriptInputField(
                        label = stringResource(R.string.cfg_apply_boot_label),
                        paramKey = "apply_on_boot",
                        value = d.applyBootText,
                        placeholder = stringResource(R.string.cfg_apply_boot_hint),
                        isInvalid = ConfigDraftIssueField.APPLY_BOOT in invalid,
                        onValueChange = { txt -> onUpdateDraft { it.copy(applyBootText = txt) } },
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.cfg_boot_exit_label),
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                        )
                        SoftToggle(
                            checked = d.bootExit,
                            onCheckedChange = { on -> onUpdateDraft { it.copy(bootExit = on) } },
                        )
                    }

                    SoftHairline()

                    ScriptInputField(
                        label = stringResource(R.string.cfg_apply_plug_label),
                        paramKey = "apply_on_plug",
                        value = d.applyPlugText,
                        placeholder = stringResource(R.string.cfg_apply_plug_hint),
                        isInvalid = ConfigDraftIssueField.APPLY_PLUG in invalid,
                        onValueChange = { txt -> onUpdateDraft { it.copy(applyPlugText = txt) } },
                    )

                    Text(
                        text = stringResource(R.string.cfg_script_whitelist_note),
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = colors.textSecondary,
                    )
                }
            }
        }
    }

    if (showAllSwitchesModal) {
        AllSwitchesModal(
            draft = d,
            switches = state.switchList,
            onSelectSingle = onSelectSingleSwitch,
            onToggleMulti = onToggleMultiSwitch,
            onSwitchBackToSingle = onSwitchBackToSingleMode,
            onSaveRemark = onSaveSwitchRemark,
            onReorder = onReorderSwitches,
            onDismiss = { showAllSwitchesModal = false },
        )
    }

    if (state.switchTestDialog.visible) {
        SingleSwitchTestBottomSheet(
            dialogState = state.switchTestDialog,
            telemetry = state.telemetry,
            onSetPresence = onSetTestPresence,
            onStart = onStartSwitchTest,
            onAbort = onAbortSwitchTest,
            onDismiss = onCloseSwitchTest,
        )
    }
}

@Composable
private fun ConfigGroupBlock(
    spacing: androidx.compose.ui.unit.Dp = 14.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalAccDeckColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(colors.bgSurface)
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

@Composable
private fun InlineSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LocalAccDeckColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f),
        )
        SoftToggle(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SwitchOptionRow(
    title: String,
    summary: String?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) Color.White.copy(alpha = 0.52f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .border(
                    width = 2.dp,
                    color = if (selected) colors.accentStroke else colors.iconInactive,
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(colors.accentStroke),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    style = AccDeckMonoStyle.copy(fontSize = 11.sp),
                    color = colors.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ScriptInputField(
    label: String,
    paramKey: String,
    value: String,
    placeholder: String,
    isInvalid: Boolean,
    onValueChange: (String) -> Unit,
) {
    val colors = LocalAccDeckColors.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(if (isInvalid) AccDeckStatusColors.Anomaly.bg else colors.bgSurfaceSoft)
                .border(
                    width = 1.5.dp,
                    color = if (isInvalid) AccDeckStatusColors.Anomaly.fg else Color.Transparent,
                    shape = RoundedCornerShape(14.dp),
                )
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            if (value.isEmpty()) {
                Text(
                    text = placeholder,
                    style = AccDeckMonoStyle.copy(fontSize = 11.5.sp),
                    color = colors.textMuted,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        keyboardController?.hide()
                    },
                ),
                textStyle = AccDeckMonoStyle.copy(
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = colors.textPrimary,
                ),
                cursorBrush = SolidColor(colors.accentStroke),
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/**
 * 全部充电开关悬浮窗（单击圆点单选 · 长按圆点多选 · 长按条目拖动排序 · 支持备注）。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AllSwitchesModal(
    draft: ConfigDraft,
    switches: List<SwitchDisplayItem>,
    onSelectSingle: (String) -> Unit,
    onToggleMulti: (String) -> Unit,
    onSwitchBackToSingle: () -> Unit,
    onSaveRemark: (String, String) -> Unit,
    onReorder: (Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val isMulti = draft.swMode == SwitchSelectionMode.MULTI
    var editingRemarkId by remember { mutableStateOf<String?>(null) }
    var remarkDraft by remember { mutableStateOf("") }

    var draggingIndex by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .shadow(20.dp, RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp))
                .background(colors.bgCanvas)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.cfg_modal_switches_title),
                    style = AccDeckRoundedStyle.copy(fontSize = 16.sp),
                    color = colors.textPrimary,
                )
                val modeLabel = when {
                    isMulti -> stringResource(R.string.cfg_modal_mode_multi_fmt, draft.multiSwIds.size)
                    draft.swMode == SwitchSelectionMode.AUTO -> stringResource(R.string.cfg_modal_mode_auto)
                    else -> stringResource(R.string.cfg_modal_mode_single)
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (isMulti) colors.accentSoft else colors.bgSurface)
                        .clickable(enabled = isMulti, onClick = onSwitchBackToSingle)
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = modeLabel,
                        style = AccDeckMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = if (isMulti) colors.onAccent else colors.textPrimary,
                    )
                }
            }

            Text(
                text = stringResource(R.string.cfg_modal_switches_hint),
                fontSize = 11.5.sp,
                color = colors.textSecondary,
            )

            if (switches.isEmpty()) {
                Text(
                    text = stringResource(R.string.cfg_modal_switches_empty),
                    fontSize = 12.sp,
                    color = colors.textMuted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(switches, key = { _, item -> item.id }) { idx, sw ->
                        val checked = if (isMulti) {
                            sw.id in draft.multiSwIds
                        } else {
                            draft.swMode == SwitchSelectionMode.SINGLE && draft.singleSwId == sw.id
                        }
                        val isDragging = draggingIndex == idx
                        val isEditing = editingRemarkId == sw.id

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .zIndex(if (isDragging) 10f else 0f)
                                .graphicsLayer {
                                    if (isDragging) {
                                        translationY = dragOffsetY
                                        scaleX = 1.02f
                                        scaleY = 1.02f
                                    }
                                }
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (checked || isDragging) colors.bgSurface else colors.bgSurfaceSoft)
                                .border(
                                    width = 1.5.dp,
                                    color = when {
                                        isDragging -> colors.accentStroke
                                        checked -> colors.accentPrimary
                                        else -> Color.Transparent
                                    },
                                    shape = RoundedCornerShape(16.dp),
                                )
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                // 左侧圆点区：单击单选 / 长按多选
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .combinedClickable(
                                            onClick = { onSelectSingle(sw.id) },
                                            onLongClick = { onToggleMulti(sw.id) },
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(if (isMulti) RoundedCornerShape(6.dp) else CircleShape)
                                            .background(if (isMulti && checked) colors.accentStroke else Color.Transparent)
                                            .border(
                                                width = 2.dp,
                                                color = if (checked) colors.accentStroke else colors.iconInactive,
                                                shape = if (isMulti) RoundedCornerShape(6.dp) else CircleShape,
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (checked && !isMulti) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(colors.accentStroke),
                                            )
                                        } else if (checked && isMulti) {
                                            CheckMarkIcon(tint = Color.White, modifier = Modifier.size(11.dp))
                                        }
                                    }
                                }

                                // 中间主体：长按拖动排序
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .pointerInput(sw.id, switches.size) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    draggingIndex = switches.indexOfFirst { it.id == sw.id }
                                                    dragOffsetY = 0f
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragOffsetY += dragAmount.y
                                                    val stepPx = 110f
                                                    if (dragOffsetY > stepPx && draggingIndex in 0 until switches.lastIndex) {
                                                        onReorder(draggingIndex, draggingIndex + 1)
                                                        draggingIndex += 1
                                                        dragOffsetY -= stepPx
                                                    } else if (dragOffsetY < -stepPx && draggingIndex > 0) {
                                                        onReorder(draggingIndex, draggingIndex - 1)
                                                        draggingIndex -= 1
                                                        dragOffsetY += stepPx
                                                    }
                                                },
                                                onDragEnd = {
                                                    draggingIndex = -1
                                                    dragOffsetY = 0f
                                                },
                                                onDragCancel = {
                                                    draggingIndex = -1
                                                    dragOffsetY = 0f
                                                },
                                            )
                                        },
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Text(
                                            text = sw.id,
                                            style = AccDeckMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                            color = colors.textPrimary,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        sw.capabilityTag?.let { tag ->
                                            val tagLabel = if (tag == SwitchCapabilityTag.IDLE_SUPPORTED) "[i]" else "[d]"
                                            val tagColor = if (tag == SwitchCapabilityTag.IDLE_SUPPORTED) {
                                                AccDeckStatusColors.Idle.fg
                                            } else {
                                                AccDeckStatusColors.Settling.fg
                                            }
                                            Text(
                                                text = tagLabel,
                                                style = AccDeckMonoStyle.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                                                color = tagColor,
                                            )
                                        }
                                    }
                                    if (sw.remark.isNotEmpty()) {
                                        Text(
                                            text = sw.remark,
                                            fontSize = 11.sp,
                                            color = colors.accentStroke,
                                        )
                                    }
                                }

                                // 右侧备注编辑笔
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.72f))
                                        .clickable {
                                            if (isEditing) {
                                                editingRemarkId = null
                                            } else {
                                                editingRemarkId = sw.id
                                                remarkDraft = sw.remark
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    EditPenIcon(tint = colors.textSecondary, modifier = Modifier.size(13.dp))
                                }
                            }

                            if (isEditing) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 32.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colors.bgCanvas)
                                            .border(1.dp, colors.accentPrimary, RoundedCornerShape(10.dp))
                                            .padding(horizontal = 9.dp, vertical = 6.dp),
                                    ) {
                                        if (remarkDraft.isEmpty()) {
                                            Text(
                                                text = stringResource(R.string.cfg_modal_remark_hint),
                                                fontSize = 11.5.sp,
                                                color = colors.textMuted,
                                            )
                                        }
                                        BasicTextField(
                                            value = remarkDraft,
                                            onValueChange = { remarkDraft = it },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                            keyboardActions = KeyboardActions(
                                                onDone = {
                                                    onSaveRemark(sw.id, remarkDraft)
                                                    editingRemarkId = null
                                                    focusManager.clearFocus()
                                                    keyboardController?.hide()
                                                },
                                            ),
                                            textStyle = androidx.compose.ui.text.TextStyle(
                                                fontSize = 11.5.sp,
                                                color = colors.textPrimary,
                                            ),
                                            cursorBrush = SolidColor(colors.accentStroke),
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                    SoftPillButton(
                                        onClick = {
                                            onSaveRemark(sw.id, remarkDraft)
                                            editingRemarkId = null
                                        },
                                        style = SoftPillStyle.SURFACE,
                                        small = true,
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 5.dp),
                                    ) {
                                        Text(
                                            text = stringResource(R.string.action_confirm),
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

            SoftPillButton(
                onClick = onDismiss,
                style = SoftPillStyle.PRIMARY,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.action_done),
                    style = AccDeckRoundedStyle.copy(fontSize = 13.sp),
                    color = colors.onAccent,
                )
            }
        }
    }
}

/**
 * 单开关安全测试底部弹窗（严格落实 ADR-0009 五重门禁）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SingleSwitchTestBottomSheet(
    dialogState: SwitchTestDialogState,
    telemetry: io.github.kryxion.accdeck.domain.model.BatteryTelemetry,
    onSetPresence: (Boolean) -> Unit,
    onStart: () -> Unit,
    onAbort: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val pluggedOk = SwitchTestGuardViolation.NOT_PLUGGED_IN !in dialogState.violations
    val batteryOk = SwitchTestGuardViolation.BATTERY_BELOW_50_PERCENT !in dialogState.violations
    val busyOrCancelling = dialogState.isRunning || dialogState.isCancelling
    val canStart = !busyOrCancelling && dialogState.userPresenceConfirmed && dialogState.violations.isEmpty()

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
                    text = stringResource(R.string.cfg_test_title),
                    style = AccDeckRoundedStyle.copy(fontSize = 17.sp),
                    color = colors.textPrimary,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.bgSurface)
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                ) {
                    Text(
                        text = "acc -t",
                        style = AccDeckMonoStyle.copy(fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold),
                        color = colors.textPrimary,
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.bgSurfaceSoft)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "acc -t ${dialogState.targetSpec.toRawSwitchExpression()}",
                    style = AccDeckMonoStyle.copy(fontSize = 12.sp),
                    color = colors.textPrimary,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val supplyDesc = if (telemetry.activeOnlineSupplies.isNotEmpty()) {
                    telemetry.activeOnlineSupplies.joinToString("/")
                } else {
                    if (pluggedOk) "online" else "offline"
                }
                GuardCheckItem(
                    passed = pluggedOk,
                    text = stringResource(R.string.cfg_test_guard_plugged_fmt, supplyDesc),
                )
                GuardCheckItem(
                    passed = batteryOk,
                    text = stringResource(R.string.cfg_test_guard_soc_fmt, telemetry.capacityPercent ?: 0),
                )
                GuardCheckItem(
                    passed = true,
                    text = stringResource(R.string.cfg_test_guard_backup),
                )
                GuardCheckItem(
                    passed = true,
                    text = stringResource(R.string.cfg_test_guard_timeout),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(AccDeckStatusColors.Settling.bg)
                    .clickable(enabled = !busyOrCancelling) {
                        onSetPresence(!dialogState.userPresenceConfirmed)
                    }
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Checkbox(
                    checked = dialogState.userPresenceConfirmed,
                    onCheckedChange = { if (!busyOrCancelling) onSetPresence(it) },
                    colors = CheckboxDefaults.colors(checkedColor = colors.accentStroke),
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(R.string.cfg_test_confirm_text),
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = colors.textPrimary,
                )
            }

            if (dialogState.isRunning || dialogState.statusText.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.bgSurface)
                        .padding(horizontal = 13.dp, vertical = 11.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = dialogState.statusText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                        )
                        Text(
                            text = "${dialogState.elapsedSeconds.toString().padStart(2, '0')}/90s",
                            style = AccDeckMonoStyle.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                            color = colors.textPrimary,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.55f)),
                    ) {
                        val frac = (dialogState.elapsedSeconds / 90f).coerceIn(0f, 1f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(AccDeckStatusColors.Idle.liqBottom),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = dialogState.hintText,
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                            modifier = Modifier.weight(1f),
                        )
                        if (dialogState.isRunning) {
                            Spacer(modifier = Modifier.width(8.dp))
                            SoftPillButton(
                                onClick = onAbort,
                                style = SoftPillStyle.SURFACE,
                                enabled = !dialogState.isCancelling,
                                small = true,
                                contentPadding = PaddingValues(horizontal = 11.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    text = stringResource(
                                        if (dialogState.isCancelling) {
                                            R.string.cfg_test_aborting
                                        } else {
                                            R.string.cfg_test_abort
                                        },
                                    ),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (dialogState.isCancelling) colors.textMuted else colors.textPrimary,
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SoftPillButton(
                    onClick = onDismiss,
                    style = SoftPillStyle.SURFACE,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = stringResource(R.string.action_close),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                }
                SoftPillButton(
                    onClick = onStart,
                    style = SoftPillStyle.PRIMARY,
                    enabled = canStart,
                    modifier = Modifier.weight(1.4f),
                ) {
                    Text(
                        text = stringResource(R.string.cfg_test_start),
                        style = AccDeckRoundedStyle.copy(fontSize = 13.sp),
                        color = colors.onAccent,
                    )
                }
            }
        }
    }
}

@Composable
private fun GuardCheckItem(
    passed: Boolean,
    text: String,
) {
    val colors = LocalAccDeckColors.current
    val bg = if (passed) AccDeckStatusColors.Charging.bg else AccDeckStatusColors.Anomaly.bg
    val fg = if (passed) AccDeckStatusColors.Charging.fg else AccDeckStatusColors.Anomaly.fg
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            if (passed) {
                CheckMarkIcon(tint = fg, modifier = Modifier.size(11.dp))
            } else {
                Text(text = "!", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = fg)
            }
        }
        Text(
            text = text,
            fontSize = 12.sp,
            color = if (passed) colors.textPrimary else AccDeckStatusColors.Anomaly.fg,
        )
    }
}
