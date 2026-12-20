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
import java.io.File
import java.io.IOException

enum class TemperatureUnit { CELSIUS, FAHRENHEIT }
enum class CurrentUnit { MILLIAMPS, AMPS }
enum class VoltageUnit { VOLTS, MILLIVOLTS }
enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * AccDeck 应用偏好模型（全部默认值与 ADR-0008 / ADR-0010 / ADR-0015 对齐）。
 */
data class AccDeckPreferences(
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    val currentUnit: CurrentUnit = CurrentUnit.MILLIAMPS,
    val voltageUnit: VoltageUnit = VoltageUnit.VOLTS,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColorEnabled: Boolean = true,
    val idleWindowSeconds: Int = IdleEvaluatorConfig.DEFAULT_WINDOW_SECONDS,
    val idleCurrentThresholdMa: Double = IdleEvaluatorConfig.DEFAULT_IDLE_THRESHOLD_MA,
    val verifyIdleCurrentWindow: Boolean = true,
    val bootFallbackEnabled: Boolean = false,
    val activeProfileId: String? = null,
) {
    fun toIdleEvaluatorConfig(): IdleEvaluatorConfig = IdleEvaluatorConfig(
        windowDurationSeconds = idleWindowSeconds.coerceIn(
            IdleEvaluatorConfig.MIN_WINDOW_SECONDS,
            IdleEvaluatorConfig.MAX_WINDOW_SECONDS,
        ),
        idleCurrentThresholdMa = idleCurrentThresholdMa.coerceAtLeast(0.0),
        verifyCurrentWindow = verifyIdleCurrentWindow,
    )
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
                idleWindowSeconds = (prefs[KEY_IDLE_WINDOW_SEC] ?: IdleEvaluatorConfig.DEFAULT_WINDOW_SECONDS)
                    .coerceIn(IdleEvaluatorConfig.MIN_WINDOW_SECONDS, IdleEvaluatorConfig.MAX_WINDOW_SECONDS),
                idleCurrentThresholdMa = (prefs[KEY_IDLE_THRESHOLD_MA] ?: IdleEvaluatorConfig.DEFAULT_IDLE_THRESHOLD_MA)
                    .coerceAtLeast(0.0),
                verifyIdleCurrentWindow = prefs[KEY_VERIFY_IDLE_WINDOW] ?: true,
                bootFallbackEnabled = prefs[KEY_BOOT_FALLBACK] ?: false,
                activeProfileId = prefs[KEY_ACTIVE_PROFILE_ID]?.takeIf { it.isNotBlank() },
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

    companion object {
        private const val DATASTORE_NAME = "accdeck_preferences"

        private val KEY_TEMP_UNIT = stringPreferencesKey("temperature_unit")
        private val KEY_CURRENT_UNIT = stringPreferencesKey("current_unit")
        private val KEY_VOLTAGE_UNIT = stringPreferencesKey("voltage_unit")
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color_enabled")
        private val KEY_IDLE_WINDOW_SEC = intPreferencesKey("idle_window_seconds")
        private val KEY_IDLE_THRESHOLD_MA = doublePreferencesKey("idle_current_threshold_ma")
        private val KEY_VERIFY_IDLE_WINDOW = booleanPreferencesKey("verify_idle_current_window")
        private val KEY_BOOT_FALLBACK = booleanPreferencesKey("boot_fallback_enabled")
        private val KEY_ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")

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
