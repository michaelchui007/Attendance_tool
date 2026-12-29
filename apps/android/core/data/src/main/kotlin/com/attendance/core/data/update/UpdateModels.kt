package com.attendance.core.data.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** GitHub Release 接口返回的发布信息，只保留更新需要的字段。 */
@Serializable
data class GitHubRelease(
    @SerialName("tag_name") val tagName: String,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAsset> = emptyList(),
)

/** GitHub Release 中的单个资产。 */
@Serializable
data class GitHubAsset(
    val name: String,
    @SerialName("browser_download_url") val browserDownloadUrl: String,
    val digest: String? = null,
    val size: Long = 0,
)

/**
 * 通过筛选、可以下载安装的新版本。
 *
 * @param version 解析后的版本号。
 * @param tagName Release 标签，资产地址按标签拼接。
 * @param notes 更新说明，已按上限截断。
 * @param asset 匹配当前设备的安装包。
 * @param releasePageUrl 该版本的下载页。
 * @param mandatory 说明中是否标记为强制更新。
 */
data class UpdateCandidate(
    val version: SemanticVersion,
    val tagName: String,
    val notes: String,
    val asset: GitHubAsset,
    val releasePageUrl: String,
    val mandatory: Boolean,
)

/** 更新检查结果。 */
sealed interface UpdateCheckResult {

    /** 当前已是最新正式版本。 */
    data class UpToDate(val currentVersion: String, val latestVersion: String) : UpdateCheckResult

    /** 发现可以安装的新版本。 */
    data class Available(val currentVersion: String, val candidate: UpdateCandidate) : UpdateCheckResult
}

/** 更新流程失败时抛出，文案可直接展示给用户。 */
class UpdateException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)
