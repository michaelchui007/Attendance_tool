package com.attendance.core.data.update

/**
 * 下载完成后的安装包校验。
 *
 * 校验顺序与桌面端一致：先比对 Release 记录的大小，再比对 `SHA256SUMS.txt`，最后比对
 * GitHub 资产自带摘要；任何一项不一致都阻止安装。
 */
object UpdateVerifier {

    /**
     * 校验下载结果。
     *
     * Args:
     *     sizeBytes: 实际下载的字节数。
     *     sha256: 实际内容的十六进制 SHA-256。
     *     candidate: 待安装的新版本。
     *     checksums: `SHA256SUMS.txt` 全文。
     *
     * Returns:
     *     通过校验的小写十六进制摘要。
     *
     * Throws:
     *     UpdateException: 大小、清单摘要或资产摘要任一不一致。
     */
    fun verify(sizeBytes: Long, sha256: String, candidate: UpdateCandidate, checksums: String): String {
        val expectedSize = candidate.asset.size
        if (expectedSize > 0 && expectedSize != sizeBytes) {
            throw UpdateException("下载文件大小与 Release 记录不一致，请重新下载。")
        }
        val expected = ChecksumManifest.digestOf(checksums, candidate.asset.name)
        val actual = sha256.lowercase()
        if (actual != expected) {
            throw UpdateException("安装包 SHA-256 校验失败，已阻止安装。")
        }
        val apiDigest = candidate.asset.digest?.removePrefix("sha256:")?.takeIf { it.isNotBlank() }
        if (apiDigest != null && !apiDigest.equals(actual, ignoreCase = true)) {
            throw UpdateException("安装包与 GitHub 资产摘要不一致，已阻止安装。")
        }
        return actual
    }
}
