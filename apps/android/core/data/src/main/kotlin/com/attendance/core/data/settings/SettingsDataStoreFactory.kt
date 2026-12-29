package com.attendance.core.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CoroutineScope
import java.io.File

/**
 * 创建配置用的 Preferences DataStore。
 *
 * 存储文件损坏时用空配置重建，避免应用因为一次写入中断而无法启动。调用方必须保证同一文件
 * 在进程内只创建一个实例。
 */
object SettingsDataStoreFactory {
    /**
     * 创建 DataStore 实例。
     *
     * Args:
     *     file: 偏好存储文件。
     *     scope: 承载读写协程的作用域，实例不再使用后由调用方取消。
     *
     * Returns:
     *     绑定到指定文件的 DataStore。
     */
    fun create(file: File, scope: CoroutineScope): DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
            produceFile = { file },
            scope = scope,
        )
}
