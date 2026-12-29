package com.attendance.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.attendance.core.model.CalculationSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/**
 * 基于 Preferences DataStore 的系统配置仓库。
 *
 * 配置以带版本号的 JSON 文本保存。只有通过校验的配置才会写入；读取时发现内容损坏或不再
 * 满足校验规则时回退到默认值并附带提示，避免错误配置直接进入计算。
 *
 * @param dataStore 偏好存储实例，由 [SettingsDataStoreFactory] 创建。
 */
class DataStoreSettingsRepository(private val dataStore: DataStore<Preferences>) : SettingsRepository {
    override val settings: Flow<SettingsSnapshot> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> snapshotOf(preferences[SETTINGS_KEY]) }

    override suspend fun update(settings: CalculationSettings) {
        val issues = SettingsValidator.validate(settings)
        require(issues.isEmpty()) { issues.first().message }
        dataStore.edit { preferences -> preferences[SETTINGS_KEY] = SettingsCodec.encode(settings) }
    }

    override suspend fun reset() {
        dataStore.edit { preferences -> preferences.remove(SETTINGS_KEY) }
    }

    /**
     * 把已保存文本转换为读取结果。
     *
     * Args:
     *     raw: 已保存的 JSON 文本，尚未保存时为 null。
     *
     * Returns:
     *     可用配置；内容无法解析或未通过校验时为默认值并附带提示。
     */
    private fun snapshotOf(raw: String?): SettingsSnapshot {
        if (raw == null) return SettingsSnapshot(CalculationSettings())
        return try {
            val stored = SettingsCodec.decode(raw)
            val issues = SettingsValidator.validate(stored)
            require(issues.isEmpty()) { issues.first().message }
            SettingsSnapshot(stored)
        } catch (error: IllegalArgumentException) {
            SettingsSnapshot(CalculationSettings(), LOAD_ERROR)
        }
    }

    companion object {
        /** 偏好键沿用桌面端本地存储键名，方便两端核对配置内容。 */
        val SETTINGS_KEY: Preferences.Key<String> = stringPreferencesKey("attendance.settings.v1")

        /** 已保存内容无法读取时的提示。 */
        const val LOAD_ERROR: String = "保存的系统配置无法读取，已暂用默认值；请检查并重新保存。"
    }
}
