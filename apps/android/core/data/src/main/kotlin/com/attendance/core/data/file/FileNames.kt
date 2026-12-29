package com.attendance.core.data.file

/**
 * 文件名清洗。
 *
 * 导入的显示名来自外部应用，可能带路径分隔符、控制字符或超长内容。这里只保留最后一个路径
 * 分隔符之后的部分，把非法字符替换成下划线，并保证 UTF-8 编码后不超过文件系统限制。
 */
object FileNames {
    /** 外部无法提供文件名时使用的导入显示名。 */
    const val DEFAULT_DISPLAY_NAME: String = "导入报表.xlsx"

    /** 调用方没有给出导出名称时使用的文件名。 */
    const val DEFAULT_EXPORT_NAME: String = "考勤统计.xlsx"

    /** 显示名 UTF-8 编码后的最大字节数，给内容哈希前缀和分隔符留出余量。 */
    private const val MAX_BYTES = 150

    /** 识别扩展名时允许的最大长度（含点号），避免把正文中的句点误判为扩展名。 */
    private const val MAX_EXTENSION_LENGTH = 12

    private const val XLSX_EXTENSION = ".xlsx"

    private val ILLEGAL = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]")

    /**
     * 清洗显示名。
     *
     * Args:
     *     raw: 外部应用提供的原始名称。
     *
     * Returns:
     *     可安全用作文件名的文本；没有任何可用字符时返回空串。
     */
    fun sanitize(raw: String): String {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
        val cleaned = ILLEGAL.replace(base, "_").trim().trim('.')
        return truncate(cleaned)
    }

    /**
     * 保证名称以 `.xlsx` 结尾。
     *
     * Args:
     *     name: 已清洗的名称。
     *
     * Returns:
     *     带 `.xlsx` 扩展名的名称。
     */
    fun withXlsxExtension(name: String): String =
        if (name.endsWith(XLSX_EXTENSION, ignoreCase = true)) name else name + XLSX_EXTENSION

    /**
     * 按 UTF-8 字节数截断，超长时保留扩展名。
     *
     * Args:
     *     value: 已清洗的名称。
     *
     * Returns:
     *     不超过字节上限的名称；截断后没有任何可用字符时返回空串。
     */
    private fun truncate(value: String): String {
        if (value.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) return value
        val dot = value.lastIndexOf('.')
        val extension = if (dot > 0 && value.length - dot <= MAX_EXTENSION_LENGTH) value.substring(dot) else ""
        val base = if (extension.isEmpty()) value else value.substring(0, dot)
        val budget = MAX_BYTES - extension.toByteArray(Charsets.UTF_8).size
        val truncated = truncateUtf8(base, budget).trimEnd(' ', '.')
        return if (truncated.isEmpty()) "" else truncated + extension
    }

    /**
     * 逐个码点累加字节数，保证不会把一个字符截成两半。
     *
     * Args:
     *     value: 待截断的文本。
     *     maxBytes: 允许的最大 UTF-8 字节数。
     *
     * Returns:
     *     截断后的文本。
     */
    private fun truncateUtf8(value: String, maxBytes: Int): String {
        val builder = StringBuilder()
        var bytes = 0
        var index = 0
        while (index < value.length) {
            val next = value.offsetByCodePoints(index, 1)
            val codePoint = value.substring(index, next)
            val size = codePoint.toByteArray(Charsets.UTF_8).size
            if (bytes + size > maxBytes) break
            builder.append(codePoint)
            bytes += size
            index = next
        }
        return builder.toString()
    }
}
