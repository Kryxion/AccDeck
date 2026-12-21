package io.github.kryxion.accdeck.data.acc

import io.github.kryxion.accdeck.data.root.ShellExecutor
import io.github.kryxion.accdeck.domain.model.AccInstallation
import java.io.File
import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale

enum class BackupLocation {
    PRIMARY_FILES_DIR,
    MIRROR_ACC_DATA,
    BOTH,
}

data class ConfigBackupEntry(
    val fileName: String,
    val createdAtEpochMs: Long,
    val location: BackupLocation,
    val primaryFile: File? = null,
    val mirrorPath: String? = null,
)

data class DualBackupResult(
    val entry: ConfigBackupEntry,
    val mirrorSucceeded: Boolean,
    val mirrorWarning: String? = null,
)

/**
 * `config.txt` 双落点滚动备份管理器（ADR-0015）：
 * - 主备份：`filesDir/config_backups/`（免 Root 快速读写，抗 ACC 卸载清空 `acc-data`），默认滚动保留 5 份；
 * - 次级镜像：`/data/adb/vr25/acc-data/accdeck-backups/`（Root 同步写入，抗重装 AccDeck），默认滚动保留 5 份；
 * - 次级镜像失败不阻断主备份，仅返回告警。
 */
class ConfigBackupManager(
    private val primaryDir: File,
    private val shell: ShellExecutor,
    private val commandBuilder: AccCommandBuilder,
    private val mirrorDir: String = AccInstallation.DEFAULT_MIRROR_BACKUP_DIR,
    private val maxBackupsPerLocation: Int = DEFAULT_MAX_BACKUPS,
    private val clock: Clock = Clock.systemUTC(),
) {

    init {
        require(maxBackupsPerLocation > 0) { "maxBackupsPerLocation must be positive" }
        AccInputValidator.validateAbsolutePath(mirrorDir)
    }

    /**
     * 执行双落点备份。主备份失败将抛出异常以阻断后续配置写入；次级镜像失败仅记录告警。
     */
    suspend fun createBackup(configContent: String, tag: String = "auto"): DualBackupResult {
        val safeTag = sanitizeTag(tag)
        val now = clock.instant()
        val epochMs = now.toEpochMilli()
        val fileName = buildFileName(now, epochMs, safeTag)
        AccInputValidator.validateBackupFileName(fileName)

        // 1. 写入主备份（filesDir/config_backups/）并原子替换
        if (!primaryDir.exists() && !primaryDir.mkdirs()) {
            throw IllegalStateException("Failed to create primary backup directory: ${primaryDir.absolutePath}")
        }
        val primaryFile = File(primaryDir, fileName)
        val tempFile = File(primaryDir, "$fileName.tmp")
        tempFile.writeText(configContent, StandardCharsets.UTF_8)
        if (!tempFile.renameTo(primaryFile)) {
            primaryFile.writeText(configContent, StandardCharsets.UTF_8)
            tempFile.delete()
        }
        prunePrimaryBackups()

        // 2. 写入次级镜像（/data/adb/vr25/acc-data/accdeck-backups/），失败仅告警
        val mirrorPath = "$mirrorDir/$fileName"
        val base64 = Base64.getEncoder().encodeToString(configContent.toByteArray(StandardCharsets.UTF_8))
        val mirrorResult = runCatching {
            val writeRes = shell.exec(commandBuilder.writeBase64File(mirrorPath, base64, createParentDir = true))
            if (!writeRes.isSuccess) {
                throw IllegalStateException(
                    "Mirror backup write failed (exit=${writeRes.exitCode}): ${writeRes.stderrText}",
                )
            }
            pruneMirrorBackups()
        }

        val mirrorOk = mirrorResult.isSuccess
        val warning = mirrorResult.exceptionOrNull()?.message

        val entry = ConfigBackupEntry(
            fileName = fileName,
            createdAtEpochMs = epochMs,
            location = if (mirrorOk) BackupLocation.BOTH else BackupLocation.PRIMARY_FILES_DIR,
            primaryFile = primaryFile,
            mirrorPath = if (mirrorOk) mirrorPath else null,
        )
        return DualBackupResult(
            entry = entry,
            mirrorSucceeded = mirrorOk,
            mirrorWarning = warning,
        )
    }

    /**
     * 合并列出主备份与次级镜像中的历史备份（按文件名去重，按时间倒序）。
     */
    suspend fun listBackups(): List<ConfigBackupEntry> {
        val primaryFiles = primaryDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(BACKUP_SUFFIX) }
            ?.associateBy { it.name }
            .orEmpty()

        val mirrorNames = runCatching {
            val listRes = shell.exec(commandBuilder.listBackupFiles(mirrorDir))
            if (listRes.isSuccess) {
                listRes.stdout
                    .map { it.trim() }
                    .filter { it.endsWith(BACKUP_SUFFIX) && runCatching { AccInputValidator.validateBackupFileName(it) }.isSuccess }
                    .toSet()
            } else {
                emptySet()
            }
        }.getOrDefault(emptySet())

        val allNames = (primaryFiles.keys + mirrorNames).sortedDescending()
        return allNames.map { name ->
            val pFile = primaryFiles[name]
            val hasMirror = name in mirrorNames
            val loc = when {
                pFile != null && hasMirror -> BackupLocation.BOTH
                pFile != null -> BackupLocation.PRIMARY_FILES_DIR
                else -> BackupLocation.MIRROR_ACC_DATA
            }
            ConfigBackupEntry(
                fileName = name,
                createdAtEpochMs = extractEpochMs(name) ?: pFile?.lastModified() ?: 0L,
                location = loc,
                primaryFile = pFile,
                mirrorPath = if (hasMirror) "$mirrorDir/$name" else null,
            )
        }
    }

    /**
     * 读取指定备份的完整文本内容（优先读主备份，若仅镜像存在则经 Root 读取镜像）。
     */
    suspend fun readBackupContent(entry: ConfigBackupEntry): String? {
        entry.primaryFile?.takeIf { it.isFile }?.let { file ->
            return file.readText(StandardCharsets.UTF_8)
        }
        val mirrorPath = entry.mirrorPath ?: return null
        val res = shell.exec(commandBuilder.readFileIfExists(mirrorPath))
        return if (res.isSuccess) res.stdoutText else null
    }

    /**
     * 精准删除指定历史备份（同时清理主备份与次级镜像中的对应文件）。
     */
    suspend fun deleteBackup(entry: ConfigBackupEntry): Boolean {
        var deletedAny = false
        entry.primaryFile?.takeIf { it.exists() }?.let { file ->
            if (file.delete()) {
                deletedAny = true
            }
        }
        if (entry.mirrorPath != null) {
            val res = runCatching {
                shell.exec(commandBuilder.removeBackupFiles(mirrorDir, listOf(entry.fileName)))
            }.getOrNull()
            if (res?.isSuccess == true) {
                deletedAny = true
            }
        }
        return deletedAny
    }

    private fun prunePrimaryBackups() {
        val backups = primaryDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(BACKUP_SUFFIX) }
            ?.sortedByDescending { it.name }
            ?: return

        if (backups.size > maxBackupsPerLocation) {
            backups.drop(maxBackupsPerLocation).forEach { obsolete ->
                obsolete.delete()
            }
        }
    }

    private suspend fun pruneMirrorBackups() {
        val listRes = shell.exec(commandBuilder.listBackupFiles(mirrorDir))
        if (!listRes.isSuccess) return
        val validFiles = listRes.stdout
            .map { it.trim() }
            .filter { it.endsWith(BACKUP_SUFFIX) && runCatching { AccInputValidator.validateBackupFileName(it) }.isSuccess }
            .sortedDescending()

        if (validFiles.size > maxBackupsPerLocation) {
            val obsolete = validFiles.drop(maxBackupsPerLocation)
            shell.exec(commandBuilder.removeBackupFiles(mirrorDir, obsolete))
        }
    }

    private fun buildFileName(instant: Instant, epochMs: Long, safeTag: String): String {
        val ts = FILE_TS_FORMAT.format(instant)
        val millis = (epochMs % 1000L).toString().padStart(3, '0')
        return "config_${ts}_${millis}_${safeTag}$BACKUP_SUFFIX"
    }

    private fun sanitizeTag(tag: String): String {
        val cleaned = tag.lowercase(Locale.US).replace(Regex("[^a-z0-9_-]"), "")
        return cleaned.ifEmpty { "auto" }.take(24)
    }

    private fun extractEpochMs(fileName: String): Long? {
        val match = FILE_TS_REGEX.find(fileName) ?: return null
        return runCatching {
            val baseInstant = Instant.from(FILE_TS_FORMAT.parse(match.groupValues[1]))
            val millis = match.groupValues[2].toLong()
            baseInstant.toEpochMilli() + millis
        }.getOrNull()
    }

    companion object {
        const val DEFAULT_MAX_BACKUPS = 5
        const val BACKUP_SUFFIX = ".txt"
        private val FILE_TS_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)
            .withZone(ZoneOffset.UTC)
        private val FILE_TS_REGEX = Regex("""^config_(\d{8}_\d{6})_(\d{3})_""")
    }
}
