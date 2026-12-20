package io.github.kryxion.accdeck.data.local

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.dataStoreFile
import io.github.kryxion.accdeck.domain.model.AccConfigPatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets

/**
 * 单条本地情景配置（Profile）。
 * ADR-0008 / ADR-0015：`name` 与 `note` 仅存于本地 JSON，绝不拼入任何 Root Shell 命令。
 */
@Serializable
data class AccProfile(
    val id: String,
    val name: String,
    val note: String = "",
    val config: AccConfigPatch,
    val updatedAtEpochMs: Long,
)

/**
 * Jetpack DataStore 强类型 Profiles JSON 根模型（带 schemaVersion，直接复用至 v1.1 SAF 导入导出）。
 */
@Serializable
data class ProfilesStore(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val profiles: List<AccProfile> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * ProfilesStore 的 kotlinx.serialization JSON Serializer。
 */
object ProfilesSerializer : Serializer<ProfilesStore> {

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    override val defaultValue: ProfilesStore = ProfilesStore()

    override suspend fun readFrom(input: InputStream): ProfilesStore = withContext(Dispatchers.IO) {
        val text = input.readBytes().toString(StandardCharsets.UTF_8)
        if (text.isBlank()) {
            return@withContext defaultValue
        }
        try {
            json.decodeFromString(ProfilesStore.serializer(), text)
        } catch (e: SerializationException) {
            throw CorruptionException("Unable to deserialize ProfilesStore JSON", e)
        } catch (e: IllegalArgumentException) {
            throw CorruptionException("Invalid ProfilesStore JSON payload", e)
        }
    }

    override suspend fun writeTo(t: ProfilesStore, output: OutputStream) = withContext(Dispatchers.IO) {
        val encoded = json.encodeToString(ProfilesStore.serializer(), t)
        output.write(encoded.toByteArray(StandardCharsets.UTF_8))
    }
}

/**
 * Profiles 情景持久化仓库（ADR-0015）。
 */
class ProfilesRepository(
    private val dataStore: DataStore<ProfilesStore>,
) {

    val store: Flow<ProfilesStore> = dataStore.data

    suspend fun getSnapshot(): ProfilesStore = dataStore.data.first()

    suspend fun findById(id: String): AccProfile? =
        getSnapshot().profiles.firstOrNull { it.id == id }

    suspend fun upsertProfile(profile: AccProfile) {
        require(profile.id.isNotBlank()) { "Profile id must not be blank" }
        require(profile.name.isNotBlank()) { "Profile name must not be blank" }
        dataStore.updateData { current ->
            val updated = current.profiles.filterNot { it.id == profile.id } + profile
            current.copy(
                schemaVersion = ProfilesStore.CURRENT_SCHEMA_VERSION,
                profiles = updated.sortedByDescending { it.updatedAtEpochMs },
            )
        }
    }

    suspend fun renameProfile(id: String, newName: String, updatedAtEpochMs: Long): Boolean {
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty()) { "Profile name must not be blank" }
        var found = false
        dataStore.updateData { current ->
            val updated = current.profiles.map { item ->
                if (item.id == id) {
                    found = true
                    item.copy(name = trimmed, updatedAtEpochMs = updatedAtEpochMs)
                } else {
                    item
                }
            }
            current.copy(profiles = updated)
        }
        return found
    }

    suspend fun deleteProfile(id: String): Boolean {
        var removed = false
        dataStore.updateData { current ->
            val filtered = current.profiles.filterNot { item ->
                val match = item.id == id
                if (match) removed = true
                match
            }
            current.copy(profiles = filtered)
        }
        return removed
    }

    companion object {
        private const val DATASTORE_FILE_NAME = "accdeck_profiles.json"

        fun create(
            context: Context,
            scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        ): ProfilesRepository {
            val store = DataStoreFactory.create(
                serializer = ProfilesSerializer,
                corruptionHandler = ReplaceFileCorruptionHandler { ProfilesStore() },
                scope = scope,
                produceFile = { context.applicationContext.dataStoreFile(DATASTORE_FILE_NAME) },
            )
            return ProfilesRepository(store)
        }

        fun createForFile(
            file: File,
            scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
        ): ProfilesRepository {
            val store = DataStoreFactory.create(
                serializer = ProfilesSerializer,
                corruptionHandler = ReplaceFileCorruptionHandler { ProfilesStore() },
                scope = scope,
                produceFile = { file },
            )
            return ProfilesRepository(store)
        }
    }
}
