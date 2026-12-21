package io.github.kryxion.accdeck.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.InterProcessCoordinator
import androidx.datastore.core.ReadScope
import androidx.datastore.core.Serializer
import androidx.datastore.core.Storage
import androidx.datastore.core.StorageConnection
import androidx.datastore.core.WriteScope
import androidx.datastore.core.createSingleProcessCoordinator
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.github.kryxion.accdeck.domain.model.AccConfigPatch
import io.github.kryxion.accdeck.domain.model.ApplyRule
import io.github.kryxion.accdeck.domain.model.BattStatusOverride
import io.github.kryxion.accdeck.domain.model.ChargingSwitchSpec
import io.github.kryxion.accdeck.domain.model.IdleModePriority
import io.github.kryxion.accdeck.domain.model.SwitchTriplet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption

class DataStorePersistenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun preferencesRepository_defaultsAndClampedUpdatesPersist() = runTest {
        val store = InMemoryPreferencesDataStore()
        val repo = PreferencesRepository(store)

        val defaults = repo.preferences.first()
        assertEquals(TemperatureUnit.CELSIUS, defaults.temperatureUnit)
        assertEquals(CurrentUnit.MILLIAMPS, defaults.currentUnit)
        assertEquals(VoltageUnit.VOLTS, defaults.voltageUnit)
        assertEquals(30, defaults.idleWindowSeconds)
        assertEquals(50.0, defaults.idleCurrentThresholdMa, 0.01)
        assertTrue(defaults.verifyIdleCurrentWindow)
        assertFalse(defaults.bootFallbackEnabled)
        assertNull(defaults.activeProfileId)

        repo.setUnits(TemperatureUnit.FAHRENHEIT, CurrentUnit.AMPS, VoltageUnit.MILLIVOLTS)
        repo.setTheme(ThemeMode.DARK, dynamicColorEnabled = false)
        // 超出范围的窗口秒数应自动钳位到 15..60
        repo.setIdleDetection(windowSeconds = 5, thresholdMa = 35.0, verifyCurrentWindow = true)
        repo.setBootFallbackEnabled(true)
        repo.setActiveProfileId("gaming-bypass")

        val updated = repo.preferences.first()
        assertEquals(TemperatureUnit.FAHRENHEIT, updated.temperatureUnit)
        assertEquals(CurrentUnit.AMPS, updated.currentUnit)
        assertEquals(VoltageUnit.MILLIVOLTS, updated.voltageUnit)
        assertEquals(ThemeMode.DARK, updated.themeMode)
        assertFalse(updated.dynamicColorEnabled)
        assertEquals(15, updated.idleWindowSeconds)
        assertEquals(35.0, updated.idleCurrentThresholdMa, 0.01)
        assertTrue(updated.bootFallbackEnabled)
        assertEquals("gaming-bypass", updated.activeProfileId)

        // 上限钳位测试（120 -> 60）与清空 activeProfileId
        repo.setIdleDetection(windowSeconds = 120, thresholdMa = -10.0, verifyCurrentWindow = false)
        repo.setActiveProfileId(null)
        val upperClamped = repo.preferences.first()
        assertEquals(60, upperClamped.idleWindowSeconds)
        assertEquals(0.0, upperClamped.idleCurrentThresholdMa, 0.01)
        assertFalse(upperClamped.verifyIdleCurrentWindow)
        assertNull(upperClamped.activeProfileId)

