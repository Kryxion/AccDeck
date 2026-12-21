package io.github.kryxion.accdeck.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import io.github.kryxion.accdeck.domain.IdleEvaluatorConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

enum class TemperatureUnit { CELSIUS, FAHRENHEIT }
enum class CurrentUnit { MILLIAMPS, AMPS }
enum class VoltageUnit { VOLTS, MILLIVOLTS }
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * 温度控制关闭前缓存的用户原始温控参数（用于等效禁用 ct=90/mt=95 后重新开启时无损恢复）。
 */
data class SavedTempControlDefaults(
    val cooldownTemp: Int = 40,
    val maxTemp: Int = 45,
    val maxTempPauseSeconds: Int = 90,
    val resumeTemp: Int = 40,
    val shutdownTemp: Int = 65,
)

/**
 * 用户自定义四色色板配置。
 */
data class CustomPaletteColors(
    val bgHex: String = "#F7F4FA",
    val surfaceHex: String = "#ECE4F5",
    val accentHex: String = "#BFA5DC",
    val textHex: String = "#4C3E5C",
)

/**
 * AccDeck 应用偏好模型（全部默认值与 ADR-0008 / ADR-0010 / ADR-0015 / 阶段 3A 原型规格对齐）。
 */
data class AccDeckPreferences(
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    val currentUnit: CurrentUnit = CurrentUnit.MILLIAMPS,
    val voltageUnit: VoltageUnit = VoltageUnit.VOLTS,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColorEnabled: Boolean = true,
    val selectedThemeId: String = DEFAULT_THEME_ID,
    val customPalette: CustomPaletteColors = CustomPaletteColors(),
    val idleWindowSeconds: Int = IdleEvaluatorConfig.DEFAULT_WINDOW_SECONDS,
    val idleCurrentThresholdMa: Double = IdleEvaluatorConfig.DEFAULT_IDLE_THRESHOLD_MA,
    val verifyIdleCurrentWindow: Boolean = true,
    val bootFallbackEnabled: Boolean = false,
    val activeProfileId: String? = null,
    val showHomeTelemetryRow: Boolean = true,
    val showHomeQuickOnce: Boolean = true,
    val savedTempControl: SavedTempControlDefaults = SavedTempControlDefaults(),
    val switchRemarks: Map<String, String> = emptyMap(),
    val switchOrder: List<String> = emptyList(),
) {
    fun toIdleEvaluatorConfig(): IdleEvaluatorConfig = IdleEvaluatorConfig(
        windowDurationSeconds = idleWindowSeconds.coerceIn(
            IdleEvaluatorConfig.MIN_WINDOW_SECONDS,
            IdleEvaluatorConfig.MAX_WINDOW_SECONDS,
        ),
        idleCurrentThresholdMa = idleCurrentThresholdMa.coerceAtLeast(0.0),
        verifyCurrentWindow = verifyIdleCurrentWindow,
    )

    companion object {
        const val DEFAULT_THEME_ID = "peach"
    }
}

/**
 * 基于 Jetpack DataStore Preferences 的用户偏好仓库。
 */
