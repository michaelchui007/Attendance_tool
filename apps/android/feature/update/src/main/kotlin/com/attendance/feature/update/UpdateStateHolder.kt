package com.attendance.feature.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.attendance.core.data.update.AppUpdateService
import com.attendance.core.data.update.UpdateCandidate
import com.attendance.core.data.update.UpdateCheckResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 更新弹窗状态持有者。
 *
 * 检查、下载和安装都在 [scope] 中异步执行，界面只读取状态并触发动作；检查或下载进行中时
 * 忽略重复点击，避免并发请求和重复安装。
 *
 * @param service 更新服务，负责网络、校验与安装。
 * @param scope 承载异步任务的作用域，界面销毁时由调用方取消。
 * @param currentVersionName 当前应用版本号。
 */
class UpdateStateHolder(
    private val service: AppUpdateService,
    private val scope: CoroutineScope,
    private val currentVersionName: String,
) {

    /** 当前界面状态，Compose 读取后会在变更时重组。 */
    var state: UpdateUiState by mutableStateOf(UpdateUiState(currentVersionName))
        private set

    /** 检查阶段得到的可安装版本，下载时以此为准。 */
    private var candidate: UpdateCandidate? = null

    /** 重新检查更新。 */
    fun check() {
        if (state.isChecking || state.isDownloading) return
        candidate = null
        state = state.copy(
            isChecking = true,
            release = null,
            upToDate = false,
            errorMessage = null,
        )
        scope.launch {
            try {
                when (val result = service.check(currentVersionName)) {
                    is UpdateCheckResult.UpToDate -> {
                        state = state.copy(isChecking = false, upToDate = true)
                    }
                    is UpdateCheckResult.Available -> {
                        candidate = result.candidate
                        state = state.copy(isChecking = false, release = result.candidate.toUi())
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state = state.copy(isChecking = false, errorMessage = messageOf(error, "检查更新失败，请稍后重试。"))
            }
        }
    }

    /** 下载、校验并拉起系统安装器。 */
    fun downloadAndInstall() {
        val target = candidate ?: return
        if (state.isChecking || state.isDownloading) return
        state = state.copy(isDownloading = true, downloadProgress = null, errorMessage = null)
        scope.launch {
            try {
                val packageFile = service.download(target) { progress ->
                    state = state.copy(downloadProgress = progress)
                }
                state = state.copy(isDownloading = false, downloadProgress = null)
                service.install(packageFile)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                state = state.copy(
                    isDownloading = false,
                    downloadProgress = null,
                    errorMessage = messageOf(error, "更新失败，请稍后重试。"),
                )
            }
        }
    }

    /** 打开 Release 下载页。 */
    fun openReleasePage() {
        guard("无法打开 Release 下载页。") { service.openReleasePage() }
    }

    /**
     * 安装用户从文件选择器选定的安装包。
     *
     * Args:
     *     uri: 文件选择器返回的内容地址。
     */
    fun installFromUri(uri: String) {
        guard("无法安装所选安装包。") { service.installFromUri(uri) }
    }

    /** 恢复初始状态，弹窗关闭后调用，避免下次打开时残留上一次的提示。 */
    fun reset() {
        candidate = null
        state = UpdateUiState(currentVersionName)
    }

    /** 执行同步动作，失败时把原因写入状态。 */
    private fun guard(fallback: String, action: () -> Unit) {
        try {
            action()
        } catch (error: Exception) {
            state = state.copy(errorMessage = messageOf(error, fallback))
        }
    }

    private fun messageOf(error: Exception, fallback: String): String =
        error.message?.takeIf { it.isNotBlank() } ?: fallback
}

/** 把更新候选转换为界面展示模型。 */
private fun UpdateCandidate.toUi(): UpdateReleaseUi = UpdateReleaseUi(
    versionName = version.toString(),
    notes = notes,
    mandatory = mandatory,
    sizeBytes = asset.size.takeIf { it > 0 },
)
