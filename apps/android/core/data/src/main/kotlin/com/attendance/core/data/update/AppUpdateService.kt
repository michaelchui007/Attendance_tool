package com.attendance.core.data.update

import java.io.File

/**
 * 应用更新服务契约。
 *
 * 界面层只依赖本接口，网络与安装细节由实现负责，测试用假实现即可覆盖状态流转。
 */
interface AppUpdateService {

    /**
     * 检查 GitHub 最新正式版本。
     *
     * Args:
     *     currentVersion: 当前应用版本号。
     *
     * Returns:
     *     已是最新或发现新版本。
     *
     * Throws:
     *     UpdateException: 版本号无效、无法连接或发布信息不可用。
     */
    suspend fun check(currentVersion: String): UpdateCheckResult

    /**
     * 下载、校验并保存安装包。
     *
     * Args:
     *     candidate: 检查阶段得到的新版本。
     *     onProgress: 进度回调，取值为 0～1；长度未知时为 null。
     *
     * Returns:
     *     可直接安装的安装包文件。
     *
     * Throws:
     *     UpdateException: 发布信息已变化、下载失败或校验不通过。
     */
    suspend fun download(candidate: UpdateCandidate, onProgress: (Float?) -> Unit): File

    /**
     * 拉起系统安装器安装已校验的安装包。
     *
     * Args:
     *     packageFile: 已通过校验的安装包。
     *
     * Throws:
     *     UpdateException: 未获得安装权限或无法启动安装器；缺少权限时已打开授权页。
     */
    fun install(packageFile: File)

    /**
     * 安装用户从文件选择器选定的安装包。
     *
     * Args:
     *     uri: 文件选择器返回的内容地址。
     *
     * Throws:
     *     UpdateException: 未获得安装权限或无法启动安装器；缺少权限时已打开授权页。
     */
    fun installFromUri(uri: String)

    /**
     * 打开 Release 下载页。
     *
     * Throws:
     *     UpdateException: 没有可打开下载页的应用。
     */
    fun openReleasePage()

    /**
     * 打开“安装未知应用”授权页。
     *
     * Throws:
     *     UpdateException: 无法打开授权页。
     */
    fun openInstallPermissionSettings()
}
