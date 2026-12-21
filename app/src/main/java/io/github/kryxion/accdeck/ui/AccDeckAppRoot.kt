package io.github.kryxion.accdeck.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.kryxion.accdeck.R
import io.github.kryxion.accdeck.ui.components.AccDeckNavTab
import io.github.kryxion.accdeck.ui.components.BottomFloatBar
import io.github.kryxion.accdeck.ui.components.BrandLockupIcon
import io.github.kryxion.accdeck.ui.components.EditPenIcon
import io.github.kryxion.accdeck.ui.components.FloatingCapsuleNavBar
import io.github.kryxion.accdeck.ui.components.PaletteIcon
import io.github.kryxion.accdeck.ui.components.SoftPillButton
import io.github.kryxion.accdeck.ui.components.SoftPillStyle
import io.github.kryxion.accdeck.ui.components.SoftToastOverlay
import io.github.kryxion.accdeck.ui.screens.ACC_OFFICIAL_REPO_URL
import io.github.kryxion.accdeck.ui.screens.ConfigScreen
import io.github.kryxion.accdeck.ui.screens.HomeScreen
import io.github.kryxion.accdeck.ui.screens.LogsScreen
import io.github.kryxion.accdeck.ui.screens.OnboardingGateView
import io.github.kryxion.accdeck.ui.screens.SettingsScreen
import io.github.kryxion.accdeck.ui.theme.AccDeckRoundedStyle
import io.github.kryxion.accdeck.ui.theme.AccDeckTheme
import io.github.kryxion.accdeck.ui.theme.LocalAccDeckColors
import java.util.Locale

