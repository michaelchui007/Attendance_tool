package com.attendance.tool.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.attendance.core.designsystem.EmptyState
import com.attendance.core.designsystem.ErrorBanner
import com.attendance.core.designsystem.LoadingOverlay
import com.attendance.core.designsystem.SectionCard
import com.attendance.core.designsystem.StatusChip
import com.attendance.core.designsystem.StatusTone
import com.attendance.core.engine.model.DayOverride
import com.attendance.core.engine.model.ScheduleInput
import com.attendance.core.model.CalculationSettings
import com.attendance.core.model.EngineResult
import com.attendance.feature.importer.ImportScreen
import com.attendance.feature.result.OverrideSubmitter
import com.attendance.feature.result.ResultRoute
import com.attendance.feature.result.ResultStateHolder
import com.attendance.feature.settings.SettingsScreen
import com.attendance.feature.update.UpdateDialog
import com.attendance.tool.AppInfo
import java.time.LocalDate

/** 工作台底部页签。 */
private enum class WorkspaceTab(val label: String) {
    FILES("文件"),
    RESULTS("统计"),
}

/** 应用页面接收的用户操作。 */
class AttendanceActions(
    val onAddFiles: () -> Unit,
    val onRemoveFile: (String) -> Unit,
    val onClearFiles: () -> Unit,
    val onCalculate: () -> Unit,
    val onSaveSettings: (CalculationSettings, String) -> Unit,
    val onResetSettings: () -> Unit,
    val onEmployeeSelected: (String) -> Unit,
    val onSubmitOverrides: (String, List<DayOverride>, (Result<EngineResult>) -> Unit) -> Unit,
    val onResolveConflict: (String, LocalDate, String) -> Unit,
    val onCheckUpdate: () -> Unit,
    val onDownloadUpdate: () -> Unit,
    val onOpenReleasePage: () -> Unit,
    val onManualInstall: () -> Unit,
    val onDismissUpdate: () -> Unit,
    val onDismissError: () -> Unit,
)

