package com.attendance.tool

import android.net.Uri
import android.util.Log
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.attendance.core.data.DataModule
import com.attendance.core.data.file.ImportedWorkbook
import com.attendance.core.data.override.StoredDayOverride
import com.attendance.core.data.override.StoredSchedule
import com.attendance.core.engine.AttendanceReport
import com.attendance.core.engine.HolidayCalendar
import com.attendance.core.engine.Schedules
import com.attendance.core.engine.SourceCache
import com.attendance.core.engine.SourceMerger
import com.attendance.core.engine.calculateAttendance
import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.engine.model.DayOverride
import com.attendance.core.engine.model.ScheduleInput
import com.attendance.core.excel.PoiSourceReader
import com.attendance.core.model.CalculationSettings
import com.attendance.core.model.EngineResult
import com.attendance.feature.update.UpdateStateHolder
import com.attendance.feature.update.UpdateUiState
import com.attendance.tool.ui.ConflictSourceUi
import com.attendance.tool.ui.ConflictUi
import com.attendance.tool.ui.WorkspaceUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 工作台状态与业务编排。
 *
 * 文件导入、员工分组、多文件合并、离线计算、人工修订和更新检查都在这里协调；界面只读取
 * [uiState] 并调用公开方法。
 *
 * @param dataModule 数据层装配入口。
 */
class WorkspaceViewModel(private val dataModule: DataModule) : ViewModel() {
    private val reader = PoiSourceReader()
    private val cache = SourceCache()
    private val merger = SourceMerger(reader, cache)
    private val calculationMutex = Mutex()
    private val sourceChoices = mutableMapOf<String, MutableMap<String, String>>()
    private val reports = linkedMapOf<String, AttendanceReport>()
    private val overridesByEmployee = mutableMapOf<String, List<DayOverride>>()
    private var importedNames = emptyMap<String, String>()
    private var settings = CalculationSettings()
    private var updateSourceUrl = ""
    private var updateHolder: UpdateStateHolder? = null
    private var updateObserver: Job? = null

    private val _uiState = MutableStateFlow(
        WorkspaceUiState(updateState = UpdateUiState(currentVersionName = AppInfo.versionName)),
    )

