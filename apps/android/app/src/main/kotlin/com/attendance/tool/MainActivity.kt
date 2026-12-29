package com.attendance.tool

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.attendance.core.data.DataModule
import com.attendance.core.data.file.WorkbookMimeTypes
import com.attendance.core.designsystem.AttendanceTheme
import com.attendance.tool.ui.AttendanceActions
import com.attendance.tool.ui.AttendanceApp

/** 原生应用唯一窗口，负责系统入口、文件选择器和页面装配。 */
class MainActivity : ComponentActivity() {
    private val viewModel by viewModels<WorkspaceViewModel> {
        WorkspaceViewModel.Factory(DataModule.getInstance(applicationContext))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AttendanceTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                val filePicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenMultipleDocuments(),
                ) { uris -> viewModel.importUris(uris) }
                val apkPicker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument(),
                ) { uri -> uri?.let(viewModel::installUri) }
                val actions = remember(viewModel) {
                    AttendanceActions(
                        onAddFiles = { filePicker.launch(WorkbookMimeTypes.IMPORT_FILTER) },
                        onRemoveFile = viewModel::removeFile,
                        onClearFiles = viewModel::clearFiles,
                        onCalculate = viewModel::calculate,
                        onSaveSettings = viewModel::saveSettings,
                        onResetSettings = viewModel::resetSettings,
                        onEmployeeSelected = viewModel::selectEmployee,
                        onSubmitOverrides = viewModel::recalculateEmployee,
                        onResolveConflict = viewModel::resolveConflict,
                        onCheckUpdate = viewModel::checkUpdate,
                        onDownloadUpdate = viewModel::downloadUpdate,
                        onOpenReleasePage = viewModel::openReleasePage,
                        onManualInstall = { apkPicker.launch(arrayOf(APK_MIME)) },
                        onDismissUpdate = viewModel::dismissUpdate,
                        onDismissError = viewModel::dismissError,
                    )
                }
                AttendanceApp(state = state, actions = actions)
            }
        }
        if (savedInstanceState == null) handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    /** 把企业微信“用其他应用打开”和系统分享入口转换为导入操作。 */
    private fun handleIntent(intent: Intent?) {
        val uris = intent?.attendanceUris().orEmpty()
        if (uris.isNotEmpty()) viewModel.importUris(uris)
    }

    private companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
    }
}
