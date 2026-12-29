package com.attendance.core.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 基于自定义 JSON manifest 的应用更新实现。
 *
 * 适用于内网文件服务器或自有发布服务。安装包必须使用 HTTPS，并强制校验 manifest 中的
 * SHA-256；manifest 本身无法提供可信来源时，用户仍可使用手动安装入口。
 *
 * @param context 任意上下文，只使用应用上下文。
 * @param manifestUrl manifest 地址。
 */
class ManifestUpdateService(context: Context, private val manifestUrl: String) : AppUpdateService {
    private val appContext = context.applicationContext
    private val installer = UpdateInstaller(appContext)
    private val store = UpdatePackageStore(File(appContext.filesDir, UPDATE_DIR))

    @Volatile
    private var releasePageUrl: String = ""

    override suspend fun check(currentVersion: String): UpdateCheckResult = withContext(Dispatchers.IO) {
        val current = parseVersion(currentVersion)
        val manifest = UpdateManifestParser.parse(client(currentVersion).getText(manifestUrl))
        val latest = SemanticVersion.parse(manifest.version)
        releasePageUrl = manifest.releasePageUrl
        if (latest.isPrerelease || latest <= current) {
            return@withContext UpdateCheckResult.UpToDate(currentVersion, latest.toString())
        }
        val assetName = "AttendanceTool_${latest}_android_update.apk"
        UpdateCheckResult.Available(
            currentVersion,
            UpdateCandidate(
                version = latest,
                tagName = "v$latest",
                notes = manifest.notes,
                asset = GitHubAsset(
                    name = assetName,
                    browserDownloadUrl = manifest.apkUrl,
                    digest = "sha256:${manifest.sha256}",
                    size = manifest.sizeBytes,
                ),
                releasePageUrl = manifest.releasePageUrl,
                mandatory = manifest.mandatory,
            ),
        )
    }

    override suspend fun download(candidate: UpdateCandidate, onProgress: (Float?) -> Unit): File =
        withContext(Dispatchers.IO) {
            val manifest = UpdateManifestParser.parse(client(candidate.version.toString()).getText(manifestUrl))
            val expected = SemanticVersion.parse(manifest.version)
            if (expected != candidate.version || manifest.apkUrl != candidate.asset.browserDownloadUrl) {
                throw UpdateException("更新 manifest 已发生变化，请重新检查更新。")
            }
            val partial = store.partialFile(candidate.asset.name)
            try {
                val result = client(candidate.version.toString()).downloadTo(
                    url = manifest.apkUrl,
                    target = partial,
                    onProgress = onProgress,
                )
                if (manifest.sizeBytes > 0 && result.sizeBytes != manifest.sizeBytes) {
                    throw UpdateException("下载文件大小与更新 manifest 不一致，请重新下载。")
                }
                if (!result.sha256.equals(manifest.sha256, ignoreCase = true)) {
                    throw UpdateException("安装包 SHA-256 校验失败，已阻止安装。")
                }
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
        val url = releasePageUrl
        if (url.isBlank()) throw UpdateException("更新 manifest 未提供下载页地址。")
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            appContext.startActivity(intent)
        } catch (error: Exception) {
            throw UpdateException("无法打开下载页：${error.message}", error)
        }
    }

    override fun openInstallPermissionSettings() {
        installer.start(installer.installPermissionIntent())
    }

    /** 缺少安装权限时先打开授权页，再抛出可直接展示的提示。 */
    private fun requireInstallPermission() {
        if (installer.canInstallPackages()) return
        installer.start(installer.installPermissionIntent())
        throw UpdateException("请在系统设置中允许本应用安装未知来源应用，然后重新点击下载并更新。")
    }

    private fun parseVersion(value: String): SemanticVersion = try {
        SemanticVersion.parse(value)
    } catch (error: IllegalArgumentException) {
        throw UpdateException("当前版本号无效：$value", error)
    }

    private fun client(version: String) = UpdateHttpClient("AttendanceTool/$version")

    private companion object {
        const val UPDATE_DIR = "updates"
    }
}