class PreferencesRepository(
    private val dataStore: DataStore<Preferences>,
) {

    val preferences: Flow<AccDeckPreferences> = dataStore.data
        .catch { ex ->
            if (ex is IOException) emit(emptyPreferences()) else throw ex
        }
        .map { prefs ->
            AccDeckPreferences(
                temperatureUnit = prefs[KEY_TEMP_UNIT]?.let { parseEnum<TemperatureUnit>(it) }
                    ?: TemperatureUnit.CELSIUS,
                currentUnit = prefs[KEY_CURRENT_UNIT]?.let { parseEnum<CurrentUnit>(it) }
                    ?: CurrentUnit.MILLIAMPS,
                voltageUnit = prefs[KEY_VOLTAGE_UNIT]?.let { parseEnum<VoltageUnit>(it) }
                    ?: VoltageUnit.VOLTS,
                themeMode = prefs[KEY_THEME_MODE]?.let { parseEnum<ThemeMode>(it) }
                    ?: ThemeMode.SYSTEM,
                dynamicColorEnabled = prefs[KEY_DYNAMIC_COLOR] ?: true,
                selectedThemeId = prefs[KEY_SELECTED_THEME_ID]?.takeIf { it.isNotBlank() }
                    ?: AccDeckPreferences.DEFAULT_THEME_ID,
                customPalette = CustomPaletteColors(
                    bgHex = prefs[KEY_CUSTOM_BG_HEX]?.takeIf { isValidHex(it) } ?: "#F7F4FA",
                    surfaceHex = prefs[KEY_CUSTOM_SURF_HEX]?.takeIf { isValidHex(it) } ?: "#ECE4F5",
                    accentHex = prefs[KEY_CUSTOM_ACC_HEX]?.takeIf { isValidHex(it) } ?: "#BFA5DC",
                    textHex = prefs[KEY_CUSTOM_TXT_HEX]?.takeIf { isValidHex(it) } ?: "#4C3E5C",
                ),
                idleWindowSeconds = (prefs[KEY_IDLE_WINDOW_SEC] ?: IdleEvaluatorConfig.DEFAULT_WINDOW_SECONDS)
                    .coerceIn(IdleEvaluatorConfig.MIN_WINDOW_SECONDS, IdleEvaluatorConfig.MAX_WINDOW_SECONDS),
                idleCurrentThresholdMa = (prefs[KEY_IDLE_THRESHOLD_MA] ?: IdleEvaluatorConfig.DEFAULT_IDLE_THRESHOLD_MA)
                    .coerceAtLeast(0.0),
                verifyIdleCurrentWindow = prefs[KEY_VERIFY_IDLE_WINDOW] ?: true,
                bootFallbackEnabled = prefs[KEY_BOOT_FALLBACK] ?: false,
                activeProfileId = prefs[KEY_ACTIVE_PROFILE_ID]?.takeIf { it.isNotBlank() },
                showHomeTelemetryRow = prefs[KEY_HOME_SHOW_TELEMETRY] ?: true,
                showHomeQuickOnce = prefs[KEY_HOME_SHOW_QUICK_ONCE] ?: true,
                savedTempControl = run {
                    val fallback = SavedTempControlDefaults()
                    SavedTempControlDefaults(
                        cooldownTemp = (prefs[KEY_SAVED_TEMP_CT] ?: fallback.cooldownTemp).coerceIn(30, 50),
                        maxTemp = (prefs[KEY_SAVED_TEMP_MT] ?: fallback.maxTemp).coerceIn(40, 60),
                        maxTempPauseSeconds = (prefs[KEY_SAVED_TEMP_MTP] ?: fallback.maxTempPauseSeconds).coerceIn(10, 300),
                        resumeTemp = (prefs[KEY_SAVED_TEMP_RT] ?: fallback.resumeTemp).coerceIn(30, 59),
                        shutdownTemp = (prefs[KEY_SAVED_TEMP_ST] ?: fallback.shutdownTemp).coerceIn(35, 95),
                    )
                },
                switchRemarks = decodeStringMap(prefs[KEY_SWITCH_REMARKS_JSON]),
                switchOrder = decodeStringList(prefs[KEY_SWITCH_ORDER_JSON]),
            )
        }

    suspend fun setUnits(
        temperatureUnit: TemperatureUnit? = null,
        currentUnit: CurrentUnit? = null,
        voltageUnit: VoltageUnit? = null,
    ) {
        dataStore.edit { prefs ->
            temperatureUnit?.let { prefs[KEY_TEMP_UNIT] = it.name }
            currentUnit?.let { prefs[KEY_CURRENT_UNIT] = it.name }
            voltageUnit?.let { prefs[KEY_VOLTAGE_UNIT] = it.name }
        }
    }

    suspend fun setTheme(themeMode: ThemeMode, dynamicColorEnabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = themeMode.name
            prefs[KEY_DYNAMIC_COLOR] = dynamicColorEnabled
        }
    }

    suspend fun setSelectedThemeId(themeId: String) {
        val safeId = themeId.trim().ifEmpty { AccDeckPreferences.DEFAULT_THEME_ID }
        dataStore.edit { prefs ->
            prefs[KEY_SELECTED_THEME_ID] = safeId
            prefs[KEY_DYNAMIC_COLOR] = safeId == "dynamic"
        }
    }

    suspend fun setCustomPalette(palette: CustomPaletteColors) {
        dataStore.edit { prefs ->
            if (isValidHex(palette.bgHex)) prefs[KEY_CUSTOM_BG_HEX] = palette.bgHex.uppercase()
            if (isValidHex(palette.surfaceHex)) prefs[KEY_CUSTOM_SURF_HEX] = palette.surfaceHex.uppercase()
            if (isValidHex(palette.accentHex)) prefs[KEY_CUSTOM_ACC_HEX] = palette.accentHex.uppercase()
            if (isValidHex(palette.textHex)) prefs[KEY_CUSTOM_TXT_HEX] = palette.textHex.uppercase()
        }
    }

    suspend fun setHomeSlotVisibility(
        showTelemetryRow: Boolean? = null,
        showQuickOnce: Boolean? = null,
    ) {
        dataStore.edit { prefs ->
            showTelemetryRow?.let { prefs[KEY_HOME_SHOW_TELEMETRY] = it }
            showQuickOnce?.let { prefs[KEY_HOME_SHOW_QUICK_ONCE] = it }
        }
    }

    suspend fun setSavedTempControl(defaults: SavedTempControlDefaults) {
        dataStore.edit { prefs ->
            prefs[KEY_SAVED_TEMP_CT] = defaults.cooldownTemp.coerceIn(30, 50)
            prefs[KEY_SAVED_TEMP_MT] = defaults.maxTemp.coerceIn(40, 60)
            prefs[KEY_SAVED_TEMP_MTP] = defaults.maxTempPauseSeconds.coerceIn(10, 300)
            prefs[KEY_SAVED_TEMP_RT] = defaults.resumeTemp.coerceIn(30, 59)
            prefs[KEY_SAVED_TEMP_ST] = defaults.shutdownTemp.coerceIn(35, 95)
        }
    }

    suspend fun setSwitchRemark(switchId: String, remark: String) {
        val trimmedId = switchId.trim()
        if (trimmedId.isEmpty()) return
        val trimmedRemark = remark.trim()
        dataStore.edit { prefs ->
            val current = decodeStringMap(prefs[KEY_SWITCH_REMARKS_JSON]).toMutableMap()
            if (trimmedRemark.isEmpty()) {
                current.remove(trimmedId)
            } else {
                current[trimmedId] = trimmedRemark
            }
            prefs[KEY_SWITCH_REMARKS_JSON] = json.encodeToString(current)
        }
    }

    suspend fun setSwitchOrder(order: List<String>) {
        val cleaned = order.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        dataStore.edit { prefs ->
            prefs[KEY_SWITCH_ORDER_JSON] = json.encodeToString(cleaned)
        }
    }

    suspend fun setIdleDetection(
        windowSeconds: Int,
        thresholdMa: Double,
        verifyCurrentWindow: Boolean,
    ) {
        val clampedWindow = windowSeconds.coerceIn(
            IdleEvaluatorConfig.MIN_WINDOW_SECONDS,
            IdleEvaluatorConfig.MAX_WINDOW_SECONDS,
        )
        val clampedThreshold = if (thresholdMa.isFinite()) thresholdMa.coerceAtLeast(0.0) else 0.0
        dataStore.edit { prefs ->
            prefs[KEY_IDLE_WINDOW_SEC] = clampedWindow
            prefs[KEY_IDLE_THRESHOLD_MA] = clampedThreshold
            prefs[KEY_VERIFY_IDLE_WINDOW] = verifyCurrentWindow
        }
    }

    suspend fun setBootFallbackEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_BOOT_FALLBACK] = enabled
        }
    }

    suspend fun setActiveProfileId(profileId: String?) {
        dataStore.edit { prefs ->
            if (profileId.isNullOrBlank()) {
                prefs.remove(KEY_ACTIVE_PROFILE_ID)
            } else {
                prefs[KEY_ACTIVE_PROFILE_ID] = profileId
            }
        }
    }

    private inline fun <reified T : Enum<T>> parseEnum(raw: String): T? =
        enumValues<T>().firstOrNull { it.name == raw }

    private fun decodeStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching { json.decodeFromString<Map<String, String>>(raw) }.getOrDefault(emptyMap())
    }

    private fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    private fun isValidHex(raw: String): Boolean = HEX_COLOR_REGEX.matches(raw.trim())

    companion object {
        private const val DATASTORE_NAME = "accdeck_preferences"
        private val HEX_COLOR_REGEX = Regex("""^#[0-9A-Fa-f]{6}$""")
        private val json = Json { ignoreUnknownKeys = true }

        private val KEY_TEMP_UNIT = stringPreferencesKey("temperature_unit")
        private val KEY_CURRENT_UNIT = stringPreferencesKey("current_unit")
        private val KEY_VOLTAGE_UNIT = stringPreferencesKey("voltage_unit")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color_enabled")
        private val KEY_SELECTED_THEME_ID = stringPreferencesKey("selected_theme_id")
        private val KEY_CUSTOM_BG_HEX = stringPreferencesKey("custom_palette_bg_hex")
        private val KEY_CUSTOM_SURF_HEX = stringPreferencesKey("custom_palette_surface_hex")
        private val KEY_CUSTOM_ACC_HEX = stringPreferencesKey("custom_palette_accent_hex")
        private val KEY_CUSTOM_TXT_HEX = stringPreferencesKey("custom_palette_text_hex")
        private val KEY_IDLE_WINDOW_SEC = intPreferencesKey("idle_window_seconds")
        private val KEY_IDLE_THRESHOLD_MA = doublePreferencesKey("idle_current_threshold_ma")
        private val KEY_VERIFY_IDLE_WINDOW = booleanPreferencesKey("verify_idle_current_window")
        private val KEY_BOOT_FALLBACK = booleanPreferencesKey("boot_fallback_enabled")
        private val KEY_ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        private val KEY_HOME_SHOW_TELEMETRY = booleanPreferencesKey("home_show_telemetry_row")
        private val KEY_HOME_SHOW_QUICK_ONCE = booleanPreferencesKey("home_show_quick_once")
        private val KEY_SAVED_TEMP_CT = intPreferencesKey("saved_temp_cooldown")
        private val KEY_SAVED_TEMP_MT = intPreferencesKey("saved_temp_max")
        private val KEY_SAVED_TEMP_MTP = intPreferencesKey("saved_temp_pause_sec")
        private val KEY_SAVED_TEMP_RT = intPreferencesKey("saved_temp_resume")
        private val KEY_SAVED_TEMP_ST = intPreferencesKey("saved_temp_shutdown")
        private val KEY_SWITCH_REMARKS_JSON = stringPreferencesKey("switch_remarks_json")
        private val KEY_SWITCH_ORDER_JSON = stringPreferencesKey("switch_order_json")

        fun create(
            context: Context,
            scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        ): PreferencesRepository {
            val store = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = scope,
                produceFile = { context.applicationContext.preferencesDataStoreFile(DATASTORE_NAME) },
            )
            return PreferencesRepository(store)
        }

        fun createForFile(
            file: File,
            scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        ): PreferencesRepository {
            val store = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = scope,
                produceFile = { file },
            )
            return PreferencesRepository(store)
        }
    }
}
