package com.attendance.core.data.file

/**
 * 已导入到应用私有目录的工作簿。
 *
 * @param id 内容 SHA-256，兼作私有副本标识，重复导入同一内容会得到同一个标识。
 * @param displayName 用户可见的文件名。
 * @param path 私有副本的绝对路径，可直接交给计算引擎。
 * @param sizeBytes 副本字节数。
 * @param importedAt 导入完成时间，毫秒时间戳。
 */
data class ImportedWorkbook(
    val id: String,
    val displayName: String,
    val path: String,
    val sizeBytes: Long,
    val importedAt: Long,
)
