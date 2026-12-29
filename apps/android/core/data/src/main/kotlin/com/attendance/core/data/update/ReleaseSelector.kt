package com.attendance.core.data.update

/**
 * 从 GitHub Release 中挑选可安装的新版本。
 *
 * 规则与桌面端一致：草稿、预发布、不高于当前版本的发布一律忽略；资产名必须命中当前设备
 * 期望的安装包名，下载地址必须正好是本仓库该标签下的地址，避免安装第三方文件。
 *
 * 安装包命名约定：`AttendanceTool_{版本号}_android_{ABI}.apk`，ABI 取设备支持的架构，
 * 都不匹配时退回通用包 `universal`。
 */
object ReleaseSelector {

    /** 项目仓库，格式为 `owner/name`。 */
    const val REPOSITORY: String = "michaelchui007/Attendance_tool"

    /** 说明文本保留的最大字符数，避免超长说明拖慢界面。 */
    const val MAX_NOTES_CHARS: Int = 12_000

    /** 通用安装包的 ABI 名称。 */
    const val UNIVERSAL_ABI: String = "universal"

    /** 说明中标记强制更新的行首标记。 */
    private val MANDATORY_MARKERS = listOf("[强制更新]", "[mandatory]")

    /**
     * 按设备支持的 ABI 生成期望的安装包名，顺序即优先级。
     *
     * Args:
     *     version: Release 版本号。
     *     supportedAbis: 设备支持的 ABI，按系统给出的优先级排列。
     *
     * Returns:
     *     期望的资产名列表，通用包排在最后。
     */
    fun expectedAssetNames(version: SemanticVersion, supportedAbis: List<String>): List<String> =
        (supportedAbis.map { it.trim() }.filter { it.isNotEmpty() } + UNIVERSAL_ABI)
            .distinct()
            .map { abi -> "AttendanceTool_${version}_android_$abi.apk" }

    /**
     * 筛选可安装的新版本。
     *
     * Args:
     *     release: GitHub 最新发布信息。
     *     current: 当前应用版本。
     *     supportedAbis: 设备支持的 ABI。
     *     repository: 仓库名，用于校验下载地址。
     *
     * Returns:
     *     可安装的新版本；草稿、预发布或版本不高于当前版本时为 null。
     *
     * Throws:
     *     UpdateException: 标签版本号无效、缺少当前设备的安装包或下载地址不可信。
     */
    fun select(
        release: GitHubRelease,
        current: SemanticVersion,
        supportedAbis: List<String>,
        repository: String = REPOSITORY,
    ): UpdateCandidate? {
        if (release.draft || release.prerelease) return null
        val version = try {
            SemanticVersion.parse(release.tagName)
        } catch (error: IllegalArgumentException) {
            throw UpdateException("Release 版本号无效：${release.tagName}", error)
        }
        if (version.isPrerelease || version <= current) return null
        val expectedPrefix = "https://github.com/$repository/releases/download/${release.tagName}/"
        val named = expectedAssetNames(version, supportedAbis)
            .mapNotNull { name -> release.assets.firstOrNull { it.name == name } }
        if (named.isEmpty()) {
            throw UpdateException("新版 v$version 缺少适用于当前设备的安装包。")
        }
        val asset = named.firstOrNull { it.browserDownloadUrl == expectedPrefix + it.name }
            ?: throw UpdateException("安装包下载地址与本仓库 Release 不一致，已阻止更新。")
        val notes = release.body.orEmpty().take(MAX_NOTES_CHARS)
        return UpdateCandidate(
            version = version,
            tagName = release.tagName,
            notes = notes,
            asset = asset,
            releasePageUrl = "https://github.com/$repository/releases/tag/${release.tagName}",
            mandatory = isMandatory(notes),
        )
    }

    /**
     * 校验文件地址。
     *
     * Args:
     *     tagName: Release 标签。
     *     repository: 仓库名。
     *
     * Returns:
     *     该标签下 `SHA256SUMS.txt` 的地址。
     */
    fun checksumsUrl(tagName: String, repository: String = REPOSITORY): String =
        "https://github.com/$repository/releases/download/$tagName/SHA256SUMS.txt"

    /**
     * 判断说明是否标记为强制更新。
     *
     * Args:
     *     notes: 更新说明。
     *
     * Returns:
     *     任意一行以强制更新标记开头时为 true。
     */
    fun isMandatory(notes: String): Boolean = notes.lineSequence().any { line ->
        val trimmed = line.trim()
        MANDATORY_MARKERS.any { marker -> trimmed.startsWith(marker, ignoreCase = true) }
    }
}