/**
 * 原生应用主界面。
 *
 * Args:
 *     state: 工作台状态。
 *     actions: 用户操作回调。
 *     modifier: 根布局修饰符。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttendanceApp(
    state: WorkspaceUiState,
    actions: AttendanceActions,
    modifier: Modifier = Modifier,
) {
    var tab by rememberSaveable { mutableStateOf(WorkspaceTab.FILES) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showAbout by rememberSaveable { mutableStateOf(false) }
    var showConflicts by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.conflicts.size) {
        if (state.conflicts.isNotEmpty()) showConflicts = true
    }
    LaunchedEffect(state.results.size) {
        if (state.results.isNotEmpty()) tab = WorkspaceTab.RESULTS
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("考勤工作台", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "个人工时与调休统计 · ${AppInfo.versionName}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    if (!showSettings) {
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Outlined.Settings, contentDescription = "系统配置")
                        }
                        IconButton(onClick = actions.onCheckUpdate) {
                            Icon(Icons.Outlined.SystemUpdate, contentDescription = "检查更新")
                        }
                        IconButton(onClick = { showAbout = true }) {
                            Icon(Icons.Outlined.Info, contentDescription = "关于")
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (!showSettings) {
                NavigationBar {
                    NavigationBarItem(
                        selected = tab == WorkspaceTab.FILES,
                        onClick = { tab = WorkspaceTab.FILES },
                        icon = { Icon(Icons.Outlined.Description, contentDescription = null) },
                        label = { Text(WorkspaceTab.FILES.label) },
                    )
                    NavigationBarItem(
                        selected = tab == WorkspaceTab.RESULTS,
                        onClick = { tab = WorkspaceTab.RESULTS },
                        icon = { Icon(Icons.Outlined.TableChart, contentDescription = null) },
                        label = { Text(WorkspaceTab.RESULTS.label) },
                    )
                }
            }
        },
    ) { padding ->
        if (showSettings) {
            SettingsScreen(
                settings = state.settings,
                updateSourceUrl = state.updateSourceUrl,
                onSave = { settings, url ->
                    actions.onSaveSettings(settings, url)
                    showSettings = false
                },
                onReset = actions.onResetSettings,
                onBack = { showSettings = false },
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp),
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp),
            ) {
                when (tab) {
                    WorkspaceTab.FILES -> ImportScreen(
                        files = state.files,
                        isBusy = state.isBusy,
                        errorMessage = state.errorMessage,
                        onDismissError = actions.onDismissError,
                        onAddFiles = actions.onAddFiles,
                        onRemove = actions.onRemoveFile,
                        onClear = actions.onClearFiles,
                        onCalculate = actions.onCalculate,
                        onOpenSettings = { showSettings = true },
                        onCheckUpdate = actions.onCheckUpdate,
                        modifier = Modifier.fillMaxSize(),
                    )
                    WorkspaceTab.RESULTS -> ResultsContent(
                        state = state,
                        actions = actions,
                        onShowConflicts = { showConflicts = true },
                    )
                }
            }
        }
    }

    if (state.showUpdateDialog) {
        UpdateDialog(
            state = state.updateState,
            onCheck = actions.onCheckUpdate,
            onDownloadAndInstall = actions.onDownloadUpdate,
            onOpenReleasePage = actions.onOpenReleasePage,
            onManualInstall = actions.onManualInstall,
            onDismiss = actions.onDismissUpdate,
        )
    }
    if (showAbout) {
        AboutDialog(
            onCheckUpdate = {
                showAbout = false
                actions.onCheckUpdate()
            },
            onDismiss = { showAbout = false },
        )
    }
    if (showConflicts) {
        ConflictDialog(
            conflicts = state.conflicts,
            onSelect = actions.onResolveConflict,
            onDismiss = { showConflicts = false },
        )
    }
}

/** 统计页内容，包含冲突提示、团队概览和当前员工明细。 */
@Composable
private fun ResultsContent(
    state: WorkspaceUiState,
    actions: AttendanceActions,
    onShowConflicts: () -> Unit,
) {
    if (state.results.isEmpty()) {
        EmptyState(
            title = "还没有统计结果",
            message = "导入考勤报表后会自动计算，也可以切回文件页手动重新统计。",
            modifier = Modifier.padding(top = 24.dp),
        )
        return
    }
    LoadingOverlay(visible = state.isBusy, message = state.progressMessage ?: "正在统计…")
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        state.errorMessage?.let { message ->
            ErrorBanner(message = message, onDismiss = actions.onDismissError)
        }
        if (state.conflicts.isNotEmpty()) {
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("有 ${state.conflicts.size} 个来源冲突待选择", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "未选择前，对应日期不会参与净额计算。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusChip(text = "待选择", tone = StatusTone.WARNING)
                    TextButton(onClick = onShowConflicts) { Text("处理") }
                }
            }
        }
        TeamOverview(
            results = state.results,
            selectedEmployeeKey = state.selectedEmployeeKey,
            onEmployeeSelected = actions.onEmployeeSelected,
        )
        val selected = state.results.firstOrNull {
            it.employee.account.ifBlank { it.employee.name } == state.selectedEmployeeKey
        } ?: state.results.first()
        EmployeeResultPane(
            employeeKey = selected.employee.account.ifBlank { selected.employee.name },
            result = selected,
            settings = state.settings,
            initialOverrides = state.overridesByEmployee[
                selected.employee.account.ifBlank { selected.employee.name }
            ].orEmpty(),
            onSubmitOverrides = actions.onSubmitOverrides,
        )
    }
}

/** 为当前员工创建独立结果状态，修订提交后由应用层完成持久化和重算。 */
@Composable
private fun EmployeeResultPane(
    employeeKey: String,
    result: EngineResult,
    settings: CalculationSettings,
    initialOverrides: List<DayOverride>,
    onSubmitOverrides: (String, List<DayOverride>, (Result<EngineResult>) -> Unit) -> Unit,
) {
    val holder = remember(employeeKey) {
        lateinit var created: ResultStateHolder
        created = ResultStateHolder(
            result = result,
            submitter = OverrideSubmitter { overrides ->
                onSubmitOverrides(employeeKey, overrides) { outcome ->
                    outcome.fold(
                        onSuccess = created::onRecalculated,
                        onFailure = { error ->
                            created.onRecalculationFailed(error.message ?: "重新计算失败")
                        },
                    )
                }
            },
            defaultSchedule = ScheduleInput(
                workdayStart = settings.workdayStart,
                workdayEnd = settings.workdayEnd,
                lunchStart = settings.lunchStart,
                lunchEnd = settings.lunchEnd,
            ),
            initialOverrides = initialOverrides,
        )
        created
    }
    LaunchedEffect(result) { holder.setResult(result) }
    LaunchedEffect(settings) {
        holder.setDefaultSchedule(
            ScheduleInput(
                workdayStart = settings.workdayStart,
                workdayEnd = settings.workdayEnd,
                lunchStart = settings.lunchStart,
                lunchEnd = settings.lunchEnd,
            ),
        )
    }
    ResultRoute(holder = holder, scrollable = false)
}