    /** 工作台页面状态。 */
    val uiState: StateFlow<WorkspaceUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val snapshot = dataModule.settingsRepository.settings.first()
            settings = snapshot.settings
            updateSourceUrl = dataModule.updateSourceRepository.sourceUrl.first()
            dataModule.sourceChoiceRepository.load().forEach { (employeeKey, choices) ->
                sourceChoices[employeeKey] = choices.toMutableMap()
            }
            _uiState.value = _uiState.value.copy(
                settings = settings,
                updateSourceUrl = updateSourceUrl,
                errorMessage = snapshot.loadError,
            )
            refreshFiles()
            if (_uiState.value.files.isNotEmpty()) calculate()
        }
        viewModelScope.launch {
            dataModule.settingsRepository.settings.collect { snapshot ->
                settings = snapshot.settings
                _uiState.value = _uiState.value.copy(
                    settings = settings,
                    errorMessage = snapshot.loadError ?: _uiState.value.errorMessage,
                )
            }
        }
        viewModelScope.launch {
            dataModule.updateSourceRepository.sourceUrl.collect { url ->
                updateSourceUrl = url
                _uiState.value = _uiState.value.copy(updateSourceUrl = url)
            }
        }
    }

    /** 导入一个或多个内容 URI，并自动重新统计。 */
    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            setBusy(true, "正在导入考勤报表…")
            try {
                dataModule.workbookImporter.importUris(uris)
                clearSourceChoices()
                refreshFiles()
                calculateInternal()
            } catch (error: Exception) {
                Log.e(LOG_TAG, "导入或统计失败", error)
                showError(error.message ?: "导入考勤报表失败")
            } finally {
                setBusy(false)
            }
        }
    }

    /** 移除一个已导入文件并重新统计。 */
    fun removeFile(id: String) {
        viewModelScope.launch {
            setBusy(true, "正在移除文件…")
            try {
                withContext(Dispatchers.IO) { dataModule.workbookFileStore.remove(id) }
                clearSourceChoices()
                refreshFiles()
                calculateInternal()
            } catch (error: Exception) {
                Log.e(LOG_TAG, "移除文件失败", error)
                showError(error.message ?: "移除文件失败")
            } finally {
                setBusy(false)
            }
        }
    }

    /** 清空全部文件。 */
    fun clearFiles() {
        viewModelScope.launch {
            setBusy(true, "正在清空文件…")
            try {
                withContext(Dispatchers.IO) { dataModule.workbookFileStore.clear() }
                clearSourceChoices()
                reports.clear()
                overridesByEmployee.clear()
                refreshFiles()
                _uiState.value = _uiState.value.copy(
                    results = emptyList(),
                    selectedEmployeeKey = null,
                    overridesByEmployee = emptyMap(),
                    conflicts = emptyList(),
                    errorMessage = null,
                )
            } catch (error: Exception) {
                Log.e(LOG_TAG, "清空文件失败", error)
                showError(error.message ?: "清空文件失败")
            } finally {
                setBusy(false)
            }
        }
    }

    /** 按当前文件集重新统计。 */
    fun calculate() {
        viewModelScope.launch {
            setBusy(true, "正在统计考勤…")
            try {
                calculateInternal()
            } catch (error: Exception) {
                Log.e(LOG_TAG, "考勤统计失败", error)
                clearResults(error.message ?: "考勤统计失败")
            } finally {
                setBusy(false)
            }
        }
    }

    /** 保存系统配置和更新来源，然后重新统计。 */
    fun saveSettings(newSettings: CalculationSettings, sourceUrl: String) {
        viewModelScope.launch {
            setBusy(true, "正在保存配置并重新统计…")
            try {
                dataModule.settingsRepository.update(newSettings)
                dataModule.updateSourceRepository.update(sourceUrl)
                settings = newSettings
                updateSourceUrl = sourceUrl
                calculateInternal()
            } catch (error: Exception) {
                Log.e(LOG_TAG, "保存配置失败", error)
                showError(error.message ?: "保存系统配置失败")
            } finally {
                setBusy(false)
            }
        }
    }

    /** 恢复默认系统配置并重新统计。 */
    fun resetSettings() {
        viewModelScope.launch {
            setBusy(true, "正在恢复默认配置…")
            try {
                dataModule.settingsRepository.reset()
                settings = CalculationSettings()
                calculateInternal()
            } catch (error: Exception) {
                Log.e(LOG_TAG, "恢复配置失败", error)
                showError(error.message ?: "恢复默认配置失败")
            } finally {
                setBusy(false)
            }
        }
    }

    /** 切换当前员工。 */
    fun selectEmployee(employeeKey: String) {
        if (reports.containsKey(employeeKey)) {
            _uiState.value = _uiState.value.copy(selectedEmployeeKey = employeeKey)
        }
    }

    /**
     * 持久化某位员工的完整修订并重算该员工。
     *
     * Args:
     *     employeeKey: 员工键。
     *     overrides: 界面提交的完整修订列表。
     *     onComplete: 重算结果回调。
     */
    fun recalculateEmployee(
        employeeKey: String,
        overrides: List<DayOverride>,
        onComplete: (Result<EngineResult>) -> Unit,
    ) {
        viewModelScope.launch {
            try {
                val files = currentFiles()
                val group = groupFiles(files)[employeeKey]
                    ?: error("当前文件集中已找不到该员工")
                val report = buildReport(employeeKey, group, overrides)
                dataModule.overrideRepository.replace(employeeKey, overrides.map(DayOverride::toStored))
                overridesByEmployee[employeeKey] = overrides
                reports[employeeKey] = report
                publishResults()
                onComplete(Result.success(report.toEngineResult()))
            } catch (error: Exception) {
                Log.e(LOG_TAG, "员工重算失败", error)
                onComplete(Result.failure(error))
            }
        }
    }

    /** 选择某个冲突日期采用的来源并重新统计。 */
    fun resolveConflict(employeeKey: String, workDate: LocalDate, sourceId: String) {
        sourceChoices.getOrPut(employeeKey) { mutableMapOf() }[workDate.toString()] = sourceId
        viewModelScope.launch {
            try {
                persistSourceChoices()
                calculate()
            } catch (error: Exception) {
                Log.e(LOG_TAG, "保存来源选择失败", error)
                showError(error.message ?: "保存来源选择失败")
            }
        }
    }

    /** 打开更新弹窗并立即检查。 */
    fun checkUpdate() {
        val current = _uiState.value.updateState
        if (current.isChecking || current.isDownloading) return
        val holder = UpdateStateHolder(
            service = dataModule.updateService(updateSourceUrl),
            scope = viewModelScope,
            currentVersionName = AppInfo.versionName,
        )
        updateHolder = holder
        updateObserver?.cancel()
        updateObserver = viewModelScope.launch {
            snapshotFlow { holder.state }.collect { state ->
                _uiState.value = _uiState.value.copy(updateState = state)
            }
        }
        _uiState.value = _uiState.value.copy(showUpdateDialog = true)
        holder.check()
    }

    /** 下载、校验并安装已发现的新版本。 */
    fun downloadUpdate() {
        updateHolder?.downloadAndInstall()
    }

    /** 打开当前更新来源的下载页。 */
    fun openReleasePage() {
        val holder = updateHolder
        if (holder != null) holder.openReleasePage() else {
            runCatching { updateService().openReleasePage() }
                .onFailure { error -> showError(error.message ?: "无法打开下载页") }
        }
    }

    /** 安装用户手动选择的 APK。 */
    fun installUri(uri: Uri) {
        val holder = updateHolder
        if (holder != null) {
            holder.installFromUri(uri.toString())
        } else {
            runCatching { updateService().installFromUri(uri.toString()) }
                .onFailure { error -> showError(error.message ?: "无法安装所选 APK") }
        }
    }

    /** 关闭更新弹窗。 */
    fun dismissUpdate() {
        if (_uiState.value.updateState.isDownloading) return
        updateHolder?.reset()
        _uiState.value = _uiState.value.copy(showUpdateDialog = false)
    }

    /** 关闭错误提示。 */
    fun dismissError() {
        _uiState.value = _uiState.value.copy(errorMessage = null)
    }

    private suspend fun calculateInternal() = calculationMutex.withLock {
        val files = currentFiles()
        if (files.isEmpty()) {
            reports.clear()
            overridesByEmployee.clear()
            _uiState.value = _uiState.value.copy(
                results = emptyList(),
                selectedEmployeeKey = null,
                overridesByEmployee = emptyMap(),
                conflicts = emptyList(),
                errorMessage = null,
            )
            return@withLock
        }
        val groups = groupFiles(files)
        val normalized = Schedules.normalize(settings)
        val calculated = linkedMapOf<String, AttendanceReport>()
        overridesByEmployee.clear()
        groups.forEach { (employeeKey, group) ->
            _uiState.value = _uiState.value.copy(progressMessage = "正在统计 ${group.first().displayName}…")
            val stored = dataModule.overrideRepository.observe(employeeKey).first()
            val overrides = stored.overrides.mapNotNull { it.toEngineOrNull() }
            overridesByEmployee[employeeKey] = overrides
            calculated[employeeKey] = buildReport(employeeKey, group, overrides, normalized)
            stored.loadError?.let { showError(it) }
        }
        reports.clear()
        reports.putAll(calculated)
        publishResults()
    }

    private suspend fun buildReport(
        employeeKey: String,
        files: List<ImportedWorkbook>,
        overrides: List<DayOverride>,
        normalized: com.attendance.core.engine.NormalizedSettings = Schedules.normalize(settings),
    ): AttendanceReport {
        val source = merger.merge(
            paths = files.map { it.path },
            sourceChoices = sourceChoices[employeeKey].orEmpty(),
            progress = { _, current, total, message ->
                _uiState.value = _uiState.value.copy(progressMessage = "$message（$current/$total）")
            },
        ).source
        val calendar = HolidayCalendar.forPeriod(source.startDate, source.endDate)
        return calculateAttendance(source, calendar, normalized, overrides)
    }

    /** 先解析每个文件所属员工，再按员工分组；解析结果进入共享缓存供合并复用。 */
    private suspend fun groupFiles(files: List<ImportedWorkbook>): Map<String, List<ImportedWorkbook>> =
        withContext(Dispatchers.IO) {
            val grouped = linkedMapOf<String, MutableList<ImportedWorkbook>>()
            files.forEach { file ->
                val source = cache.read(File(file.path), reader).source
                grouped.getOrPut(source.employeeKey()) { mutableListOf() } += file
            }
            grouped
        }

    private suspend fun currentFiles(): List<ImportedWorkbook> = withContext(Dispatchers.IO) {
        dataModule.workbookFileStore.list()
    }

    private suspend fun refreshFiles() {
        val files = currentFiles()
        importedNames = files.associate { File(it.path).canonicalPath to it.displayName }
        _uiState.value = _uiState.value.copy(files = files)
    }

    private fun publishResults() {
        val ordered = reports.entries.sortedBy { it.value.source.employeeName }
        val selected = _uiState.value.selectedEmployeeKey
            ?.takeIf { key -> reports.containsKey(key) }
            ?: ordered.firstOrNull()?.key
        _uiState.value = _uiState.value.copy(
            results = ordered.map { it.value.toEngineResult() },
            selectedEmployeeKey = selected,
            overridesByEmployee = overridesByEmployee.toMap(),
            conflicts = ordered.flatMap { (key, report) -> report.toConflicts(key, importedNames) },
            errorMessage = _uiState.value.errorMessage,
        )
    }

    private fun AttendanceReport.toConflicts(
        employeeKey: String,
        importedNames: Map<String, String>,
    ): List<ConflictUi> =
        source.conflicts.filter { !it.resolved }.map { conflict ->
            ConflictUi(
                employeeKey = employeeKey,
                employeeName = source.employeeName,
                workDate = conflict.workDate,
                reason = conflict.reason,
                sources = conflict.sourceIds.map { sourceId ->
                    val file = source.files.firstOrNull { it.id == sourceId }
                    ConflictSourceUi(
                        sourceId,
                        file?.path?.let { importedNames[it] }
                            ?: file?.name?.replace(PRIVATE_NAME_PREFIX, "")
                            ?: sourceId,
                    )
                },
                selectedSourceId = conflict.selectedSourceId,
            )
        }

    private fun clearResults(message: String) {
        reports.clear()
        overridesByEmployee.clear()
        _uiState.value = _uiState.value.copy(
            results = emptyList(),
            selectedEmployeeKey = null,
            overridesByEmployee = emptyMap(),
            conflicts = emptyList(),
            errorMessage = message,
        )
    }

    private fun showError(message: String) {
        _uiState.value = _uiState.value.copy(errorMessage = message)
    }

    private fun setBusy(busy: Boolean, message: String? = null) {
        _uiState.value = _uiState.value.copy(isBusy = busy, progressMessage = message)
    }

    private fun updateService() = dataModule.updateService(updateSourceUrl)

    /** 清空内存和持久化的来源选择，文件集变化后旧选择不再可靠。 */
    private suspend fun clearSourceChoices() {
        sourceChoices.clear()
        dataModule.sourceChoiceRepository.replace(emptyMap())
    }

    /** 保存当前全部来源选择。 */
    private suspend fun persistSourceChoices() {
        dataModule.sourceChoiceRepository.replace(
            sourceChoices.mapValues { (_, choices) -> choices.toMap() },
        )
    }

    /** ViewModel 工厂。 */
    class Factory(private val dataModule: DataModule) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            WorkspaceViewModel(dataModule) as T
    }

    private companion object {
        const val LOG_TAG = "Attendance"
        val PRIVATE_NAME_PREFIX = Regex("^[0-9a-f]{64}__")
    }
}

