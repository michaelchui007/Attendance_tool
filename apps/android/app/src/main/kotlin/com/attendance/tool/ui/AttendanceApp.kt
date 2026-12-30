package com.attendance.tool.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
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
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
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
import com.attendance.feature.result.SummaryMetric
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
    var detailMetric by rememberSaveable { mutableStateOf<SummaryMetric?>(null) }
    val currentDetail = detailMetric

    LaunchedEffect(state.conflicts.size) {
        if (state.conflicts.isNotEmpty()) showConflicts = true
    }
    LaunchedEffect(state.results.size) {
        if (state.results.isNotEmpty()) {
            tab = WorkspaceTab.RESULTS
        } else {
            detailMetric = null
        }
    }
    val canNavigateBack = currentDetail != null || showSettings
    val navigateBack = {
        when {
            currentDetail != null -> detailMetric = null
            showSettings -> showSettings = false
        }
    }
    BackHandler(enabled = canNavigateBack, onBack = navigateBack)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .swipeBackGesture(enabled = canNavigateBack, onBack = navigateBack),
    ) {
        val landscape = maxWidth > maxHeight
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                if (currentDetail != null) {
                    TopAppBar(
                        title = { Text(currentDetail.title, fontWeight = FontWeight.SemiBold) },
                        navigationIcon = {
                            IconButton(onClick = { detailMetric = null }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                    contentDescription = "返回统计首页",
                                )
                            }
                        },
                    )
                } else {
                    TopAppBar(
                        title = {
                            Column {
                                Text("考勤工作台", fontWeight = FontWeight.SemiBold)
                                if (!landscape) {
                                    Text(
                                        text = "个人工时与调休统计 · ${AppInfo.versionName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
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
                }
            },
            bottomBar = {
                if (!showSettings && currentDetail == null && !landscape) {
                    WorkspaceNavigationBar(
                        selectedTab = tab,
                        onTabSelected = { selected -> tab = selected },
                    )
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
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                ) {
                    if (landscape && currentDetail == null) {
                        WorkspaceNavigationRail(
                            selectedTab = tab,
                            onTabSelected = { selected -> tab = selected },
                        )
                    }
                    WorkspacePage(
                        state = state,
                        actions = actions,
                        tab = tab,
                        detailMetric = currentDetail,
                        onMetricSelected = { metric -> detailMetric = metric },
                        onShowConflicts = { showConflicts = true },
                        onOpenSettings = { showSettings = true },
                        landscape = landscape,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(horizontal = if (landscape) 12.dp else 16.dp),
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

/**
 * 从屏幕左侧区域向右滑动返回上一页。
 *
 * 只在存在可返回页面时启用，避免与首页页签和横向筛选条冲突。
 */
@Composable
private fun Modifier.swipeBackGesture(
    enabled: Boolean,
    onBack: () -> Unit,
): Modifier {
    val density = LocalDensity.current
    val edgeWidth = with(density) { 72.dp.toPx() }
    val triggerDistance = with(density) { 80.dp.toPx() }
    return pointerInput(enabled, onBack) {
        if (!enabled) return@pointerInput
        var startX = 0f
        var distance = 0f
        var triggered = false
        detectHorizontalDragGestures(
            onDragStart = { offset ->
                startX = offset.x
                distance = 0f
                triggered = false
            },
            onHorizontalDrag = { _, dragAmount ->
                if (triggered || startX > edgeWidth || dragAmount <= 0f) return@detectHorizontalDragGestures
                distance += dragAmount
                if (distance >= triggerDistance) {
                    triggered = true
                    onBack()
                }
            },
        )
    }
}

/** 竖屏底部导航，保持原有页面结构。 */
@Composable
private fun WorkspaceNavigationBar(
    selectedTab: WorkspaceTab,
    onTabSelected: (WorkspaceTab) -> Unit,
) {
    NavigationBar(modifier = Modifier.testTag("workspace_bottom_navigation")) {
        NavigationBarItem(
            selected = selectedTab == WorkspaceTab.FILES,
            onClick = { onTabSelected(WorkspaceTab.FILES) },
            icon = { Icon(Icons.Outlined.Description, contentDescription = null) },
            label = { Text(WorkspaceTab.FILES.label) },
        )
        NavigationBarItem(
            selected = selectedTab == WorkspaceTab.RESULTS,
            onClick = { onTabSelected(WorkspaceTab.RESULTS) },
            icon = { Icon(Icons.Outlined.TableChart, contentDescription = null) },
            label = { Text(WorkspaceTab.RESULTS.label) },
        )
    }
}

/** 横屏侧边导航，避免底部导航占用宝贵的高度。 */
@Composable
private fun WorkspaceNavigationRail(
    selectedTab: WorkspaceTab,
    onTabSelected: (WorkspaceTab) -> Unit,
) {
    NavigationRail(modifier = Modifier.testTag("workspace_compact_navigation")) {
        Spacer(Modifier.height(8.dp))
        NavigationRailItem(
            selected = selectedTab == WorkspaceTab.FILES,
            onClick = { onTabSelected(WorkspaceTab.FILES) },
            icon = { Icon(Icons.Outlined.Description, contentDescription = null) },
            label = { Text(WorkspaceTab.FILES.label) },
        )
        NavigationRailItem(
            selected = selectedTab == WorkspaceTab.RESULTS,
            onClick = { onTabSelected(WorkspaceTab.RESULTS) },
            icon = { Icon(Icons.Outlined.TableChart, contentDescription = null) },
            label = { Text(WorkspaceTab.RESULTS.label) },
        )
    }
}

/** 工作台当前页签内容，布局方向由外层根据屏幕宽高决定。 */
@Composable
private fun WorkspacePage(
    state: WorkspaceUiState,
    actions: AttendanceActions,
    tab: WorkspaceTab,
    detailMetric: SummaryMetric?,
    onMetricSelected: (SummaryMetric) -> Unit,
    onShowConflicts: () -> Unit,
    onOpenSettings: () -> Unit,
    landscape: Boolean,
    modifier: Modifier = Modifier,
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
            onOpenSettings = onOpenSettings,
            onCheckUpdate = actions.onCheckUpdate,
            modifier = modifier,
        )
        WorkspaceTab.RESULTS -> ResultsContent(
            state = state,
            actions = actions,
            detailMetric = detailMetric,
            onMetricSelected = onMetricSelected,
            onShowConflicts = onShowConflicts,
            landscape = landscape,
            modifier = modifier,
        )
    }
}

/** 统计页内容，包含冲突提示、团队概览和当前员工明细。 */
@Composable
private fun ResultsContent(
    state: WorkspaceUiState,
    actions: AttendanceActions,
    detailMetric: SummaryMetric?,
    onMetricSelected: (SummaryMetric) -> Unit,
    onShowConflicts: () -> Unit,
    landscape: Boolean,
    modifier: Modifier = Modifier,
) {
    if (state.results.isEmpty()) {
        EmptyState(
            title = "还没有统计结果",
            message = "导入考勤报表后会自动计算，也可以切回文件页手动重新统计。",
            modifier = modifier.padding(top = 24.dp),
        )
        return
    }
    LoadingOverlay(visible = state.isBusy, message = state.progressMessage ?: "正在统计…")
    val selected = state.results.firstOrNull {
        it.employee.account.ifBlank { it.employee.name } == state.selectedEmployeeKey
    } ?: state.results.first()
    val employeeKey = selected.employee.account.ifBlank { selected.employee.name }
    val holder = rememberEmployeeResultHolder(
        employeeKey = employeeKey,
        result = selected,
        settings = state.settings,
        initialOverrides = state.overridesByEmployee[employeeKey].orEmpty(),
        onSubmitOverrides = actions.onSubmitOverrides,
    )

    if (landscape) {
        Row(
            modifier = modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (detailMetric == null) {
                Column(
                    modifier = Modifier
                        .weight(0.42f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ResultOverview(
                        state = state,
                        actions = actions,
                        onShowConflicts = onShowConflicts,
                    )
                }
            }
            EmployeeResultContent(
                holder = holder,
                result = selected,
                settings = state.settings,
                detailMetric = detailMetric,
                onMetricSelected = onMetricSelected,
                scrollable = true,
                modifier = Modifier
                    .weight(if (detailMetric == null) 0.58f else 1f)
                    .fillMaxHeight(),
            )
        }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (detailMetric == null) {
            ResultOverview(
                state = state,
                actions = actions,
                onShowConflicts = onShowConflicts,
            )
        }
        EmployeeResultContent(
            holder = holder,
            result = selected,
            settings = state.settings,
            detailMetric = detailMetric,
            onMetricSelected = onMetricSelected,
            scrollable = false,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 统计首页上方的错误、冲突和员工概览。 */
@Composable
private fun ResultOverview(
    state: WorkspaceUiState,
    actions: AttendanceActions,
    onShowConflicts: () -> Unit,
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
}

/** 为当前员工创建独立结果状态；状态提升到布局分支外，旋转屏幕时不会丢失草稿。 */
@Composable
private fun rememberEmployeeResultHolder(
    employeeKey: String,
    result: EngineResult,
    settings: CalculationSettings,
    initialOverrides: List<DayOverride>,
    onSubmitOverrides: (String, List<DayOverride>, (Result<EngineResult>) -> Unit) -> Unit,
): ResultStateHolder = remember(employeeKey) {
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
        defaultSchedule = settings.toScheduleInput(),
        initialOverrides = initialOverrides,
    )
    created
}

/** 把系统配置转换为结果模块使用的作息输入。 */
private fun CalculationSettings.toScheduleInput(): ScheduleInput = ScheduleInput(
    workdayStart = workdayStart,
    workdayEnd = workdayEnd,
    lunchStart = lunchStart,
    lunchEnd = lunchEnd,
)

/** 当前员工结果内容，负责把最新结果和配置同步给状态持有者。 */
@Composable
private fun EmployeeResultContent(
    holder: ResultStateHolder,
    result: EngineResult,
    settings: CalculationSettings,
    detailMetric: SummaryMetric?,
    onMetricSelected: (SummaryMetric) -> Unit,
    scrollable: Boolean,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(result) { holder.setResult(result) }
    LaunchedEffect(settings) { holder.setDefaultSchedule(settings.toScheduleInput()) }
    ResultRoute(
        holder = holder,
        modifier = modifier,
        scrollable = scrollable,
        detailMetric = detailMetric,
        onMetricSelected = onMetricSelected,
    )
}
