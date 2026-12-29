package com.attendance.core.data.update

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

/** 应用更新来源仓库，空地址表示使用内置 GitHub Release。 */
interface UpdateSourceRepository {
    /** 持续输出更新来源地址。 */
    val sourceUrl: Flow<String>

    /** 保存更新来源地址；空串恢复内置来源。 */
    suspend fun update(url: String)
}

/** 基于 Preferences DataStore 的更新来源仓库。 */
class DataStoreUpdateSourceRepository(private val dataStore: DataStore<Preferences>) : UpdateSourceRepository {
    override val sourceUrl: Flow<String> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { preferences -> preferences[SOURCE_KEY].orEmpty() }

    override suspend fun update(url: String) {
        val normalized = url.trim()
        require(normalized.isEmpty() || normalized.startsWith("https://")) {
            "更新检查地址必须使用 HTTPS，或留空使用内置 GitHub Release"
        }
        dataStore.edit { preferences -> preferences[SOURCE_KEY] = normalized }
    }

    companion object {
        /** 偏好键。 */
        val SOURCE_KEY: Preferences.Key<String> = stringPreferencesKey("attendance.update.source")
    }
}