/** 员工键优先使用账号，账号为空时退回姓名。 */
private fun AttendanceSource.employeeKey(): String = employeeAccount.ifBlank { employeeName }

/** 把引擎修订转换为持久化结构。 */
private fun DayOverride.toStored() = StoredDayOverride(
    workDate = workDate.toString(),
    hasTimes = hasTimes,
    firstCheckIn = firstCheckIn?.toString(),
    lastCheckOut = lastCheckOut?.toString(),
    resetTimes = resetTimes,
    compensatoryLeaveMinutes = compensatoryLeaveMinutes,
    leaveReason = leaveReason,
    balanceAdjustmentMinutes = balanceAdjustmentMinutes,
    balanceAdjustmentReason = balanceAdjustmentReason,
    schedule = schedule?.let {
        StoredSchedule(it.workdayStart, it.workdayEnd, it.lunchStart, it.lunchEnd)
    },
)

/** 把持久化结构转换为引擎修订，损坏项返回空而不阻断其他日期。 */
private fun StoredDayOverride.toEngineOrNull(): DayOverride? = runCatching {
    DayOverride(
        workDate = LocalDate.parse(workDate),
        hasTimes = hasTimes,
        firstCheckIn = firstCheckIn?.let(LocalDateTime::parse),
        lastCheckOut = lastCheckOut?.let(LocalDateTime::parse),
        resetTimes = resetTimes,
        compensatoryLeaveMinutes = compensatoryLeaveMinutes,
        leaveReason = leaveReason,
        balanceAdjustmentMinutes = balanceAdjustmentMinutes,
        balanceAdjustmentReason = balanceAdjustmentReason,
        schedule = schedule?.let { ScheduleInput(it.workdayStart, it.workdayEnd, it.lunchStart, it.lunchEnd) },
    )
}.getOrNull()
