package com.attendance.core.data.override

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** 基于 Preferences DataStore 的人工修订仓库。 */
class DataStoreOverrideRepository(private val dataStore: DataStore<Preferences>) : OverrideRepository {
    override fun observe(employeeKey: String): Flow<OverrideSnapshot> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> snapshotOf(preferences[OVERRIDES_KEY], employeeKey) }

    override suspend fun replace(employeeKey: String, overrides: List<StoredDayOverride>) {
        require(employeeKey.isNotBlank()) { "员工标识不能为空" }
        dataStore.edit { preferences ->
            val current = decode(preferences[OVERRIDES_KEY])
            preferences[OVERRIDES_KEY] = OverrideCodec.encode(
                current + (employeeKey to overrides.sortedBy { it.workDate }),
            )
        }
    }

    override suspend fun upsert(employeeKey: String, override: StoredDayOverride) {
        require(employeeKey.isNotBlank()) { "员工标识不能为空" }
        dataStore.edit { preferences ->
            val current = decode(preferences[OVERRIDES_KEY])
            val employee = current[employeeKey].orEmpty()
                .filterNot { it.workDate == override.workDate } + override
            preferences[OVERRIDES_KEY] = OverrideCodec.encode(
                current + (employeeKey to employee.sortedBy { it.workDate }),
            )
        }
    }

    override suspend fun remove(employeeKey: String, workDate: String) {
        require(employeeKey.isNotBlank()) { "员工标识不能为空" }
        dataStore.edit { preferences ->
            val current = decode(preferences[OVERRIDES_KEY])
            val employee = current[employeeKey].orEmpty().filterNot { it.workDate == workDate }
            val updated = if (employee.isEmpty()) current - employeeKey else current + (employeeKey to employee)
            preferences[OVERRIDES_KEY] = OverrideCodec.encode(updated)
        }
    }

    override suspend fun clear(employeeKey: String) {
        require(employeeKey.isNotBlank()) { "员工标识不能为空" }
        dataStore.edit { preferences ->
            val current = decode(preferences[OVERRIDES_KEY])
            preferences[OVERRIDES_KEY] = OverrideCodec.encode(current - employeeKey)
        }
    }

    /** 把已保存文本转换为读取结果，坏数据只影响读取而不覆盖原内容。 */
    private fun snapshotOf(raw: String?, employeeKey: String): OverrideSnapshot {
        if (raw == null) return OverrideSnapshot(emptyList())
        return runCatching {
            OverrideSnapshot(OverrideCodec.decode(raw)[employeeKey].orEmpty().sortedBy { it.workDate })
        }.getOrElse { OverrideSnapshot(emptyList(), LOAD_ERROR) }
    }

    /** 解码已保存内容；空内容或损坏内容返回空映射，允许用户重新保存恢复。 */
    private fun decode(raw: String?): Map<String, List<StoredDayOverride>> =
        if (raw == null) emptyMap() else runCatching { OverrideCodec.decode(raw) }.getOrDefault(emptyMap())

    companion object {
        /** 偏好键。 */
        val OVERRIDES_KEY: Preferences.Key<String> = stringPreferencesKey("attendance.overrides.v1")

        /** 已保存内容无法读取时的提示。 */
        const val LOAD_ERROR: String = "保存的人工修订无法读取，已暂不应用；请重新保存修订。"
    }
}
