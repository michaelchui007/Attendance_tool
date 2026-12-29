package com.attendance.tool.ui

import com.attendance.core.data.file.ImportedWorkbook
import com.attendance.core.engine.model.DayOverride
import com.attendance.core.model.CalculationSettings
import com.attendance.core.model.EngineResult
import com.attendance.feature.update.UpdateUiState
import java.time.LocalDate

/** 单个待选择的来源冲突。 */
data class ConflictUi(
    val employeeKey: String,
    val employeeName: String,
    val workDate: LocalDate,
    val reason: String,
    val sources: List<ConflictSourceUi>,
    val selectedSourceId: String?,
)

/** 冲突可选来源。 */
data class ConflictSourceUi(
    val sourceId: String,
    val displayName: String,
)

/** 工作台页面状态。 */
data class WorkspaceUiState(
    val files: List<ImportedWorkbook> = emptyList(),
    val settings: CalculationSettings = CalculationSettings(),
    val updateSourceUrl: String = "",
    val results: List<EngineResult> = emptyList(),
    val selectedEmployeeKey: String? = null,
    val overridesByEmployee: Map<String, List<DayOverride>> = emptyMap(),
    val conflicts: List<ConflictUi> = emptyList(),
    val isBusy: Boolean = false,
    val progressMessage: String? = null,
    val errorMessage: String? = null,
    val updateState: UpdateUiState = UpdateUiState(currentVersionName = ""),
    val showUpdateDialog: Boolean = false,
)
