package com.attendance.core.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 基于 GitHub Release 的应用更新实现。
 *
 * 流程与桌面端一致：只接受更高的正式版本和本仓库 Release 下的安装包，下载后必须同时通过
 * `SHA256SUMS.txt` 与 GitHub 资产摘要校验，校验通过才保存并拉起系统安装器。
 *
 * @param context 任意上下文，只使用应用上下文。
 * @param apiUrl 最新发布接口地址，测试时指向本机服务。
 * @param releasePageUrl Release 下载页地址。
 * @param repository 仓库名，用于校验下载地址。
 */
class AppUpdateManager(
    context: Context,
    private val apiUrl: String = LATEST_API,
    private val releasePageUrl: String = RELEASE_PAGE,
    private val repository: String = ReleaseSelector.REPOSITORY,
) : AppUpdateService {
    private val appContext = context.applicationContext
    private val installer = UpdateInstaller(appContext)
    private val store = UpdatePackageStore(File(appContext.filesDir, UPDATE_DIR))
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun check(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        val current = parseVersion(currentVersion)
        val candidate = ReleaseSelector.select(fetchRelease(clientFor(currentVersion)), current, supportedAbis(), repository)
        if (candidate == null) {
            UpdateCheckResult.UpToDate(currentVersion, currentVersion)
        } else {
            UpdateCheckResult.Available(currentVersion, candidate)
        }
    }

    override suspend fun download(candidate: UpdateCandidate, onProgress: (Float?) -> Unit): File =
        withContext(Dispatchers.IO) {
            val client = clientFor(candidate.version.toString())
            ensureUnchanged(client, candidate)
            val checksums = client.getText(ReleaseSelector.checksumsUrl(candidate.tagName, repository))
            val partial = store.partialFile(candidate.asset.name)
            try {
                val result = client.downloadTo(
                    url = candidate.asset.browserDownloadUrl,
                    target = partial,
                    onProgress = onProgress,
                )
                UpdateVerifier.verify(result.sizeBytes, result.sha256, candidate, checksums)
                store.commit(partial, candidate.asset.name)
            } catch (error: Exception) {
                store.discard(partial)
                throw error
            }
        }

    override fun install(packageFile: File) {
        requireInstallPermission()
        installer.start(installer.installIntent(packageFile))
    }

    override fun installFromUri(uri: String) {
        requireInstallPermission()
        installer.start(installer.installIntent(Uri.parse(uri)))
    }

    override fun openReleasePage() {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(releasePageUrl)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            appContext.startActivity(intent)
        } catch (error: Exception) {
            throw UpdateException("无法打开 Release 下载页：${error.message}", error)
        }
    }

    override fun openInstallPermissionSettings() {
        installer.start(installer.installPermissionIntent())
    }

    /** 重新读取最新发布，确认待安装版本和安装包没有在下载期间发生变化。 */
    private fun ensureUnchanged(client: UpdateHttpClient, candidate: UpdateCandidate) {
        val latest = ReleaseSelector.select(
            fetchRelease(client),
            SemanticVersion(0, 0, 0),
            supportedAbis(),
            repository,
        )
        val same = latest != null &&
            latest.tagName == candidate.tagName &&
            latest.asset.name == candidate.asset.name &&
            latest.asset.browserDownloadUrl == candidate.asset.browserDownloadUrl
        if (!same) {
            throw UpdateException("GitHub Release 已发生变化，请重新检查更新后再安装。")
        }
    }

    /** 缺少安装权限时先打开授权页，再抛出可直接展示的提示。 */
    private fun requireInstallPermission() {
        if (installer.canInstallPackages()) return
        installer.start(installer.installPermissionIntent())
        throw UpdateException("请在系统设置中允许本应用安装未知来源应用，然后重新点击下载并更新。")
    }

    private fun fetchRelease(client: UpdateHttpClient): GitHubRelease {
        val text = client.getText(apiUrl)
        return try {
            json.decodeFromString(GitHubRelease.serializer(), text)
        } catch (error: Exception) {
            throw UpdateException("无法解析 GitHub 更新信息：${error.message}", error)
        }
    }

    private fun parseVersion(currentVersion: String): SemanticVersion = try {
        SemanticVersion.parse(currentVersion)
    } catch (error: IllegalArgumentException) {
        throw UpdateException("当前版本号无效：$currentVersion", error)
    }

    private fun clientFor(version: String): UpdateHttpClient = UpdateHttpClient("AttendanceTool/$version")

    /** 设备支持的 ABI，按系统给出的优先级排列。 */
    private fun supportedAbis(): List<String> = Build.SUPPORTED_ABIS.toList()

    companion object {
        /** GitHub 最新发布接口。 */
        const val LATEST_API: String = "https://api.github.com/repos/michaelchui007/Attendance_tool/releases/latest"

        /** Release 下载页。 */
        const val RELEASE_PAGE: String = "https://github.com/michaelchui007/Attendance_tool/releases/latest"

        /** 安装包存放目录，与 `res/xml/file_paths.xml` 中的 `updates` 保持一致。 */
        private const val UPDATE_DIR = "updates"
    }
}
