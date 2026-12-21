package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.domain.model.AccCapabilities
import io.github.kryxion.accdeck.domain.model.AccConfigPatch
import io.github.kryxion.accdeck.domain.model.ChargingSwitchSpec
import java.util.Locale

/**
 * 集中式 ACC Root Shell 命令构造器（ADR-0008）：
 * - 业务层与 ViewModel 严禁散落手拼 su 命令字符串；
 * - 所有参数先过 AccInputValidator 白名单校验，再经 ShellEscaper.singleQuote() POSIX 转义；
 * - Profile 名称和备注绝不作为参数进入本构造器。
 */
class AccCommandBuilder(
    binaryPath: String,
    accaBinaryPath: String? = null,
) {

    private val validatedBinary: String = AccInputValidator.validateAbsolutePath(binaryPath)
    private val escapedBinary: String = ShellEscaper.singleQuote(validatedBinary)

    private val validatedAccaBinary: String? = accaBinaryPath?.takeIf { it.isNotBlank() }
        ?.let { AccInputValidator.validateAbsolutePath(it) }
    private val escapedAccaBinary: String? = validatedAccaBinary?.let { ShellEscaper.singleQuote(it) }

    /**
     * 返回执行 ACC 入口的前缀：对 `.sh` 入口显式通过 `/system/bin/sh` 调用以兼容无 +x 权限场景。
     */
    private fun accInvocationPrefix(): String =
        if (validatedBinary.endsWith(".sh")) "/system/bin/sh $escapedBinary" else escapedBinary

    /**
     * 轻量守护状态查询与启停优先使用同目录 `acca`（约快 4 倍），不存在时优雅回退 `acc`。
     * 注意：配置写入 `setConfigPatch` 绝不走 `acca`（因 `acca -s` 异步写入）。
     */
    private fun daemonInvocationPrefix(): String {
        val acca = validatedAccaBinary
        val escapedAcca = escapedAccaBinary
        return if (acca != null && escapedAcca != null) {
            if (acca.endsWith(".sh")) "/system/bin/sh $escapedAcca" else escapedAcca
        } else {
            accInvocationPrefix()
        }
    }

    fun version(): String = "${accInvocationPrefix()} -v"

    fun batteryInfo(): String = "${accInvocationPrefix()} -i"

    fun printConfig(): String = "${accInvocationPrefix()} -sp"

    fun printDefaultConfig(): String = "${accInvocationPrefix()} -sd"

    fun listCandidateSwitches(): String = "${accInvocationPrefix()} -s s:"

    fun readFileIfExists(path: String): String {
        val safePath = AccInputValidator.validateAbsolutePath(path)
        val quoted = ShellEscaper.singleQuote(safePath)
        return "[ -f $quoted ] && cat $quoted"
    }

    fun daemonStatus(): String = "${daemonInvocationPrefix()} -D"

    fun daemonStart(): String = "${daemonInvocationPrefix()} -D start"

    fun daemonStop(): String = "${daemonInvocationPrefix()} -D stop"

    fun daemonRestart(): String = "${daemonInvocationPrefix()} -D restart"

    fun enableCharging(): String = "${accInvocationPrefix()} -e"

    fun resetBatteryStats(): String = "${accInvocationPrefix()} -R"

    /**
     * 单次充至目标电量（`acc -f <cap>`）。
     */
    fun chargeOnceTo(targetCapacity: Int): String {
        val safeCap = AccInputValidator.validateIntRange("targetCapacity", targetCapacity, 1, 100)
        return "${accInvocationPrefix()} -f $safeCap"
    }

    /**
     * 单开关或单条组合开关测试命令（`acc -t <node1> <on1> <off1> ...`）。
     * ADR-0009：绝不开放无参全量盲扫。
     */
    fun testSingleSwitch(spec: ChargingSwitchSpec): String {
        if (spec.triplets.isEmpty()) {
            throw AccInputValidationException("Single switch test requires at least one switch triplet")
        }
        AccInputValidator.validateChargingSwitch(spec.copy(isLocked = false))
        val args = spec.triplets.flatMap { triplet ->
            listOf(
                ShellEscaper.singleQuote(triplet.controlFile),
                ShellEscaper.singleQuote(triplet.onValue),
                ShellEscaper.singleQuote(triplet.offValue),
            )
        }.joinToString(" ")
        return "${accInvocationPrefix()} -t $args"
    }

    /**
     * 构造单次同步 `acc -s k1=v1 k2=v2 ...` 合并写入命令。
     * 所有键值对先过白名单与范围校验，再用 POSIX 单引号整体转义每个 `k=v` 参数。
     */
    fun setConfigPatch(
        patch: AccConfigPatch,
        capabilities: AccCapabilities = AccCapabilities(
            supportsResumeTemp = true,
            supportsAllowIdleAbovePcap = true,
            supportsOffMid = true,
            supportsBattStatusWorkaround = true,
            supportsBattStatusOverride = true,
            supportsTempLevel = true,
            supportsForceOff = true,
            supportsRebootResume = true,
            supportsCapacityMask = true,
            supportsResetBattStatsOnPlug = true,
        ),
    ): String {
        val pairs = buildValidatedKeyValues(patch, capabilities)
        if (pairs.isEmpty()) {
            throw AccInputValidationException("AccConfigPatch produced no properties to update")
        }
        return setRawValidatedPairs(pairs)
    }

    /**
     * 仅更新单个 `charging_switch`（用于开关测试异常回滚恢复原开关）。
     */
    fun setChargingSwitch(spec: ChargingSwitchSpec): String {
        AccInputValidator.validateChargingSwitch(spec)
        return setRawValidatedPairs(listOf("charging_switch" to spec.toAccConfigValue()))
    }

    fun setRawValidatedPairs(pairs: List<Pair<String, String>>): String {
        if (pairs.isEmpty()) {
            throw AccInputValidationException("At least one key=value pair is required")
        }
        val escapedArgs = pairs.joinToString(" ") { (key, value) ->
            val safeKey = AccInputValidator.validateConfigKey(key)
            ShellEscaper.rejectControlDelimiters(value)
            ShellEscaper.singleQuote("$safeKey=$value")
        }
        return "${accInvocationPrefix()} -s $escapedArgs"
    }

    /**
     * 将纯 Base64 载荷安全解码写入目标文件（用于双落点镜像与回滚还原 config.txt，零元字符风险）。
     */
    fun writeBase64File(targetPath: String, base64Payload: String, createParentDir: Boolean = true): String {
        val safeTarget = AccInputValidator.validateAbsolutePath(targetPath)
        val safeB64 = AccInputValidator.validateBase64Payload(base64Payload)
        val parentDir = safeTarget.substringBeforeLast('/').ifEmpty { "/" }
        val quotedTarget = ShellEscaper.singleQuote(safeTarget)
        val quotedParent = ShellEscaper.singleQuote(parentDir)
        val quotedTmp = ShellEscaper.singleQuote("$safeTarget.accdeck.tmp")
        val quotedB64 = ShellEscaper.singleQuote(safeB64)
        val mkdirPrefix = if (createParentDir) "mkdir -p $quotedParent && " else ""
        return "${mkdirPrefix}printf '%s' $quotedB64 | base64 -d > $quotedTmp && mv -f $quotedTmp $quotedTarget"
    }

    /**
     * 列出镜像备份目录中的文件名（按文件名升序）。
     */
    fun listBackupFiles(directory: String): String {
        val safeDir = AccInputValidator.validateAbsolutePath(directory)
        val quotedDir = ShellEscaper.singleQuote(safeDir)
        return "[ -d $quotedDir ] && ls -1 $quotedDir"
    }

    /**
     * 删除镜像备份目录中指定的超出滚动上限的历史备份文件。
     */
    fun removeBackupFiles(directory: String, fileNames: List<String>): String {
        val safeDir = AccInputValidator.validateAbsolutePath(directory)
        if (fileNames.isEmpty()) {
            throw AccInputValidationException("fileNames must not be empty")
        }
        val escapedPaths = fileNames.joinToString(" ") { name ->
            val safeName = AccInputValidator.validateBackupFileName(name)
            ShellEscaper.singleQuote("$safeDir/$safeName")
        }
        return "rm -f $escapedPaths"
    }

    /**
     * 流式读取 `accd` 日志（独立 Shell 调用）。
     */
    fun tailAccdLog(): String = "${accInvocationPrefix()} -T"

    companion object {
        fun buildValidatedKeyValues(
            patch: AccConfigPatch,
            capabilities: AccCapabilities,
        ): List<Pair<String, String>> {
            val result = mutableListOf<Pair<String, String>>()

            patch.shutdownCapacity?.let {
                result += "shutdown_capacity" to AccInputValidator.validateIntRange("shutdown_capacity", it, 0, 95)
                    .toString()
            }
            patch.cooldownCapacity?.let {
                result += "cooldown_capacity" to AccInputValidator.validateIntRange("cooldown_capacity", it, 0, 101)
                    .toString()
            }
            patch.resumeCapacity?.let {
                result += "resume_capacity" to AccInputValidator.validateIntRange("resume_capacity", it, 1, 99)
                    .toString()
            }
            patch.pauseCapacity?.let {
                result += "pause_capacity" to AccInputValidator.validateIntRange("pause_capacity", it, 2, 100)
                    .toString()
            }
            if (capabilities.supportsCapacityMask) {
                patch.capacityMask?.let { result += "capacity_mask" to it.toString() }
            }

            patch.cooldownTemp?.let {
                result += "cooldown_temp" to AccInputValidator.validateIntRange("cooldown_temp", it, 15, 90).toString()
            }
            patch.maxTemp?.let {
                result += "max_temp" to AccInputValidator.validateIntRange("max_temp", it, 20, 95).toString()
            }
            if (capabilities.supportsResumeTemp) {
                patch.resumeTemp?.let {
                    result += "resume_temp" to AccInputValidator.validateIntRange("resume_temp", it, 15, 94).toString()
                }
            }
            if (capabilities.usesLegacyMaxTempPause || !capabilities.supportsResumeTemp) {
                patch.maxTempPauseSeconds?.let {
                    result += "max_temp_pause" to AccInputValidator.validateIntRange(
                        "max_temp_pause",
                        it,
                        10,
                        600,
                    ).toString()
                }
            }
            patch.shutdownTemp?.let {
                result += "shutdown_temp" to AccInputValidator.validateIntRange("shutdown_temp", it, 35, 95).toString()
            }

            if (patch.clearCooldownRatio) {
                result += "cooldown_charge" to ""
                result += "cooldown_pause" to ""
            } else {
                patch.cooldownChargeSeconds?.let {
                    result += "cooldown_charge" to AccInputValidator.validateIntRange(
                        "cooldown_charge",
                        it,
                        1,
                        3600,
                    ).toString()
                }
                patch.cooldownPauseSeconds?.let {
                    result += "cooldown_pause" to AccInputValidator.validateIntRange(
                        "cooldown_pause",
                        it,
                        1,
                        3600,
                    ).toString()
                }
            }

            patch.cooldownCurrentMa?.let {
                result += "cooldown_current" to AccInputValidator.validateIntRange("cooldown_current", it, 0, 20000)
                    .toString()
            }

            if (patch.clearMaxChargingCurrent) {
                result += "max_charging_current" to ""
            } else {
                patch.maxChargingCurrentMa?.let {
                    result += "max_charging_current" to AccInputValidator.validateIntRange(
                        "max_charging_current",
                        it,
                        50,
                        30000,
                    ).toString()
                }
            }

            if (patch.clearMaxChargingVoltage) {
                result += "max_charging_voltage" to ""
            } else {
                patch.maxChargingVoltageMv?.let {
                    result += "max_charging_voltage" to AccInputValidator.validateIntRange(
                        "max_charging_voltage",
                        it,
                        3500,
                        5000,
                    ).toString()
                }
            }

            patch.chargingSwitch?.let { spec ->
                AccInputValidator.validateChargingSwitch(spec)
                result += "charging_switch" to spec.toAccConfigValue()
            }

            patch.prioritizeBattIdleMode?.let { mode ->
                val value = if (mode.accValue == "no" && !capabilities.supportsPrioritizeIdleNoOption) {
                    "false"
                } else {
                    mode.accValue
                }
                result += "prioritize_batt_idle_mode" to value
            }

            if (capabilities.supportsAllowIdleAbovePcap) {
                patch.allowIdleAbovePcap?.let { result += "allow_idle_above_pcap" to it.toString() }
            }
            if (capabilities.supportsBattStatusWorkaround) {
                patch.battStatusWorkaround?.let { result += "batt_status_workaround" to it.toString() }
            }
            if (capabilities.supportsBattStatusOverride) {
                patch.battStatusOverride?.let { override ->
                    val validated = AccInputValidator.validateBattStatusOverride(override.accValue)
                    result += "batt_status_override" to validated.accValue
                }
            }
            if (capabilities.supportsOffMid) {
                patch.offMid?.let { result += "off_mid" to it.toString() }
            }
            if (capabilities.supportsForceOff) {
                patch.forceOff?.let { result += "force_off" to it.toString() }
            }
            if (capabilities.supportsRebootResume) {
                patch.rebootResume?.let { result += "reboot_resume" to it.toString() }
            }
            patch.currentWorkaround?.let { result += "current_workaround" to it.toString() }

            if (capabilities.supportsTempLevel) {
                patch.tempLevel?.let {
                    result += "temp_level" to AccInputValidator.validateIntRange("temp_level", it, 0, 100).toString()
                }
            }

            patch.resetBattStatsOnPause?.let { result += "reset_batt_stats_on_pause" to it.toString() }
            patch.resetBattStatsOnUnplug?.let { result += "reset_batt_stats_on_unplug" to it.toString() }
            if (capabilities.supportsResetBattStatsOnPlug) {
                patch.resetBattStatsOnPlug?.let { result += "reset_batt_stats_on_plug" to it.toString() }
            }

            patch.applyOnBoot?.let { rules ->
                rules.forEach { AccInputValidator.validateApplyRule(it) }
                val tokens = rules.map { it.toAccToken() }.toMutableList()
                if (patch.applyOnBootExit && tokens.isNotEmpty()) {
                    tokens += "--exit"
                }
                result += "apply_on_boot" to tokens.joinToString(" ")
            }

            patch.applyOnPlug?.let { rules ->
                rules.forEach { AccInputValidator.validateApplyRule(it) }
                result += "apply_on_plug" to rules.joinToString(" ") { it.toAccToken() }
            }

            return result
        }

        /**
         * 格式化双精度数为固定 Locale.US 文本，避免非英语地区逗号小数污染。
         */
        fun formatDecimalUs(value: Double, decimals: Int = 2): String =
            String.format(Locale.US, "%.${decimals}f", value)
    }
}
