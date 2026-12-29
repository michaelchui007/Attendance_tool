package com.attendance.core.data.update

/**
 * 解析发布页的 `SHA256SUMS.txt`。
 *
 * 每一行是“摘要 文件名”，兼容 `sha256sum` 输出里文件名带 `*` 的写法；只接受 64 位十六进制
 * 摘要，文件名必须完全一致。
 */
object ChecksumManifest {

    /**
     * 取出指定资产的校验值。
     *
     * Args:
     *     checksums: `SHA256SUMS.txt` 全文。
     *     assetName: 资产文件名。
     *
     * Returns:
     *     小写十六进制 SHA-256。
     *
     * Throws:
     *     UpdateException: 清单中没有该资产或摘要格式非法。
     */
    fun digestOf(checksums: String, assetName: String): String {
        for (line in checksums.lineSequence()) {
            val fields = line.trim().split(WHITESPACE)
            if (fields.size < 2) continue
            val digest = fields[0]
            val name = fields[1].removePrefix("*")
            if (name == assetName && isSha256(digest)) return digest.lowercase()
        }
        throw UpdateException("发布页的 SHA256SUMS.txt 中没有当前安装包的校验值。")
    }

    private fun isSha256(value: String): Boolean =
        value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    private val WHITESPACE = Regex("\\s+")
}