@Composable
fun AccDeckAppRoot(
    viewModel: AccDeckAppViewModel,
) {
    val state by viewModel.uiState.collectAsState()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val logsExportEmptyMsg = stringResource(R.string.logs_export_empty)
    val logsExportReadyMsg = stringResource(R.string.logs_export_ready)
    val logsExportChooserTitle = stringResource(R.string.logs_export_chooser)
    val logsEntryCopiedMsg = stringResource(R.string.logs_entry_copied)
    val homeScrollState = rememberScrollState()
    val configScrollState = rememberScrollState()
    val settingsScrollState = rememberScrollState()

    // 切换底部 Tab 时统一收起输入框焦点与软键盘
    LaunchedEffect(state.activeTab) {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.onForegroundChanged(true)
                Lifecycle.Event.ON_STOP -> viewModel.onForegroundChanged(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var currentLangTag by remember {
        val appLocales = AppCompatDelegate.getApplicationLocales()
        val initial = if (!appLocales.isEmpty) {
            appLocales.toLanguageTags()
        } else {
            Locale.getDefault().toLanguageTag()
        }
        mutableStateOf(initial)
    }

    AccDeckTheme(
        themeId = state.preferences.selectedThemeId,
        customPalette = state.preferences.customPalette,
    ) {
        val colors = LocalAccDeckColors.current
        val isReady = state.gate is AppGateState.Ready

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bgCanvas),
        ) {
            // 右上角柔和装饰光晕（对齐原型 .phone-frame::before）
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = 200.dp.toPx()
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(colors.bgSurface.copy(alpha = 0.72f), Color.Transparent),
                        center = Offset(size.width - 10.dp.toPx(), 10.dp.toPx()),
                        radius = radius,
                    ),
                    radius = radius,
                    center = Offset(size.width - 10.dp.toPx(), 10.dp.toPx()),
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
            ) {
                // 统一精简顶栏
                AccDeckHeader(
                    state = state,
                    isReady = isReady,
                    onQuickTheme = viewModel::cycleQuickTheme,
                    onToggleOrganize = viewModel::toggleOrganizeHome,
                    onDiscardConfig = viewModel::discardConfigChanges,
                    onSaveConfig = viewModel::saveConfigChanges,
                )

                // 主内容视口
                if (!isReady) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp),
                    ) {
                        OnboardingGateView(
                            gate = state.gate,
                            onRequestRoot = viewModel::requestRootPermission,
                            onRecheck = { viewModel.recheckEnvironment(userTriggered = true) },
                            onOpenAccRepo = {
                                openExternalUrlWithFallback(
                                    context = context,
                                    url = ACC_OFFICIAL_REPO_URL,
                                    onFeedback = viewModel::showToast,
                                )
                            },
                        )
                    }
                } else if (state.activeTab == AccDeckNavTab.LOGS) {
                    // 日志页内部滚动 + 底部状态栏固定贴底（避开悬浮底栏）
                    LogsScreen(
                        state = state,
                        onSelectFilter = viewModel::setLogFilter,
                        onTogglePause = viewModel::toggleLogPause,
                        onClearLogs = viewModel::clearLogs,
                        onExportLogs = {
                            val text = viewModel.buildSanitizedLogExportText()
                            if (text.isBlank()) {
                                viewModel.showToast(logsExportEmptyMsg)
                            } else {
                                shareSanitizedLogs(context, text, logsExportChooserTitle)
                                viewModel.showToast(logsExportReadyMsg)
                            }
                        },
                        onCopyLogEntry = { entry ->
                            val formatted = "${entry.timestamp} [${entry.level.name}] ${entry.message}"
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            clipboard?.setPrimaryClip(ClipData.newPlainText("AccDeck Log", formatted))
                            viewModel.showToast(logsEntryCopiedMsg)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 104.dp),
                    )
                } else {
                    val activeScrollState = when (state.activeTab) {
                        AccDeckNavTab.HOME -> homeScrollState
                        AccDeckNavTab.CONFIG -> configScrollState
                        AccDeckNavTab.SETTINGS -> settingsScrollState
                        AccDeckNavTab.LOGS -> homeScrollState
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .pointerInput(state.activeTab) {
                                detectTapGestures(
                                    onTap = {
                                        focusManager.clearFocus()
                                        keyboardController?.hide()
                                    },
                                )
                            }
                            .verticalScroll(activeScrollState)
                            .navigationBarsPadding()
                            .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 114.dp),
                    ) {
                        when (state.activeTab) {
                            AccDeckNavTab.HOME -> HomeScreen(
                                state = state,
                                onToggleDaemon = viewModel::toggleDaemon,
                                onDaemonLongPressHint = viewModel::showDaemonLongPressHint,
                                onActivateChargeOnce = viewModel::activateChargeOnce,
                                onCancelChargeOnce = viewModel::cancelChargeOnce,
                                onSetSlotVisibility = viewModel::setHomeSlotVisibility,
                                onResetLayout = viewModel::resetHomeLayout,
                            )

                            AccDeckNavTab.CONFIG -> ConfigScreen(
                                state = state,
                                onUpdateDraft = viewModel::updateDraft,
                                onToggleTempControl = viewModel::toggleTempControl,
                                onSelectSingleSwitch = viewModel::selectSingleSwitch,
                                onToggleMultiSwitch = viewModel::toggleMultiSwitch,
                                onSwitchBackToSingleMode = viewModel::switchBackToSingleMode,
                                onSaveSwitchRemark = viewModel::saveSwitchRemark,
                                onReorderSwitches = viewModel::reorderSwitches,
                                onOpenSwitchTest = viewModel::openSingleSwitchTestDialog,
                                onSetTestPresence = viewModel::setSwitchTestPresenceConfirmed,
                                onStartSwitchTest = viewModel::startSingleSwitchTest,
                                onAbortSwitchTest = viewModel::abortSingleSwitchTest,
                                onCloseSwitchTest = viewModel::closeSingleSwitchTestDialog,
                                scrollState = configScrollState,
                            )

                            AccDeckNavTab.SETTINGS -> SettingsScreen(
                                state = state,
                                currentLangTag = currentLangTag,
                                onSelectTheme = { viewModel.selectTheme(it) },
                                onUpdateCustomPalette = viewModel::updateCustomPalette,
                                onManualBackup = viewModel::triggerManualBackup,
                                onOpenRestoreList = viewModel::openRestoreBackupDialog,
                                onRestoreBackup = viewModel::restoreBackup,
                                onDeleteBackup = viewModel::deleteBackup,
                                onCloseRestoreList = viewModel::closeRestoreBackupDialog,
                                onSelectLanguage = { tag ->
                                    currentLangTag = tag
                                    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
                                },
                                onOpenExternalUrl = { url ->
                                    openExternalUrlWithFallback(context, url, viewModel::showToast)
                                },
                                scrollState = settingsScrollState,
                            )

                            AccDeckNavTab.LOGS -> Unit
                        }
                    }
                }
            }

            // 底部悬浮校验与事务三态条（绝不挤压页面内容）
            BottomFloatBar(
                state = if (isReady) state.floatBar else null,
                bottomOffset = 104.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )

            // 4 栏底部悬浮胶囊导航（引导态自动隐藏）
            AnimatedVisibility(
                visible = isReady,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.BottomCenter),
            ) {
                FloatingCapsuleNavBar(
                    activeTab = state.activeTab,
                    hasUnsavedConfig = state.isConfigDirty,
                    onSelectTab = viewModel::selectTab,
                )
            }

            // 底部轻提示 Toast
            SoftToastOverlay(
                message = state.toastMessage,
                bottomOffset = if (isReady) 104.dp else 32.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding(),
            )
        }
    }
}

