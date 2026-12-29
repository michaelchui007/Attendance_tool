package com.attendance.core.data

import android.content.Context
import androidx.datastore.preferences.preferencesDataStoreFile
import com.attendance.core.data.file.WorkbookExporter
import com.attendance.core.data.file.WorkbookFileStore
import com.attendance.core.data.file.WorkbookImporter
import com.attendance.core.data.override.DataStoreOverrideRepository
import com.attendance.core.data.override.DataStoreSourceChoiceRepository
import com.attendance.core.data.override.OverrideRepository
import com.attendance.core.data.override.SourceChoiceRepository
import com.attendance.core.data.settings.DataStoreSettingsRepository
import com.attendance.core.data.settings.SettingsDataStoreFactory
import com.attendance.core.data.settings.SettingsRepository
import com.attendance.core.data.update.AppUpdateManager
import com.attendance.core.data.update.AppUpdateService
import com.attendance.core.data.update.DataStoreUpdateSourceRepository
import com.attendance.core.data.update.ManifestUpdateService
import com.attendance.core.data.update.UpdateSourceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

/**
 * 数据层装配入口。
 *
 * 应用没有引入依赖注入框架，由本类按进程提供单例；ViewModel 工厂通过 [getInstance] 取得
 * 仓库和文件工具。
 *
 * @param context 任意上下文，只使用应用上下文。
 */
class DataModule private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val dataStoreScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 系统配置仓库。 */
    val settingsRepository: SettingsRepository by lazy {
        DataStoreSettingsRepository(
            SettingsDataStoreFactory.create(appContext.preferencesDataStoreFile(SETTINGS_STORE), dataStoreScope),
        )
    }

    /**
     * 导入工作簿的私有存储。
     *
     * 目录位于不参与系统备份的位置，避免员工考勤数据随自动备份离开设备。
     */
    val workbookFileStore: WorkbookFileStore by lazy {
        WorkbookFileStore(File(appContext.noBackupFilesDir, WORKBOOK_DIR))
    }

    /** 外部工作簿导入。 */
    val workbookImporter: WorkbookImporter by lazy { WorkbookImporter(appContext, workbookFileStore) }

    /** 结果工作簿导出。 */
    val workbookExporter: WorkbookExporter by lazy { WorkbookExporter(appContext) }

    /** 应用更新：检查、下载校验与安装。 */
    val appUpdateService: AppUpdateService by lazy { AppUpdateManager(appContext) }

    /** 人工修订仓库，按员工隔离。 */
    val overrideRepository: OverrideRepository by lazy {
        DataStoreOverrideRepository(
            SettingsDataStoreFactory.create(appContext.preferencesDataStoreFile(OVERRIDE_STORE), dataStoreScope),
        )
    }

    /** 来源冲突选择仓库。 */
    val sourceChoiceRepository: SourceChoiceRepository by lazy {
        DataStoreSourceChoiceRepository(
            SettingsDataStoreFactory.create(appContext.preferencesDataStoreFile(SOURCE_CHOICE_STORE), dataStoreScope),
        )
    }

    /** 更新来源仓库，空地址表示内置 GitHub Release。 */
    val updateSourceRepository: UpdateSourceRepository by lazy {
        DataStoreUpdateSourceRepository(
            SettingsDataStoreFactory.create(appContext.preferencesDataStoreFile(UPDATE_SOURCE_STORE), dataStoreScope),
        )
    }

    /**
     * 按来源地址选择更新服务。
     *
     * Args:
     *     sourceUrl: 自定义 manifest 地址；为空时使用 GitHub Release。
     *
     * Returns:
     *     与来源匹配的更新服务。
     */
    fun updateService(sourceUrl: String): AppUpdateService =
        if (sourceUrl.isBlank()) appUpdateService else ManifestUpdateService(appContext, sourceUrl)

    companion object {
        private const val SETTINGS_STORE = "attendance_settings"
        private const val OVERRIDE_STORE = "attendance_overrides"
        private const val SOURCE_CHOICE_STORE = "attendance_source_choices"
        private const val UPDATE_SOURCE_STORE = "attendance_update_source"
        private const val WORKBOOK_DIR = "workbooks"

        @Volatile
        private var instance: DataModule? = null

        /**
         * 返回进程内唯一实例。
         *
         * Args:
         *     context: 任意上下文。
         *
         * Returns:
         *     数据层装配入口。
         */
        fun getInstance(context: Context): DataModule =
            instance ?: synchronized(this) { instance ?: DataModule(context).also { instance = it } }
    }
}
