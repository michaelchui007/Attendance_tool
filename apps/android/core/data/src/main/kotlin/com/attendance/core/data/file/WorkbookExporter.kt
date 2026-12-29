package com.attendance.core.data.file

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.ChecksSdkIntAtLeast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 导出失败时抛出，文案可直接展示给用户。 */
class WorkbookExportException(message: String) : IllegalStateException(message)

/**
 * 把生成的工作簿保存到用户可访问的位置。
 *
 * Android 10 及以上通过 MediaStore 写入系统下载目录，不需要存储权限；更早的版本由用户通过
 * 系统文件选择器指定目标，再调用 [exportTo] 写入。
 *
 * @param context 任意上下文，只使用应用上下文。
 */
class WorkbookExporter(context: Context) {
    private val appContext = context.applicationContext

    /**
     * 当前系统是否支持直接保存到下载目录。
     *
     * Returns:
     *     Android 10 及以上为 true。
     */
    @ChecksSdkIntAtLeast(api = Build.VERSION_CODES.Q)
    fun supportsDownloads(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /**
     * 保存到系统下载目录的“考勤统计”文件夹。
     *
     * Args:
     *     source: 待保存的工作簿文件。
     *     displayName: 用户可见的文件名，清洗后自动补齐 `.xlsx` 扩展名。
     *
     * Returns:
     *     新建文件的 content URI，可直接用于分享；同名文件由系统自动改名。
     *
     * Throws:
     *     WorkbookExportException: 系统版本不支持、源文件不存在、无法创建或写入文件。
     */
    suspend fun exportToDownloads(source: File, displayName: String): Uri = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            throw WorkbookExportException("当前系统版本不支持直接保存到下载目录，请使用系统文件选择器保存")
        }
        val name = FileNames.withXlsxExtension(
            FileNames.sanitize(displayName).ifEmpty { FileNames.DEFAULT_EXPORT_NAME },
        )
        val resolver = appContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, WorkbookMimeTypes.XLSX)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$EXPORT_FOLDER")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val target = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw WorkbookExportException("无法在下载目录创建文件：$name")
        try {
            write(source, target)
        } catch (error: Exception) {
            resolver.delete(target, null, null)
            throw error
        }
        resolver.update(target, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        target
    }

    /**
     * 保存到用户通过系统文件选择器指定的内容 URI。
     *
     * Args:
     *     source: 待保存的工作簿文件。
     *     target: `ACTION_CREATE_DOCUMENT` 返回的内容 URI。
     *
     * Throws:
     *     WorkbookExportException: 源文件不存在或目标无法写入。
     */
    suspend fun exportTo(source: File, target: Uri) {
        withContext(Dispatchers.IO) { write(source, target) }
    }

    /**
     * 把源文件内容写入目标 URI，失败时不清理用户选定的目标。
     *
     * Args:
     *     source: 待保存的工作簿文件。
     *     target: 目标内容 URI。
     *
     * Throws:
     *     WorkbookExportException: 源文件不存在或目标无法写入。
     */
    private fun write(source: File, target: Uri) {
        if (!source.isFile) throw WorkbookExportException("导出文件不存在：${source.name}")
        val output = appContext.contentResolver.openOutputStream(target, "wt")
            ?: throw WorkbookExportException("无法写入所选位置")
        output.use { stream -> source.inputStream().use { input -> input.copyTo(stream) } }
    }

    private companion object {
        /** 下载目录下的专用文件夹名。 */
        const val EXPORT_FOLDER = "考勤统计"
    }
}
