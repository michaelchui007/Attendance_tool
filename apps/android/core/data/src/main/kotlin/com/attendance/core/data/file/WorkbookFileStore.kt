package com.attendance.core.data.file

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** 导入失败时抛出，文案可直接展示给用户。 */
class WorkbookImportException(message: String, cause: Throwable? = null) : IllegalArgumentException(message, cause)

/**
 * 导入工作簿的私有存储。
 *
 * 副本按内容 SHA-256 命名，同一内容重复导入不会产生第二份副本。目录里只有内容文件，列表
 * 直接从文件名还原，因此没有清单损坏的问题。导入先写入 `.part` 临时文件，校验通过后再改名，
 * 中断不会留下半成品。
 *
 * @param rootDir 存放副本的目录，不存在时在首次导入时创建。
 * @param maxBytes 单个副本的字节数上限，超过即拒绝导入。
 */
class WorkbookFileStore(
    private val rootDir: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {
    /**
     * 按导入时间升序列出全部副本。
     *
     * Returns:
     *     全部副本；目录不存在时为空列表。
     */
    fun list(): List<ImportedWorkbook> {
        val files = rootDir.listFiles() ?: return emptyList()
        return files.mapNotNull { toWorkbook(it) }
            .sortedWith(compareBy({ it.importedAt }, { it.displayName }, { it.id }))
    }

    /**
     * 按内容标识查找副本。
     *
     * Args:
     *     id: 内容 SHA-256。
     *
     * Returns:
     *     匹配的副本；不存在或标识非法时为 null。
     */
    fun find(id: String): ImportedWorkbook? = fileOf(id)?.let { toWorkbook(it) }

    /**
     * 把输入流保存为私有副本，输入流由调用方负责关闭。
     *
     * 导入不读取文件扩展名，只检查文件头：`.xlsx` 是压缩包，旧版 `.xls` 会被明确拒绝。
     * 同一内容已存在时直接返回已有副本，不覆盖原显示名。
     *
     * Args:
     *     source: 工作簿内容。
     *     displayName: 外部应用提供的原始文件名。
     *     now: 导入时间，毫秒时间戳，默认取当前时间。
     *
     * Returns:
     *     新建或已有的私有副本。
     *
     * Throws:
     *     WorkbookImportException: 目录无法创建、内容不是 `.xlsx`、超过大小上限或保存失败。
     */
    @Synchronized
    fun importWorkbook(
        source: InputStream,
        displayName: String,
        now: Long = System.currentTimeMillis(),
    ): ImportedWorkbook {
        val label = displayName.trim().take(LABEL_MAX_LENGTH).ifEmpty { FileNames.DEFAULT_DISPLAY_NAME }
        if (!rootDir.isDirectory && !rootDir.mkdirs()) {
            throw WorkbookImportException("无法创建导入目录")
        }
        rootDir.listFiles()?.filter { it.name.endsWith(PARTIAL_SUFFIX) }?.forEach { it.delete() }

        val digest = MessageDigest.getInstance("SHA-256")
        val header = ByteArray(ZIP_MAGIC.size)
        var headerSize = 0
        var total = 0L
        val partial = File.createTempFile("import-", PARTIAL_SUFFIX, rootDir)
        try {
            partial.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > maxBytes) {
                        throw WorkbookImportException("文件超过 ${maxBytes / 1024 / 1024} MB 上限：$label")
                    }
                    if (headerSize < header.size) {
                        val count = minOf(read, header.size - headerSize)
                        buffer.copyInto(header, headerSize, 0, count)
                        headerSize += count
                    }
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
            }
            if (!matchesMagic(header, ZIP_MAGIC)) {
                val message = if (matchesMagic(header, OLE_MAGIC)) {
                    "暂不支持 .xls 格式，请另存为 .xlsx 后再导入：$label"
                } else {
                    "文件不是有效的 .xlsx 工作簿：$label"
                }
                throw WorkbookImportException(message)
            }
            val id = digest.digest().toHex()
            find(id)?.let { return it }
            val name = FileNames.withXlsxExtension(FileNames.sanitize(displayName).ifEmpty { FileNames.DEFAULT_DISPLAY_NAME })
            val target = File(rootDir, id + SEPARATOR + name)
            if (!partial.renameTo(target)) {
                throw WorkbookImportException("无法保存导入的文件：$label")
            }
            target.setLastModified(now)
            return ImportedWorkbook(id, name, target.absolutePath, total, now)
        } finally {
            if (partial.exists()) partial.delete()
        }
    }

    /**
     * 删除指定副本。
     *
     * Args:
     *     id: 内容 SHA-256。
     *
     * Returns:
     *     是否删除了副本；不存在或标识非法时为 false。
     */
    fun remove(id: String): Boolean = fileOf(id)?.delete() ?: false

    /** 删除全部副本，保留其他文件。 */
    fun clear() {
        rootDir.listFiles()?.forEach { file -> if (toWorkbook(file) != null) file.delete() }
    }

    /**
     * 定位内容标识对应的文件。
     *
     * Args:
     *     id: 内容 SHA-256。
     *
     * Returns:
     *     匹配的文件；不存在或标识非法时为 null。
     */
    private fun fileOf(id: String): File? {
        if (!isContentId(id)) return null
        return rootDir.listFiles()?.firstOrNull { it.name.startsWith(id + SEPARATOR) }
    }

    /**
     * 从文件名还原副本信息。
     *
     * Args:
     *     file: 目录中的文件。
     *
     * Returns:
     *     副本信息；文件不符合命名规则时为 null。
     */
    private fun toWorkbook(file: File): ImportedWorkbook? {
        if (!file.isFile) return null
        val name = file.name
        if (name.length <= ID_LENGTH + SEPARATOR.length) return null
        val id = name.substring(0, ID_LENGTH)
        if (!isContentId(id)) return null
        if (name.substring(ID_LENGTH, ID_LENGTH + SEPARATOR.length) != SEPARATOR) return null
        return ImportedWorkbook(
            id = id,
            displayName = name.substring(ID_LENGTH + SEPARATOR.length),
            path = file.absolutePath,
            sizeBytes = file.length(),
            importedAt = file.lastModified(),
        )
    }

    private fun isContentId(value: String): Boolean =
        value.length == ID_LENGTH && value.all { it in '0'..'9' || it in 'a'..'f' }

    private fun matchesMagic(header: ByteArray, magic: ByteArray): Boolean =
        header.size >= magic.size && magic.indices.all { header[it] == magic[it] }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    companion object {
        /** 单个副本的默认大小上限：64 MB。 */
        const val DEFAULT_MAX_BYTES: Long = 64L * 1024 * 1024

        private const val ID_LENGTH = 64
        private const val SEPARATOR = "__"
        private const val PARTIAL_SUFFIX = ".part"
        private const val LABEL_MAX_LENGTH = 80
        private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        private val OLE_MAGIC = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte())
    }
}
