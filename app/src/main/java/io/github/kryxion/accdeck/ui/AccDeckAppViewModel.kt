package io.github.kryxion.accdeck.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.github.kryxion.accdeck.data.AccRepository
import io.github.kryxion.accdeck.data.DaemonControlResult
import io.github.kryxion.accdeck.data.acc.ConfigBackupEntry
import io.github.kryxion.accdeck.data.acc.ConfigRestoreResult
import io.github.kryxion.accdeck.data.acc.ConfigWriteResult
import io.github.kryxion.accdeck.data.acc.SingleSwitchTestResult
import io.github.kryxion.accdeck.data.acc.SwitchTestGuardViolation
import io.github.kryxion.accdeck.data.local.AccDeckPreferences
import io.github.kryxion.accdeck.data.local.CustomPaletteColors
import io.github.kryxion.accdeck.data.local.PreferencesRepository
import io.github.kryxion.accdeck.data.local.SavedTempControlDefaults
import io.github.kryxion.accdeck.domain.IdleBypassEvaluator
import io.github.kryxion.accdeck.domain.IdleEvaluation
import io.github.kryxion.accdeck.domain.PowerSemanticState
import io.github.kryxion.accdeck.domain.model.AccCapabilities
import io.github.kryxion.accdeck.domain.model.AccConfigSnapshot
import io.github.kryxion.accdeck.domain.model.AccInstallation
import io.github.kryxion.accdeck.domain.model.AccLocateResult
import io.github.kryxion.accdeck.domain.model.BatteryTelemetry
import io.github.kryxion.accdeck.domain.model.ChargingSwitchSpec
import io.github.kryxion.accdeck.domain.model.SwitchCatalog
import io.github.kryxion.accdeck.ui.components.AccDeckNavTab
import io.github.kryxion.accdeck.ui.components.FloatBarState
import io.github.kryxion.accdeck.ui.components.FloatBarType
import io.github.kryxion.accdeck.ui.theme.AccDeckThemeRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface AppGateState {
    data object Checking : AppGateState
    data object NoRoot : AppGateState
    data object NoAcc : AppGateState
    data class LowAcc(val currentVersion: String) : AppGateState
    data class Ready(val installation: AccInstallation) : AppGateState
}

enum class HomeVisualState {
    IDLE,
    SETTLING,
    CHARGING,
    DISCHARGING,
    ANOMALY_BYPASS,
    ACCD_STOPPED,
}

enum class LogLevel { INFO, OK, WARN, ERR }

enum class LogFilter { ALL, INFO, WARN, ERR }

data class AppLogEntry(
    val id: Long,
    val timestamp: String,
    val level: LogLevel,
    val message: String,
)

data class SwitchTestDialogState(
    val visible: Boolean = false,
    val targetSpec: ChargingSwitchSpec = ChargingSwitchSpec(),
    val userPresenceConfirmed: Boolean = false,
    val violations: List<SwitchTestGuardViolation> = emptyList(),
    val isRunning: Boolean = false,
    val isCancelling: Boolean = false,
    val elapsedSeconds: Int = 0,
    val statusText: String = "",
    val hintText: String = "",
)

data class RestoreDialogState(
    val visible: Boolean = false,
    val loading: Boolean = false,
    val entries: List<ConfigBackupEntry> = emptyList(),
    val restoringFileName: String? = null,
    val deletingFileName: String? = null,
)

data class AccDeckUiState(
    val gate: AppGateState = AppGateState.Checking,
    val activeTab: AccDeckNavTab = AccDeckNavTab.HOME,
    val preferences: AccDeckPreferences = AccDeckPreferences(),
    val isForeground: Boolean = true,

    // 首页状态
    val organizingHome: Boolean = false,
    val telemetry: BatteryTelemetry = BatteryTelemetry(),
    val idleEvaluation: IdleEvaluation? = null,
    val daemonRunning: Boolean = true,
    val daemonBusy: Boolean = false,
    val daemonPendingTarget: Boolean? = null,
    val homeVisualState: HomeVisualState = HomeVisualState.IDLE,
    val showBypassCompletionRing: Boolean = false,
    val onceTargetPercent: Int? = null,
    val chargeOnceBusy: Boolean = false,
    val chargeOncePendingTarget: Int? = null,
    val accdHintShown: Boolean = false,

    // 配置页状态
    val configSnapshot: AccConfigSnapshot? = null,
    val savedDraft: ConfigDraft = ConfigDraft(),
    val draft: ConfigDraft = ConfigDraft(),
    val draftValidation: ConfigDraftValidation = ConfigDraftValidation(),
    val switchCatalog: SwitchCatalog = SwitchCatalog(emptyList(), emptyList(), false),
    val switchList: List<SwitchDisplayItem> = emptyList(),
    val txBusy: Boolean = false,
    val floatBar: FloatBarState? = null,
    val switchTestDialog: SwitchTestDialogState = SwitchTestDialogState(),

    // 日志页状态
    val logs: List<AppLogEntry> = emptyList(),
    val logFilter: LogFilter = LogFilter.ALL,
    val logPaused: Boolean = false,
    val logStreamActive: Boolean = false,

    // 设置页还原弹窗 & 全局 Toast
    val restoreDialog: RestoreDialogState = RestoreDialogState(),
    val toastMessage: String? = null,
) {
    val isConfigDirty: Boolean
        get() = draft != savedDraft

    val capabilities: AccCapabilities
        get() = configSnapshot?.capabilities ?: AccCapabilities()

    val accVersionLabel: String
        get() = (gate as? AppGateState.Ready)?.installation?.version?.versionName.orEmpty()
}