        val evalCfg = upperClamped.toIdleEvaluatorConfig()
        assertEquals(60, evalCfg.windowDurationSeconds)
        assertEquals(0.0, evalCfg.idleCurrentThresholdMa, 0.01)
        assertFalse(evalCfg.verifyCurrentWindow)
    }

    @Test
    fun preferencesRepository_stage3bUiAndTempDefaultsPersist() = runTest {
        val store = InMemoryPreferencesDataStore()
        val repo = PreferencesRepository(store)

        val defaults = repo.preferences.first()
        assertEquals("peach", defaults.selectedThemeId)
        assertTrue(defaults.showHomeTelemetryRow)
        assertTrue(defaults.showHomeQuickOnce)
        assertEquals(40, defaults.savedTempControl.cooldownTemp)
        assertEquals(45, defaults.savedTempControl.maxTemp)
        assertEquals(40, defaults.savedTempControl.resumeTemp)
        assertEquals(90, defaults.savedTempControl.maxTempPauseSeconds)
        assertEquals(65, defaults.savedTempControl.shutdownTemp)
        assertTrue(defaults.switchRemarks.isEmpty())
        assertTrue(defaults.switchOrder.isEmpty())

        repo.setSelectedThemeId("sakura")
        repo.setCustomPalette(
            CustomPaletteColors(
                bgHex = "#faf4f8",
                surfaceHex = "#f1e3ec",
                accentHex = "#d89ec4",
                textHex = "#513847",
            ),
        )
        repo.setHomeSlotVisibility(showTelemetryRow = false, showQuickOnce = true)
        repo.setSavedTempControl(
            SavedTempControlDefaults(
                cooldownTemp = 42,
                maxTemp = 48,
                maxTempPauseSeconds = 120,
                resumeTemp = 43,
            ),
        )
        repo.setSwitchRemark("bbc/charging_enabled 1 0", "主力旁路")
        repo.setSwitchOrder(listOf("battery/input_suspend 0 1", "bbc/charging_enabled 1 0"))

        val updated = repo.preferences.first()
        assertEquals("sakura", updated.selectedThemeId)
        assertEquals("#FAF4F8", updated.customPalette.bgHex)
        assertEquals("#D89EC4", updated.customPalette.accentHex)
        assertFalse(updated.showHomeTelemetryRow)
        assertTrue(updated.showHomeQuickOnce)
        assertEquals(42, updated.savedTempControl.cooldownTemp)
        assertEquals(48, updated.savedTempControl.maxTemp)
        assertEquals(120, updated.savedTempControl.maxTempPauseSeconds)
        assertEquals(43, updated.savedTempControl.resumeTemp)
        assertEquals("主力旁路", updated.switchRemarks["bbc/charging_enabled 1 0"])
        assertEquals(
            listOf("battery/input_suspend 0 1", "bbc/charging_enabled 1 0"),
            updated.switchOrder,
        )

        // 清空备注应移除键
        repo.setSwitchRemark("bbc/charging_enabled 1 0", "   ")
        assertFalse(repo.preferences.first().switchRemarks.containsKey("bbc/charging_enabled 1 0"))
    }

    @Test
    fun profilesRepository_crudAndJsonSerializationRoundTripOnDisk() = runTest {
        val file = File(tempFolder.root, "test_profiles.json")
        val scope1 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val repo1 = ProfilesRepository(createJvmProfilesDataStore(file, scope1))
            assertEquals(ProfilesStore.CURRENT_SCHEMA_VERSION, repo1.getSnapshot().schemaVersion)
            assertTrue(repo1.getSnapshot().profiles.isEmpty())

            val profile = AccProfile(
                id = "gaming-1",
                name = "游戏旁路",
                note = "锁组合开关，80% 停充",
                config = AccConfigPatch(
                    resumeCapacity = 75,
                    pauseCapacity = 80,
                    maxTemp = 45,
                    resumeTemp = 38,
                    chargingSwitch = ChargingSwitchSpec(
                        triplets = listOf(
                            SwitchTriplet("battery/input_suspend", "0", "1"),
                            SwitchTriplet("main/cool_mode", "0", "1"),
                        ),
                        isLocked = true,
                    ),
                    prioritizeBattIdleMode = IdleModePriority.TRUE,
                    battStatusOverride = BattStatusOverride.IDLE,
                    applyOnPlug = listOf(ApplyRule("battery/constant_charge_current_max", "2000000")),
                ),
                updatedAtEpochMs = 1_700_000_000_000L,
            )

            repo1.upsertProfile(profile)
            assertTrue(file.isFile)
            val rawJson = file.readText(StandardCharsets.UTF_8)
            assertTrue(rawJson.contains("\"schemaVersion\": 1"))
            assertTrue(rawJson.contains("游戏旁路"))

            val stored = repo1.findById("gaming-1")
            assertEquals("游戏旁路", stored?.name)
            assertEquals(2, stored?.config?.chargingSwitch?.triplets?.size)
            assertEquals(true, stored?.config?.chargingSwitch?.isLocked)

            assertTrue(repo1.renameProfile("gaming-1", "通宵旁路", 1_700_000_005_000L))
            assertEquals("通宵旁路", repo1.findById("gaming-1")?.name)
        } finally {
            scope1.cancel()
        }

        // 模拟进程重启，重新从同一磁盘 JSON 文件加载并验证删除
        val scope2 = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val repo2 = ProfilesRepository(createJvmProfilesDataStore(file, scope2))
            val reloaded = repo2.findById("gaming-1")
            assertEquals("通宵旁路", reloaded?.name)
            assertEquals(BattStatusOverride.IDLE, reloaded?.config?.battStatusOverride)

            assertTrue(repo2.deleteProfile("gaming-1"))
            assertNull(repo2.findById("gaming-1"))
        } finally {
            scope2.cancel()
        }
    }

    @Test
    fun profilesRepository_recoversGracefullyFromCorruptedJson() = runTest {
        val file = File(tempFolder.root, "corrupted_profiles.json")
        file.writeText("{not valid json!!!", StandardCharsets.UTF_8)
        val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
        try {
            val repo = ProfilesRepository(createJvmProfilesDataStore(file, scope))
            val snapshot = repo.getSnapshot()
            assertEquals(ProfilesStore.CURRENT_SCHEMA_VERSION, snapshot.schemaVersion)
            assertTrue(snapshot.profiles.isEmpty())
            // 验证磁盘损坏文件已被自动修复为有效 JSON
            val repairedJson = file.readText(StandardCharsets.UTF_8)
            assertTrue(repairedJson.contains("\"schemaVersion\": 1"))
        } finally {
            scope.cancel()
        }
    }

    private fun createJvmProfilesDataStore(
        file: File,
        scope: CoroutineScope,
    ): DataStore<ProfilesStore> = DataStoreFactory.create(
        storage = JvmAtomicFileStorage(file, ProfilesSerializer),
        corruptionHandler = ReplaceFileCorruptionHandler { ProfilesStore() },
        scope = scope,
    )

    /**
     * 跨平台（Windows/Linux/macOS）JVM 单测用原子文件 Storage：
     * 使用 JDK 标准 `Files.move(..., REPLACE_EXISTING)` 规避纯 JVM 单测下
     * `Build.VERSION.SDK_INT == 0` 导致 DataStore Android 回退 `File.renameTo` 在 Windows 无法覆盖已有文件的问题。
     */
    private class JvmAtomicFileStorage<T>(
        private val file: File,
        private val serializer: Serializer<T>,
    ) : Storage<T> {
        private val lock = Mutex()

        override fun createConnection(): StorageConnection<T> = object : StorageConnection<T> {
            override val coordinator: InterProcessCoordinator =
                createSingleProcessCoordinator(file.absolutePath)

            override suspend fun <R> readScope(block: suspend ReadScope<T>.(locked: Boolean) -> R): R {
                val readScope = object : ReadScope<T> {
                    override suspend fun readData(): T {
                        if (!file.exists()) return serializer.defaultValue
                        return FileInputStream(file).use { input -> serializer.readFrom(input) }
                    }

                    override fun close() = Unit
                }
                return lock.withLock { block(readScope, true) }
            }

            override suspend fun writeScope(block: suspend WriteScope<T>.() -> Unit) {
                lock.withLock {
                    val writeScope = object : WriteScope<T> {
                        override suspend fun readData(): T {
                            if (!file.exists()) return serializer.defaultValue
                            return FileInputStream(file).use { input -> serializer.readFrom(input) }
                        }

                        override suspend fun writeData(value: T) {
                            file.parentFile?.mkdirs()
                            val tmp = File(file.parentFile, "${file.name}.tmp")
                            FileOutputStream(tmp).use { output ->
                                serializer.writeTo(value, output)
                                output.fd.sync()
                            }
                            Files.move(
                                tmp.toPath(),
                                file.toPath(),
                                StandardCopyOption.REPLACE_EXISTING,
                            )
                        }

                        override fun close() = Unit
                    }
                    block(writeScope)
                }
            }

            override fun close() = Unit
        }
    }

    private class InMemoryPreferencesDataStore : DataStore<Preferences> {
        private val mutex = Mutex()
        private val state = MutableStateFlow(emptyPreferences())

        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            mutex.withLock {
                val updated = transform(state.value)
                state.value = updated
                updated
            }
    }
}