@Composable
private fun AccDeckHeader(
    state: AccDeckUiState,
    isReady: Boolean,
    onQuickTheme: () -> Unit,
    onToggleOrganize: () -> Unit,
    onDiscardConfig: () -> Unit,
    onSaveConfig: () -> Unit,
) {
    val colors = LocalAccDeckColors.current
    val title = if (!isReady) {
        stringResource(R.string.app_name)
    } else {
        when (state.activeTab) {
            AccDeckNavTab.HOME -> stringResource(R.string.app_name)
            AccDeckNavTab.CONFIG -> stringResource(R.string.header_config)
            AccDeckNavTab.LOGS -> stringResource(R.string.header_logs)
            AccDeckNavTab.SETTINGS -> stringResource(R.string.header_settings)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .padding(horizontal = 24.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            BrandLockupIcon()
            Text(
                text = title,
                style = AccDeckRoundedStyle.copy(fontSize = 21.sp, letterSpacing = (-0.4).sp),
                color = colors.textPrimary,
            )
        }

        // 首页右上角：调色盘快切 + 编辑整理
        if (isReady && state.activeTab == AccDeckNavTab.HOME) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!state.organizingHome) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onQuickTheme),
                        contentAlignment = Alignment.Center,
                    ) {
                        PaletteIcon(tint = colors.textSecondary)
                    }
                }
                Box(
                    modifier = Modifier
                        .height(36.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (state.organizingHome) colors.accentPrimary else Color.Transparent)
                        .clickable(onClick = onToggleOrganize)
                        .padding(horizontal = if (state.organizingHome) 14.dp else 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (state.organizingHome) {
                        Text(
                            text = stringResource(R.string.action_done),
                            style = AccDeckRoundedStyle.copy(fontSize = 13.sp),
                            color = colors.onAccent,
                        )
                    } else {
                        EditPenIcon(tint = colors.textSecondary)
                    }
                }
            }
        }

        // 配置页右上角：未保存改动时浮现「撤销 / 保存」，零挤压
        if (isReady && state.activeTab == AccDeckNavTab.CONFIG && state.isConfigDirty && !state.txBusy) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                SoftPillButton(
                    onClick = onDiscardConfig,
                    style = SoftPillStyle.SURFACE,
                    small = true,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_discard),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                }
                SoftPillButton(
                    onClick = onSaveConfig,
                    style = SoftPillStyle.PRIMARY,
                    small = true,
                    enabled = state.draftValidation.isValid,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.action_save),
                        style = AccDeckRoundedStyle.copy(fontSize = 12.sp),
                        color = colors.onAccent,
                    )
                }
            }
        }
    }
}

private fun openExternalUrlWithFallback(
    context: Context,
    url: String,
    onFeedback: (String) -> Unit,
) {
    val opened = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }.isSuccess
    if (!opened) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("AccDeck Link", url))
        onFeedback(context.getString(R.string.link_copied_fallback_fmt, url))
    }
}

private fun shareSanitizedLogs(context: Context, content: String, chooserTitle: String) {
    val sendIntent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, "AccDeck Sanitized Logs")
        putExtra(Intent.EXTRA_TEXT, content)
    }
    runCatching {
        context.startActivity(
            Intent.createChooser(sendIntent, chooserTitle)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
