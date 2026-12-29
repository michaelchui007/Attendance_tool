package com.attendance.core.data.file

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 把外部应用提供的工作簿复制到应用私有目录。
 *
 * 内容 URI 的读取权限只在当前任务内有效，因此导入必须立即完成复制，后续计算只访问私有副本。
 *
 * @param context 任意上下文，只使用应用上下文。
 * @param store 私有副本存储。
 */
class WorkbookImporter(context: Context, private val store: WorkbookFileStore) {
    private val appContext = context.applicationContext

    /**
     * 导入单个内容 URI。
     *
     * Args:
     *     uri: 文件选择器、分享或“用其他应用打开”提供的内容 URI。
     *
     * Returns:
     *     新建或已有的私有副本。
     *
     * Throws:
     *     WorkbookImportException: URI 无法读取或内容不是 `.xlsx`。
     */
    suspend fun importUri(uri: Uri): ImportedWorkbook = withContext(Dispatchers.IO) {
        val displayName = resolveDisplayName(uri)
        val stream = try {
            appContext.contentResolver.openInputStream(uri)
                ?: throw WorkbookImportException("无法读取文件：$displayName")
        } catch (error: SecurityException) {
            throw WorkbookImportException("文件读取授权已失效，请重新选择或再次从企业微信打开：$displayName", error)
        }
        stream.use { input -> store.importWorkbook(input, displayName) }
    }

    /**
     * 按顺序导入多个内容 URI。
     *
     * 任一文件失败时抛出异常，此前已导入的副本保留在存储中，调用方可以继续列出和清理。
     *
     * Args:
     *     uris: 待导入的内容 URI。
     *
     * Returns:
     *     与输入顺序一致的私有副本。
     *
     * Throws:
     *     WorkbookImportException: 任一 URI 无法读取或内容不是 `.xlsx`。
     */
    suspend fun importUris(uris: Iterable<Uri>): List<ImportedWorkbook> = uris.map { importUri(it) }

    /**
     * 向提供方查询显示名，查询失败时退回 URI 的最后一段。
     *
     * Args:
     *     uri: 待导入的内容 URI。
     *
     * Returns:
     *     原始文件名；无法确定时为默认显示名。
     */
    private fun resolveDisplayName(uri: Uri): String {
        val fromProvider = try {
            appContext.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
                }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            null
        }
        return fromProvider?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.takeIf { it.isNotBlank() }
            ?: FileNames.DEFAULT_DISPLAY_NAME
    }
}
