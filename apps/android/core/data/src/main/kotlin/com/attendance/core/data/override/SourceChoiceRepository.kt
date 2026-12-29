package com.attendance.core.data.override

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json

/** 来源冲突选择仓库，按员工和日期保存选中的内容标识。 */
interface SourceChoiceRepository {
    /** 读取全部已保存选择；内容损坏时返回空映射。 */
    suspend fun load(): Map<String, Map<String, String>>

    /** 用给定内容替换全部选择。 */
    suspend fun replace(choices: Map<String, Map<String, String>>)
}

/** 基于 Preferences DataStore 的来源冲突选择仓库。 */
class DataStoreSourceChoiceRepository(private val dataStore: DataStore<Preferences>) : SourceChoiceRepository {
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun load(): Map<String, Map<String, String>> {
        val raw = runCatching { dataStore.data.first()[CHOICES_KEY] }.getOrNull()
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, Map<String, String>>>(raw)
                .filterKeys { it.isNotBlank() }
                .mapValues { (_, values) -> values.filterKeys { it.isNotBlank() } }
        }.getOrDefault(emptyMap())
    }

    override suspend fun replace(choices: Map<String, Map<String, String>>) {
        val normalized = choices
            .filterKeys { it.isNotBlank() }
            .mapValues { (_, values) -> values.filterKeys { it.isNotBlank() } }
        dataStore.edit { preferences ->
            preferences[CHOICES_KEY] = json.encodeToString(normalized)
        }
    }

    companion object {
        /** 偏好键。 */
        val CHOICES_KEY: Preferences.Key<String> = stringPreferencesKey("attendance.source.choices.v1")
    }
}