class AccDeckAppViewModel(
    private val repository: AccRepository,
    private val preferencesRepository: PreferencesRepository,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val pollIntervalMs: Long = 2_000L,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {

    private val _uiState = MutableStateFlow(AccDeckUiState())
    val uiState: StateFlow<AccDeckUiState> = _uiState.asStateFlow()

    private val evaluator = IdleBypassEvaluator()
    private var pollJob: Job? = null
    private var logStreamJob: Job? = null
    private var switchTestJob: Job? = null
    private var switchTestTimerJob: Job? = null
    private var toastJob: Job? = null
    private var floatBarJob: Job? = null
    private var ringFadeJob: Job? = null
    private var logIdSeq = 0L

    init {
        observePreferences()
        recheckEnvironment()
    }

    private fun observePreferences() {
        viewModelScope.launch {
            preferencesRepository.preferences.collect { prefs ->
                evaluator.updateConfig(prefs.toIdleEvaluatorConfig())
                _uiState.update { cur ->
                    val rebuiltSwitches = ConfigDraftMapper.buildSwitchDisplayList(
                        catalog = cur.switchCatalog,
                        currentSwitch = cur.configSnapshot?.chargingSwitch ?: ChargingSwitchSpec(),
                        savedOrder = prefs.switchOrder,
                        savedRemarks = prefs.switchRemarks,
                    )
                    cur.copy(
                        preferences = prefs,
                        switchList = rebuiltSwitches,
                    )
                }
            }
        }
    }

    // =========================================================================
    // 1. 环境探测与三种引导态
    // =========================================================================

    fun recheckEnvironment(userTriggered: Boolean = false) {
        viewModelScope.launch(ioDispatcher) {
            _uiState.update { it.copy(gate = AppGateState.Checking) }
            when (val result = repository.locateAcc()) {
                is AccLocateResult.RootUnavailable -> {
                    stopPolling()
                    stopLogStream()
                    _uiState.update { it.copy(gate = AppGateState.NoRoot) }
                    if (userTriggered) {
                        showToast("尚未获得 Root 权限，请在管理器中授权")
                    }
                }

                is AccLocateResult.NotInstalled -> {
                    stopPolling()
                    stopLogStream()
                    _uiState.update { it.copy(gate = AppGateState.NoAcc) }
                    if (userTriggered) {
                        showToast("未检测到 ACC 模块，请安装后重试")
                    }
                }

                is AccLocateResult.UnsupportedVersion -> {
                    stopPolling()
                    stopLogStream()
                    _uiState.update { it.copy(gate = AppGateState.LowAcc(result.version.versionName)) }
                    if (userTriggered) {
                        showToast("当前 ACC ${result.version.versionName} 低于最低要求")
                    }
                }

                is AccLocateResult.VersionParseError -> {
                    stopPolling()
                    stopLogStream()
                    _uiState.update { it.copy(gate = AppGateState.LowAcc("Unknown")) }
                    appendLog(LogLevel.ERR, "AccLocator 版本解析失败: ${result.rawOutput}")
                }

                is AccLocateResult.Found -> {
                    val install = result.installation
                    _uiState.update { it.copy(gate = AppGateState.Ready(install)) }
                    appendLog(
                        LogLevel.OK,
                        "AccLocator 命中 ${install.binaryPath} (${install.version.versionName})",
                    )
                    if (userTriggered) {
                        showToast("已检测到 ACC ${install.version.versionName}")
                    }
                    loadInitialAccData(install)
                    syncForegroundTasks()
                }
            }
        }
    }

    fun requestRootPermission() {
        viewModelScope.launch(ioDispatcher) {
            val granted = runCatching { repository.requestRootAccess() }.getOrDefault(false)
            if (granted) {
                showToast("Root 权限已就绪，正在检测 ACC...")
                recheckEnvironment(userTriggered = false)
            } else {
                showToast("当前管理器不支持弹窗，请前往管理器手动勾选 AccDeck")
            }
        }
    }

    private suspend fun loadInitialAccData(installation: AccInstallation) {
        val snapshot = repository.readConfig(installation)
        val catalog = repository.loadSwitchCatalog(installation)
        if (!catalog.hasWorkingSwitchesLog) {
            appendLog(
                LogLevel.WARN,
                "working-switches.log 不存在 (${installation.version.versionName})，已降级展示候选开关",
            )
        }
        val prefs = _uiState.value.preferences
        val switchItems = ConfigDraftMapper.buildSwitchDisplayList(
            catalog = catalog,
            currentSwitch = snapshot?.chargingSwitch ?: ChargingSwitchSpec(),
            savedOrder = prefs.switchOrder,
            savedRemarks = prefs.switchRemarks,
        )
        val draft = if (snapshot != null) {
            ConfigDraftMapper.fromSnapshot(snapshot, prefs.savedTempControl)
        } else {
            ConfigDraft()
        }
        val validation = ConfigDraftMapper.validate(
            draft,
            snapshot?.capabilities ?: AccCapabilities(),
        )

        _uiState.update { cur ->
            cur.copy(
                configSnapshot = snapshot,
                savedDraft = draft,
                draft = draft,
                draftValidation = validation,
                switchCatalog = catalog,
                switchList = switchItems,
            )
        }
        pollOnce(installation)
    }

    // =========================================================================
    // 2. 前后台生命周期、2s 实时轮询与 30s 稳态收敛
    // =========================================================================

    fun onForegroundChanged(isForeground: Boolean) {
        _uiState.update { it.copy(isForeground = isForeground) }
        syncForegroundTasks()
    }

    private fun syncForegroundTasks() {
        val state = _uiState.value
        val ready = state.gate as? AppGateState.Ready
        if (ready == null || !state.isForeground) {
            stopPolling()
            stopLogStream()
            return
        }
        startPolling(ready.installation)
        if (state.activeTab == AccDeckNavTab.LOGS && !state.logPaused) {
            startLogStream(ready.installation)
        } else {
            stopLogStream()
        }
    }

    private fun startPolling(installation: AccInstallation) {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch(ioDispatcher) {
            while (isActive) {
                pollOnce(installation)
                delay(pollIntervalMs)
            }
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    internal suspend fun pollOnce(installation: AccInstallation) {
        val sample = runCatching { repository.pollTelemetryAndDaemon(installation) }.getOrNull() ?: return
        val prevVisual = _uiState.value.homeVisualState

        // 单次充至目标电量生效判定：拔线或已充至目标电量后自动清除；未达目标且插电运行中时直接展示单次充至态，不触发 30s 旁路检测
        val currentOnce = _uiState.value.onceTargetPercent
        val reachedOnceTarget = currentOnce != null &&
            sample.telemetry.capacityPercent != null &&
            sample.telemetry.capacityPercent >= currentOnce
        val updatedOnce = if (currentOnce != null && (!sample.telemetry.isExternalPowerOnline || reachedOnceTarget)) {
            null
        } else {
            currentOnce
        }
        val activeChargeOnce = updatedOnce != null &&
            sample.daemonRunning &&
            sample.telemetry.isExternalPowerOnline

        val evaluation = if (activeChargeOnce) {
            evaluator.reset()
            null
        } else {
            evaluator.evaluate(sample.telemetry, clockMs())
        }

        val nextVisual = when {
            !sample.daemonRunning -> HomeVisualState.ACCD_STOPPED
            activeChargeOnce -> HomeVisualState.CHARGING
            evaluation == null -> HomeVisualState.DISCHARGING
            evaluation.state == PowerSemanticState.PAUSED_DISCHARGING -> HomeVisualState.ANOMALY_BYPASS
            evaluation.state == PowerSemanticState.SETTLING -> HomeVisualState.SETTLING
            evaluation.state == PowerSemanticState.TRUE_BYPASS_IDLE ||
                evaluation.state == PowerSemanticState.FULL -> HomeVisualState.IDLE
            evaluation.state == PowerSemanticState.CHARGING -> HomeVisualState.CHARGING
            else -> HomeVisualState.DISCHARGING
        }

        val justConvergedToIdle = prevVisual == HomeVisualState.SETTLING && nextVisual == HomeVisualState.IDLE
        if (justConvergedToIdle && evaluation != null) {
            appendLog(LogLevel.OK, "IdleBypassEvaluator: ${evaluation.evidenceSummary}")
            triggerBypassCompletionRing()
        }

        _uiState.update { cur ->
            val updatedTestDialog = if (cur.switchTestDialog.visible) {
                cur.switchTestDialog.copy(
                    violations = repository.checkSingleSwitchGuards(
                        installation = installation,
                        spec = cur.switchTestDialog.targetSpec,
                        telemetry = sample.telemetry,
                        userPresenceConfirmed = cur.switchTestDialog.userPresenceConfirmed,
                    ),
                )
            } else {
                cur.switchTestDialog
            }

            cur.copy(
                telemetry = sample.telemetry,
                idleEvaluation = evaluation,
                daemonRunning = sample.daemonRunning,
                homeVisualState = nextVisual,
                onceTargetPercent = updatedOnce,
                switchTestDialog = updatedTestDialog,
            )
        }
    }

    private fun triggerBypassCompletionRing() {
        ringFadeJob?.cancel()
        _uiState.update { it.copy(showBypassCompletionRing = true) }
        ringFadeJob = viewModelScope.launch {
            delay(1_500L)
            _uiState.update { it.copy(showBypassCompletionRing = false) }
        }
    }

    // =========================================================================
    // 3. 底部导航切换 & 未保存草稿提醒
    // =========================================================================

    fun selectTab(nextTab: AccDeckNavTab) {
        val cur = _uiState.value
        if (cur.activeTab == nextTab) return

        // 切离配置页且有未保存改动时保留草稿并轻弹提醒
        if (cur.activeTab == AccDeckNavTab.CONFIG && cur.isConfigDirty && !cur.txBusy) {
            showToast("配置尚未保存，已为你保留草稿")
        }

        _uiState.update { state ->
            state.copy(
                activeTab = nextTab,
                organizingHome = if (state.activeTab == AccDeckNavTab.HOME) false else state.organizingHome,
                floatBar = if (nextTab != AccDeckNavTab.CONFIG && !state.txBusy) null else state.floatBar,
            )
        }

        if (nextTab == AccDeckNavTab.CONFIG) {
            revalidateDraftAndUpdateFloatBar()
        }
        syncForegroundTasks()
    }

    // =========================================================================
    // 4. 首页操作：主题快切、整理模式、accd 启停、单次充至
    // =========================================================================

    fun cycleQuickTheme() {
        val currentId = _uiState.value.preferences.selectedThemeId
        val nextId = AccDeckThemeRegistry.nextQuickCycleThemeId(currentId)
        selectTheme(nextId)
    }

    fun selectTheme(themeId: String, silent: Boolean = false) {
        viewModelScope.launch {
            preferencesRepository.setSelectedThemeId(themeId)
        }
        if (!silent) {
            val label = when (themeId) {
                AccDeckThemeRegistry.THEME_PEACH -> "蜜桃奶油"
                AccDeckThemeRegistry.THEME_SAKURA -> "樱花奶冻"
                AccDeckThemeRegistry.THEME_CARAMEL -> "焦糖奶茶"
                AccDeckThemeRegistry.THEME_DYNAMIC -> "动态取色"
                AccDeckThemeRegistry.THEME_CUSTOM -> "自定义主题"
                else -> themeId
            }
            showToast("已切换主题：$label")
        }
    }

    fun updateCustomPalette(palette: CustomPaletteColors) {
        viewModelScope.launch {
            preferencesRepository.setCustomPalette(palette)
            preferencesRepository.setSelectedThemeId(AccDeckThemeRegistry.THEME_CUSTOM)
        }
    }

    fun toggleOrganizeHome() {
        val next = !_uiState.value.organizingHome
        _uiState.update { it.copy(organizingHome = next) }
        showToast(if (next) "已进入整理模式：可切换首页模块显隐" else "已保存首页显示布局")
    }

    fun setHomeSlotVisibility(showTelemetry: Boolean? = null, showQuickOnce: Boolean? = null) {
        viewModelScope.launch {
            preferencesRepository.setHomeSlotVisibility(
                showTelemetryRow = showTelemetry,
                showQuickOnce = showQuickOnce,
            )
        }
    }

    fun resetHomeLayout() {
        viewModelScope.launch {
            preferencesRepository.setHomeSlotVisibility(showTelemetryRow = true, showQuickOnce = true)
        }
        showToast("已恢复显示全部首页模块")
    }

    fun toggleDaemon(targetOn: Boolean) {
        val cur = _uiState.value
        if (cur.daemonBusy || cur.chargeOnceBusy) return
        val installation = (cur.gate as? AppGateState.Ready)?.installation ?: return
        val firstHint = !cur.accdHintShown
        _uiState.update {
            it.copy(
                accdHintShown = true,
                daemonBusy = true,
                daemonPendingTarget = targetOn,
            )
        }

        viewModelScope.launch(ioDispatcher) {
            try {
                val startMs = clockMs()
                val res = repository.setDaemonRunning(installation, start = targetOn)
                val elapsedMs = (clockMs() - startMs).coerceAtLeast(0L)
                val prefix = if (firstHint) "accd 守护开关 · " else ""
                when (res) {
                    is DaemonControlResult.Success -> {
                        evaluator.reset()
                        if (!targetOn) {
                            _uiState.update {
                                it.copy(
                                    daemonRunning = false,
                                    onceTargetPercent = null,
                                    homeVisualState = HomeVisualState.ACCD_STOPPED,
                                )
                            }
                            appendLog(LogLevel.WARN, "accd 守护进程已手动停止（${elapsedMs}ms）")
                            showToast("${prefix}已停止，充电保护未接管")
                        } else {
                            // 直接按目标态恢复正常显示，省去同步阻塞 pollOnce，交由下轮后台轮询自然刷新
                            _uiState.update { state ->
                                val nextVisual = if (state.homeVisualState == HomeVisualState.ACCD_STOPPED) {
                                    if (state.telemetry.isExternalPowerOnline) HomeVisualState.SETTLING else HomeVisualState.DISCHARGING
                                } else {
                                    state.homeVisualState
                                }
                                state.copy(
                                    daemonRunning = true,
                                    homeVisualState = nextVisual,
                                )
                            }
                            appendLog(LogLevel.OK, "accd 守护进程已恢复运行（${elapsedMs}ms）")
                            showToast("${prefix}已启动，恢复旁路守护")
                        }
                    }

                    is DaemonControlResult.TimedOut -> {
                        val actionLabel = if (targetOn) "启动" else "停止"
                        val msg = "${actionLabel} accd 超时（可能存在 acc.lock PID 失配或残留进程），已恢复界面操作"
                        appendLog(LogLevel.ERR, "$msg（${elapsedMs}ms）")
                        showToast(msg)
                    }

                    is DaemonControlResult.Failed -> {
                        val detail = res.detail.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()
                        appendLog(LogLevel.ERR, "切换 accd 状态失败（exit=${res.exitCode}）$detail")
                        showToast("切换 accd 失败（exit=${res.exitCode}），请查看日志")
                    }
                }
            } finally {
                _uiState.update { it.copy(daemonBusy = false, daemonPendingTarget = null) }
            }
        }
    }

    fun showDaemonLongPressHint() {
        showToast("accd 守护开关 · 控制后台 ACC 充电守护启停")
    }

    fun activateChargeOnce(targetPercent: Int) {
        val cur = _uiState.value
        if (cur.chargeOnceBusy || cur.daemonBusy) return
        val installation = (cur.gate as? AppGateState.Ready)?.installation ?: return
        val clamped = targetPercent.coerceIn(1, 100)
        if (cur.onceTargetPercent == clamped) {
            cancelChargeOnce()
            return
        }
        _uiState.update {
            it.copy(
                chargeOnceBusy = true,
                chargeOncePendingTarget = clamped,
            )
        }
        viewModelScope.launch(ioDispatcher) {
            try {
                val startMs = clockMs()
                val res = repository.chargeOnceTo(installation, clamped)
                val elapsedMs = (clockMs() - startMs).coerceAtLeast(0L)
                when (res) {
                    is DaemonControlResult.Success -> {
                        evaluator.reset()
                        _uiState.update { state ->
                            val reachedAlready = state.telemetry.capacityPercent != null &&
                                state.telemetry.capacityPercent >= clamped
                            val nextVisual = if (state.telemetry.isExternalPowerOnline && !reachedAlready) {
                                HomeVisualState.CHARGING
                            } else {
                                state.homeVisualState
                            }
                            state.copy(
                                onceTargetPercent = clamped,
                                daemonRunning = true,
                                homeVisualState = nextVisual,
                                idleEvaluation = if (nextVisual == HomeVisualState.CHARGING) null else state.idleEvaluation,
                            )
                        }
                        appendLog(LogLevel.OK, "已开启单次充至目标电量：acc -f $clamped（${elapsedMs}ms）")
                        showToast("已开启单次充至 $clamped%（acc -f $clamped）")
                    }

                    is DaemonControlResult.TimedOut -> {
                        val msg = "开启单次充至 $clamped% 超时，已恢复界面操作"
                        appendLog(LogLevel.ERR, "$msg（${elapsedMs}ms）")
                        showToast(msg)
                    }

                    is DaemonControlResult.Failed -> {
                        val detail = res.detail.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()
                        appendLog(LogLevel.ERR, "执行 acc -f $clamped 失败（exit=${res.exitCode}）$detail")
                        showToast("开启单次充至失败（exit=${res.exitCode}），请查看日志")
                    }
                }
            } finally {
                _uiState.update { it.copy(chargeOnceBusy = false, chargeOncePendingTarget = null) }
            }
        }
    }

    fun cancelChargeOnce() {
        val cur = _uiState.value
        if (cur.chargeOnceBusy || cur.daemonBusy) return
        val installation = (cur.gate as? AppGateState.Ready)?.installation ?: return
        _uiState.update {
            it.copy(
                chargeOnceBusy = true,
                chargeOncePendingTarget = null,
            )
        }
        viewModelScope.launch(ioDispatcher) {
            try {
                val startMs = clockMs()
                val res = repository.cancelChargeOnce(installation)
                val elapsedMs = (clockMs() - startMs).coerceAtLeast(0L)
                when (res) {
                    is DaemonControlResult.Success -> {
                        evaluator.reset()
                        _uiState.update { it.copy(onceTargetPercent = null, daemonRunning = true) }
                        appendLog(LogLevel.OK, "已取消单次充至并重启 accd 恢复日常策略（${elapsedMs}ms）")
                        showToast("已恢复日常停充策略")
                    }

                    is DaemonControlResult.TimedOut -> {
                        val msg = "取消单次充至超时，已恢复界面操作"
                        appendLog(LogLevel.ERR, "$msg（${elapsedMs}ms）")
                        showToast(msg)
                    }

                    is DaemonControlResult.Failed -> {
                        val detail = res.detail.takeIf { it.isNotBlank() }?.let { "：$it" }.orEmpty()
                        appendLog(LogLevel.ERR, "取消单次充至失败（exit=${res.exitCode}）$detail")
                        showToast("恢复日常策略失败（exit=${res.exitCode}），请查看日志")
                    }
                }
            } finally {
                _uiState.update { it.copy(chargeOnceBusy = false, chargeOncePendingTarget = null) }
            }
        }
    }

    // =========================================================================
    // 5. 配置页：草稿编辑、实时校验、防挤压悬浮反馈、事务写入、开关排序/备注
    // =========================================================================

    fun updateDraft(transform: (ConfigDraft) -> ConfigDraft) {
        _uiState.update { cur ->
            val updated = transform(cur.draft)
            val normalized = if (updated.swMode == SwitchSelectionMode.AUTO) {
                updated.copy(swLock = false)
            } else {
                updated
            }
            cur.copy(draft = normalized)
        }
        revalidateDraftAndUpdateFloatBar()
    }

    fun toggleTempControl(enabled: Boolean) {
        val cur = _uiState.value
        if (!enabled) {
            // 关闭前缓存用户原温控值（含原 shutdown_temp）到 DataStore，供下次重新开启时无损恢复
            val rawSt = cur.configSnapshot?.shutdownTemp
            val preservedSt = if (rawSt != null && rawSt < ConfigDraftMapper.DISABLED_MAX_TEMP) {
                rawSt
            } else {
                cur.preferences.savedTempControl.shutdownTemp
            }
            val toSave = SavedTempControlDefaults(
                cooldownTemp = cur.draft.ct.coerceIn(30, 50),
                maxTemp = cur.draft.mt.coerceIn(40, 60),
                maxTempPauseSeconds = cur.draft.mtp.coerceIn(10, 300),
                resumeTemp = cur.draft.rt.coerceIn(30, 59),
                shutdownTemp = preservedSt.coerceIn(35, 95),
            )
            viewModelScope.launch { preferencesRepository.setSavedTempControl(toSave) }
            updateDraft { it.copy(tempOn = false) }
        } else {
            val saved = cur.preferences.savedTempControl
            updateDraft {
                it.copy(
                    tempOn = true,
                    ct = saved.cooldownTemp,
                    mt = saved.maxTemp,
                    mtp = saved.maxTempPauseSeconds,
                    rt = saved.resumeTemp,
                )
            }
        }
    }

    fun discardConfigChanges() {
        _uiState.update { cur ->
            val validation = ConfigDraftMapper.validate(cur.savedDraft, cur.capabilities)
            cur.copy(
                draft = cur.savedDraft,
                draftValidation = validation,
                floatBar = null,
            )
        }
        showToast("已撤销未保存修改")
    }

    private fun revalidateDraftAndUpdateFloatBar() {
        val cur = _uiState.value
        val validation = ConfigDraftMapper.validate(cur.draft, cur.capabilities)
        val shouldShowErr = !cur.txBusy && cur.activeTab == AccDeckNavTab.CONFIG && !validation.isValid
        val nextFloat = when {
            shouldShowErr -> FloatBarState(
                type = FloatBarType.ERROR,
                message = validation.primaryErrorMessage.orEmpty(),
                fixLabel = "修正",
                onFix = {
                    val fixed = ConfigDraftMapper.autoFix(
                        _uiState.value.draft,
                        validation.primaryErrorField,
                        _uiState.value.capabilities,
                    )
                    updateDraft { fixed }
                },
            )
            cur.floatBar?.type == FloatBarType.ERROR -> null
            else -> cur.floatBar
        }
        _uiState.update { it.copy(draftValidation = validation, floatBar = nextFloat) }
    }

    fun saveConfigChanges() {
        val cur = _uiState.value
        val installation = (cur.gate as? AppGateState.Ready)?.installation ?: return
        if (cur.txBusy) return
        val validation = ConfigDraftMapper.validate(cur.draft, cur.capabilities)
        if (!validation.isValid) {
            revalidateDraftAndUpdateFloatBar()
            return
        }

        val draftToSave = cur.draft
        val capabilities = cur.capabilities

        viewModelScope.launch(ioDispatcher) {
            val rawSt = cur.configSnapshot?.shutdownTemp
            val preservedSt = if (rawSt != null && rawSt < ConfigDraftMapper.DISABLED_MAX_TEMP) {
                rawSt
            } else {
                cur.preferences.savedTempControl.shutdownTemp
            }
            val tempDefaultsToSave = SavedTempControlDefaults(
                cooldownTemp = draftToSave.ct.coerceIn(30, 50),
                maxTemp = draftToSave.mt.coerceIn(40, 60),
                maxTempPauseSeconds = draftToSave.mtp.coerceIn(10, 300),
                resumeTemp = draftToSave.rt.coerceIn(30, 59),
                shutdownTemp = preservedSt.coerceIn(35, 95),
            )
            // 同步落盘温控原值，保证关闭态等效禁用与重开恢复完全闭环
            preferencesRepository.setSavedTempControl(tempDefaultsToSave)

            _uiState.update {
                it.copy(
                    txBusy = true,
                    floatBar = FloatBarState(
                        type = FloatBarType.SAVING,
                        message = "保存中 · 正在双落点备份并写入 ACC...",
                    ),
                )
            }
            appendLog(LogLevel.INFO, "TransactionalConfigWriter: 开始事务写入，保存主/镜像双备份...")

            val startMs = clockMs()
            val patch = ConfigDraftMapper.toDiffPatch(
                draft = draftToSave,
                savedDraft = cur.savedDraft,
                capabilities = capabilities,
                currentSnapshot = cur.configSnapshot,
                savedTemp = tempDefaultsToSave,
            )
            when (val result = repository.applyConfigPatch(installation, patch, cur.configSnapshot)) {
                is ConfigWriteResult.Success -> {
                    val elapsedMs = (clockMs() - startMs).coerceAtLeast(0L)
                    val savedTemp = _uiState.value.preferences.savedTempControl
                    val refreshedDraft = ConfigDraftMapper.fromSnapshot(result.updatedConfig, savedTemp)
                    val refreshedValidation = ConfigDraftMapper.validate(
                        refreshedDraft,
                        result.updatedConfig.capabilities,
                    )
                    _uiState.update { state ->
                        state.copy(
                            txBusy = false,
                            configSnapshot = result.updatedConfig,
                            savedDraft = refreshedDraft,
                            draft = refreshedDraft,
                            draftValidation = refreshedValidation,
                        )
                    }
                    val mirrorWarn = if (result.backup.mirrorSucceeded) "" else "（镜像备份告警）"
                    showTransientFloatBar(
                        FloatBarState(
                            type = FloatBarType.SUCCESS,
                            message = "已保存 · 读回校验通过（pc=${refreshedDraft.pc}% / rc=${refreshedDraft.rc}%）$mirrorWarn",
                        ),
                        durationMs = 3_000L,
                    )
                    val tempDesc = if (refreshedDraft.tempOn) {
                        "ct=${refreshedDraft.ct}, mt=${refreshedDraft.mt}"
                    } else {
                        "tempOff(ct=90, mt=95)"
                    }
                    appendLog(
                        LogLevel.OK,
                        "acc -s 差量写入校验通过（${elapsedMs}ms）：pc=${refreshedDraft.pc}, rc=${refreshedDraft.rc}, $tempDesc",
                    )
                }

                is ConfigWriteResult.RolledBack -> {
                    val restoredSnapshot = result.restoredConfig ?: cur.configSnapshot
                    val restoredDraft = restoredSnapshot?.let {
                        ConfigDraftMapper.fromSnapshot(it, _uiState.value.preferences.savedTempControl)
                    } ?: cur.savedDraft
                    _uiState.update { state ->
                        state.copy(
                            txBusy = false,
                            configSnapshot = restoredSnapshot,
                            savedDraft = restoredDraft,
                            draft = restoredDraft,
                            draftValidation = ConfigDraftMapper.validate(restoredDraft, state.capabilities),
                        )
                    }
                    showTransientFloatBar(
                        FloatBarState(
                            type = FloatBarType.ROLLBACK,
                            message = "读回校验不一致，已从主备份自动回滚原配置",
                        ),
                        durationMs = 3_800L,
                    )
                    appendLog(LogLevel.ERR, "TransactionalConfigWriter: ${result.failureReason} → 已自动回滚")
                }

                is ConfigWriteResult.RollbackFailed -> {
                    _uiState.update { it.copy(txBusy = false) }
                    showTransientFloatBar(
                        FloatBarState(
                            type = FloatBarType.ROLLBACK,
                            message = "写入与自动回滚均失败：${result.rollbackError}",
                        ),
                        durationMs = 4_500L,
                    )
                    appendLog(LogLevel.ERR, "RollbackFailed: ${result.failureReason} / ${result.rollbackError}")
                }

                is ConfigWriteResult.ValidationFailed -> {
                    val msg = result.errors.firstOrNull()?.message ?: "配置未通过 ACC 约束校验"
                    _uiState.update { it.copy(txBusy = false) }
                    showTransientFloatBar(
                        FloatBarState(type = FloatBarType.ERROR, message = msg),
                        durationMs = 3_500L,
                    )
                    appendLog(LogLevel.WARN, "ConfigValidator 拦截：$msg")
                }

                is ConfigWriteResult.PreFlightFailed -> {
                    _uiState.update { it.copy(txBusy = false) }
                    showTransientFloatBar(
                        FloatBarState(type = FloatBarType.ERROR, message = result.reason),
                        durationMs = 3_500L,
                    )
                    appendLog(LogLevel.ERR, "写入前置失败：${result.reason}")
                }
            }
        }
    }

    fun saveSwitchRemark(switchId: String, remark: String) {
        viewModelScope.launch {
            preferencesRepository.setSwitchRemark(switchId, remark)
        }
        showToast("已更新开关备注")
    }

    fun reorderSwitches(fromIndex: Int, toIndex: Int) {
        val list = _uiState.value.switchList.toMutableList()
        if (fromIndex !in list.indices || toIndex !in list.indices || fromIndex == toIndex) return
        val moved = list.removeAt(fromIndex)
        list.add(toIndex, moved)
        val newOrder = list.map { it.id }
        _uiState.update { it.copy(switchList = list) }
        viewModelScope.launch {
            preferencesRepository.setSwitchOrder(newOrder)
        }
    }

    fun selectSingleSwitch(switchId: String) {
        updateDraft {
            it.copy(
                swMode = SwitchSelectionMode.SINGLE,
                singleSwId = switchId,
            )
        }
    }

    fun toggleMultiSwitch(switchId: String) {
        val cur = _uiState.value.draft
        if (cur.swMode != SwitchSelectionMode.MULTI) {
            val base = if (cur.swMode == SwitchSelectionMode.SINGLE && cur.singleSwId.isNotEmpty() && cur.singleSwId != switchId) {
                listOf(cur.singleSwId, switchId)
            } else {
                listOf(switchId)
            }
            updateDraft { it.copy(swMode = SwitchSelectionMode.MULTI, multiSwIds = base) }
            showToast("已进入多选模式（已选 ${base.size} 个），长按圆点可增减")
        } else {
            val next = cur.multiSwIds.toMutableList()
            if (switchId in next) {
                next.remove(switchId)
                if (next.isEmpty()) {
                    updateDraft { it.copy(swMode = SwitchSelectionMode.SINGLE, singleSwId = switchId, multiSwIds = emptyList()) }
                    showToast("已切回单选模式")
                } else {
                    updateDraft { it.copy(multiSwIds = next) }
                    showToast("多选已更新（已选 ${next.size} 个）")
                }
            } else {
                next.add(switchId)
                updateDraft { it.copy(multiSwIds = next) }
                showToast("多选已更新（已选 ${next.size} 个）")
            }
        }
    }

    fun switchBackToSingleMode() {
        val cur = _uiState.value.draft
        if (cur.swMode == SwitchSelectionMode.MULTI) {
            val fallback = cur.multiSwIds.firstOrNull() ?: _uiState.value.switchList.firstOrNull()?.id.orEmpty()
            updateDraft { it.copy(swMode = SwitchSelectionMode.SINGLE, singleSwId = fallback) }
            showToast("已切回单选模式")
        }
    }

    // =========================================================================
    // 6. 单开关安全测试（五重门禁 + 官方命令复原）
    // =========================================================================

    fun openSingleSwitchTestDialog() {
        val cur = _uiState.value
        val installation = (cur.gate as? AppGateState.Ready)?.installation ?: return
        val spec = ConfigDraftMapper.buildSwitchSpec(cur.draft).copy(isLocked = false)
        if (spec.isAuto) {
            showToast("自动模式无需测试，请先选中具体开关")
            return
        }
        val violations = repository.checkSingleSwitchGuards(
            installation = installation,
            spec = spec,
            telemetry = cur.telemetry,
            userPresenceConfirmed = false,
        )
        _uiState.update {
            it.copy(
                switchTestDialog = SwitchTestDialogState(
                    visible = true,
                    targetSpec = spec,
                    userPresenceConfirmed = false,
                    violations = violations,
                    isRunning = false,
                    elapsedSeconds = 0,
                    statusText = "",
                    hintText = "",
                ),
            )
        }
    }

    fun setSwitchTestPresenceConfirmed(confirmed: Boolean) {
        val cur = _uiState.value
        val installation = (cur.gate as? AppGateState.Ready)?.installation ?: return
        val dlg = cur.switchTestDialog
        val violations = repository.checkSingleSwitchGuards(
            installation = installation,
            spec = dlg.targetSpec,
            telemetry = cur.telemetry,
            userPresenceConfirmed = confirmed,
        )
        _uiState.update {
            it.copy(
                switchTestDialog = dlg.copy(
                    userPresenceConfirmed = confirmed,
                    violations = violations,
                ),
            )
        }
    }

    fun startSingleSwitchTest() {
        val cur = _uiState.value
        val installation = (cur.gate as? AppGateState.Ready)?.installation ?: return
        val dlg = cur.switchTestDialog
        if (dlg.isRunning || dlg.isCancelling || dlg.violations.isNotEmpty() || !dlg.userPresenceConfirmed) return

        switchTestTimerJob?.cancel()
        switchTestJob?.cancel()
        _uiState.update {
            it.copy(
                switchTestDialog = dlg.copy(
                    isRunning = true,
                    isCancelling = false,
                    elapsedSeconds = 0,
                    statusText = "写前备份完成，正在测试开关...",
                    hintText = "等待返回退出码（15 旁路 / 0 断充 / 10 失败）",
                ),
            )
        }
        appendLog(LogLevel.INFO, "SingleSwitchTester: 执行 acc -t ${dlg.targetSpec.toRawSwitchExpression()}")

        switchTestTimerJob = viewModelScope.launch {
            var sec = 0
            while (isActive && sec < 90) {
                delay(1_000L)
                sec += 1
                _uiState.update { state ->
                    if (!state.switchTestDialog.isRunning || state.switchTestDialog.isCancelling) {
                        return@update state
                    }
                    state.copy(switchTestDialog = state.switchTestDialog.copy(elapsedSeconds = sec))
                }
            }
        }

        switchTestJob = viewModelScope.launch(ioDispatcher) {
            try {
                val res = repository.runSingleSwitchTest(
                    installation = installation,
                    spec = dlg.targetSpec,
                    userPresenceConfirmed = dlg.userPresenceConfirmed,
                )
                switchTestTimerJob?.cancel()
                switchTestTimerJob = null
                val (statusText, hintText, logLevel, toast) = when (res) {
                    is SingleSwitchTestResult.WorksWithIdle -> Quadruple(
                        "测试通过 · 退出码 ${res.exitCode}（支持真旁路）",
                        "ACC 验完断充与复充后会先恢复充电；若电量已达停充上限，accd 将在约 10 秒内自动切回旁路",
                        LogLevel.OK,
                        "单开关测试通过：支持真旁路（退出码 ${res.exitCode}）",
                    )
                    is SingleSwitchTestResult.WorksDischargeOnly -> Quadruple(
                        "测试通过 · 退出码 ${res.exitCode}（支持断充，非旁路）",
                        "已按官方流程复原充电状态",
                        LogLevel.INFO,
                        "单开关测试完成：支持断充（退出码 ${res.exitCode}）",
                    )
                    is SingleSwitchTestResult.FailedOrBlacklisted -> Quadruple(
                        "测试未通过 · 退出码 ${res.exitCode}",
                        "已核对并保持原开关不变",
                        LogLevel.WARN,
                        "开关测试未通过（退出码 ${res.exitCode}）",
                    )
                    is SingleSwitchTestResult.TimedOutAndRecovered -> Quadruple(
                        "测试超时（90s），已自动安全复原",
                        "已经 acc -e / acc -D restart 官方流程复原",
                        LogLevel.WARN,
                        "测试超时，已通过官方命令自动复原",
                    )
                    is SingleSwitchTestResult.CancelledAndRecovered -> Quadruple(
                        "已取消并完成安全复原",
                        "已经 acc -e 官方命令复原开关",
                        LogLevel.WARN,
                        "已取消测试并安全复原开关",
                    )
                    is SingleSwitchTestResult.GuardBlocked -> Quadruple(
                        "安全门禁拦截：${res.violations.joinToString()}",
                        "请满足插电、电量 ≥ 50% 与在场确认后重试",
                        LogLevel.WARN,
                        "未满足单开关测试前置安全条件",
                    )
                }
                appendLog(logLevel, "SingleSwitchTester: $statusText")
                showToast(toast)
                _uiState.update { state ->
                    state.copy(
                        switchTestDialog = state.switchTestDialog.copy(
                            isRunning = false,
                            isCancelling = false,
                            statusText = statusText,
                            hintText = hintText,
                        ),
                    )
                }
            } catch (ce: CancellationException) {
                switchTestTimerJob?.cancel()
                switchTestTimerJob = null
                appendLog(LogLevel.WARN, "SingleSwitchTester: 用户取消 → 已触发 acc -e 官方复原")
                showToast("已取消测试并安全复原开关")
                _uiState.update { state ->
                    state.copy(
                        switchTestDialog = state.switchTestDialog.copy(
                            isRunning = false,
                            isCancelling = false,
                            statusText = "已取消并完成安全复原",
                            hintText = "已经 acc -e 官方命令复原开关",
                        ),
                    )
                }
                throw ce
            }
        }
    }

    fun abortSingleSwitchTest() {
        val dlg = _uiState.value.switchTestDialog
        if (!dlg.isRunning || dlg.isCancelling) return
        // 0ms 即时停止计时器并进入「复原中」反馈，避免 NonCancellable 复原阶段（~10-15s）界面无响应与重复点击
        switchTestTimerJob?.cancel()
        switchTestTimerJob = null
        _uiState.update { state ->
            state.copy(
                switchTestDialog = state.switchTestDialog.copy(
                    isCancelling = true,
                    statusText = "正在取消并经 acc -e 复原…",
                    hintText = "正在终止测试进程、重启 accd 并核对原开关，请勿拔线",
                ),
            )
        }
        switchTestJob?.cancel()
        switchTestJob = null
    }

    fun closeSingleSwitchTestDialog() {
        abortSingleSwitchTest()
        _uiState.update { it.copy(switchTestDialog = SwitchTestDialogState(visible = false)) }
    }

    // =========================================================================
    // 7. 实时日志流（仅日志页前台订阅，切走/暂停/退后台自动断开独立 Shell）
    // =========================================================================

    private fun startLogStream(installation: AccInstallation) {
        if (logStreamJob?.isActive == true) return
        _uiState.update { it.copy(logStreamActive = true) }
        logStreamJob = viewModelScope.launch(ioDispatcher) {
            repository.streamAccdLogs(installation)
                .catch { ex ->
                    appendLog(LogLevel.WARN, "实时日志流已断开：${ex.message ?: "流结束"}")
                }
                .collect { rawLine ->
                    val cleaned = rawLine.trim()
                    if (cleaned.isNotEmpty()) {
                        appendLog(classifyLogLine(cleaned), cleaned)
                    }
                }
            _uiState.update { it.copy(logStreamActive = false) }
        }
    }

    private fun stopLogStream() {
        logStreamJob?.cancel()
        logStreamJob = null
        _uiState.update { it.copy(logStreamActive = false) }
    }

    fun setLogFilter(filter: LogFilter) {
        _uiState.update { it.copy(logFilter = filter) }
    }

    fun toggleLogPause() {
        val nextPaused = !_uiState.value.logPaused
        _uiState.update { it.copy(logPaused = nextPaused) }
        syncForegroundTasks()
    }

    fun clearLogs() {
        _uiState.update { it.copy(logs = emptyList()) }
        showToast("已清空当前日志视图")
    }

    fun buildSanitizedLogExportText(): String {
        val items = _uiState.value.logs
        if (items.isEmpty()) return ""
        return buildString {
            appendLine("# AccDeck Sanitized Log Export")
            appendLine("# ACC: ${_uiState.value.accVersionLabel.ifEmpty { "unknown" }}")
            items.forEach { item ->
                appendLine("${item.timestamp} [${item.level.name}] ${sanitizeLogLine(item.message)}")
            }
        }
    }

    // =========================================================================
    // 8. 设置页：手动双落点备份与轻量备份列表还原
    // =========================================================================

    fun triggerManualBackup() {
        val installation = (_uiState.value.gate as? AppGateState.Ready)?.installation ?: return
        viewModelScope.launch(ioDispatcher) {
            val res = repository.createManualBackup(installation)
            res.onSuccess { dual ->
                val suffix = if (dual.mirrorSucceeded) "（双落点）" else "（主备份成功，镜像告警）"
                appendLog(LogLevel.OK, "已手动保存 config.txt 快照：${dual.entry.fileName}")
                showToast("已备份当前配置$suffix")
            }.onFailure { err ->
                appendLog(LogLevel.ERR, "手动备份失败：${err.message}")
                showToast("备份失败：${err.message ?: "未知错误"}")
            }
        }
    }

    fun openRestoreBackupDialog() {
        val installation = (_uiState.value.gate as? AppGateState.Ready)?.installation ?: return
        _uiState.update { it.copy(restoreDialog = RestoreDialogState(visible = true, loading = true)) }
        viewModelScope.launch(ioDispatcher) {
            val list = runCatching { repository.listBackups(installation) }.getOrDefault(emptyList())
            _uiState.update {
                it.copy(
                    restoreDialog = RestoreDialogState(
                        visible = true,
                        loading = false,
                        entries = list,
                    ),
                )
            }
        }
    }

    fun closeRestoreBackupDialog() {
        _uiState.update { it.copy(restoreDialog = RestoreDialogState(visible = false)) }
    }

    fun deleteBackup(entry: ConfigBackupEntry) {
        val installation = (_uiState.value.gate as? AppGateState.Ready)?.installation ?: return
        if (_uiState.value.restoreDialog.deletingFileName != null ||
            _uiState.value.restoreDialog.restoringFileName != null
        ) return
        _uiState.update {
            it.copy(restoreDialog = it.restoreDialog.copy(deletingFileName = entry.fileName))
        }
        viewModelScope.launch(ioDispatcher) {
            val ok = runCatching { repository.deleteBackup(installation, entry) }.getOrDefault(false)
            val refreshed = runCatching { repository.listBackups(installation) }.getOrDefault(emptyList())
            _uiState.update { state ->
                state.copy(
                    restoreDialog = state.restoreDialog.copy(
                        entries = refreshed,
                        deletingFileName = null,
                    ),
                )
            }
            if (ok) {
                appendLog(LogLevel.INFO, "已删除配置备份：${entry.fileName}")
                showToast("已删除该还原点")
            } else {
                appendLog(LogLevel.WARN, "删除配置备份失败：${entry.fileName}")
                showToast("删除还原点失败")
            }
        }
    }

    fun restoreBackup(entry: ConfigBackupEntry) {
        val installation = (_uiState.value.gate as? AppGateState.Ready)?.installation ?: return
        _uiState.update {
            it.copy(restoreDialog = it.restoreDialog.copy(restoringFileName = entry.fileName))
        }
        viewModelScope.launch(ioDispatcher) {
            when (val res = repository.restoreFromBackup(installation, entry)) {
                is ConfigRestoreResult.Success -> {
                    val refreshed = ConfigDraftMapper.fromSnapshot(
                        res.restoredConfig,
                        _uiState.value.preferences.savedTempControl,
                    )
                    _uiState.update { state ->
                        state.copy(
                            configSnapshot = res.restoredConfig,
                            savedDraft = refreshed,
                            draft = refreshed,
                            draftValidation = ConfigDraftMapper.validate(
                                refreshed,
                                res.restoredConfig.capabilities,
                            ),
                            restoreDialog = RestoreDialogState(visible = false),
                        )
                    }
                    appendLog(LogLevel.WARN, "已从备份还原配置：${entry.fileName}")
                    showToast("已还原备份快照（pc=${refreshed.pc}% / rc=${refreshed.rc}%）")
                }

                is ConfigRestoreResult.Failure -> {
                    _uiState.update {
                        it.copy(restoreDialog = it.restoreDialog.copy(restoringFileName = null))
                    }
                    appendLog(LogLevel.ERR, "备份还原失败：${res.reason}")
                    showToast("还原失败：${res.reason}")
                }
            }
        }
    }

    // =========================================================================
    // 9. 辅助：日志缓冲、Toast、悬浮条定时消隐
    // =========================================================================

    fun showToast(message: String) {
        toastJob?.cancel()
        _uiState.update { it.copy(toastMessage = message) }
        toastJob = viewModelScope.launch {
            delay(2_500L)
            _uiState.update { it.copy(toastMessage = null) }
        }
    }

    private fun showTransientFloatBar(bar: FloatBarState, durationMs: Long) {
        floatBarJob?.cancel()
        _uiState.update { it.copy(floatBar = bar) }
        floatBarJob = viewModelScope.launch {
            delay(durationMs)
            _uiState.update { state ->
                if (state.floatBar == bar) state.copy(floatBar = null) else state
            }
        }
    }

    private fun appendLog(level: LogLevel, message: String) {
        val ts = TIME_FORMAT.format(Instant.ofEpochMilli(clockMs()))
        val entry = AppLogEntry(
            id = ++logIdSeq,
            timestamp = ts,
            level = level,
            message = message,
        )
        _uiState.update { cur ->
            val next = (listOf(entry) + cur.logs).take(MAX_LOG_ENTRIES)
            cur.copy(logs = next)
        }
    }

    private fun classifyLogLine(line: String): LogLevel {
        val lower = line.lowercase(Locale.US)
        return when {
            lower.contains("error") || lower.contains("fail") || lower.contains("exception") || lower.contains("异常") ->
                LogLevel.ERR
            lower.contains("warn") || lower.contains("timeout") || lower.contains("rollback") || lower.contains("警告") ->
                LogLevel.WARN
            lower.contains("ok") || lower.contains("idle") || lower.contains("success") || lower.contains("通过") ->
                LogLevel.OK
            else -> LogLevel.INFO
        }
    }

    private fun sanitizeLogLine(line: String): String =
        line.replace(Regex("""(?i)(serial|imei|mac|token|key)\s*[:=]\s*\S+"""), "$1=<REDACTED>")

    override fun onCleared() {
        super.onCleared()
        stopPolling()
        stopLogStream()
        switchTestTimerJob?.cancel()
        switchTestJob?.cancel()
    }

    private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    companion object {
        private const val MAX_LOG_ENTRIES = 200
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US)
            .withZone(ZoneId.systemDefault())
    }

    class Factory(
        private val repository: AccRepository,
        private val preferencesRepository: PreferencesRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AccDeckAppViewModel(
                repository = repository,
                preferencesRepository = preferencesRepository,
            ) as T
        }
    }
}
