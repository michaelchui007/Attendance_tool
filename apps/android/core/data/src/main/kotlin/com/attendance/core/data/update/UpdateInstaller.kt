package com.attendance.core.data.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

/**
 * 拉起系统安装器。
 *
 * 安装包位于应用私有目录，必须通过 FileProvider 授权给系统安装器读取；应用未获得
 * “安装未知应用”权限时，先引导用户到授权页。
 *
 * @param context 任意上下文，只使用应用上下文。
 */
class UpdateInstaller(context: Context) {
    private val appContext = context.applicationContext

    /**
     * 当前应用是否已获得安装未知来源应用的权限。
     *
     * Returns:
     *     已授权为 true。
     */
    fun canInstallPackages(): Boolean = appContext.packageManager.canRequestPackageInstalls()

    /**
     * 生成安装私有目录中安装包的意图。
     *
     * Args:
     *     packageFile: 已通过校验的安装包。
     *
     * Returns:
     *     可直接启动的安装意图。
     *
     * Throws:
     *     UpdateException: 安装包不存在或无法生成授权地址。
     */
    fun installIntent(packageFile: File): Intent {
        if (!packageFile.isFile) throw UpdateException("安装包不存在：${packageFile.name}")
        val uri = try {
            FileProvider.getUriForFile(appContext, "${appContext.packageName}.files", packageFile)
        } catch (error: IllegalArgumentException) {
            throw UpdateException("无法授权安装包给系统安装器：${error.message}", error)
        }
        return installIntent(uri)
    }

    /**
     * 生成安装用户所选安装包的意图。
     *
     * Args:
     *     uri: 文件选择器返回的内容地址。
     *
     * Returns:
     *     可直接启动的安装意图。
     */
    fun installIntent(uri: Uri): Intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, APK_MIME)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * 生成“安装未知应用”授权页的意图。
     *
     * Returns:
     *     指向本应用授权页的意图。
     */
    fun installPermissionIntent(): Intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
        data = Uri.parse("package:${appContext.packageName}")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * 启动意图。
     *
     * Args:
     *     intent: 待启动的意图。
     *
     * Throws:
     *     UpdateException: 系统没有可处理该意图的应用或启动被拒绝。
     */
    fun start(intent: Intent) {
        try {
            appContext.startActivity(intent)
        } catch (error: Exception) {
            throw UpdateException("无法启动系统安装器：${error.message}", error)
        }
    }

    private companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
    }
}
