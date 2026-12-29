package com.attendance.core.data.update

import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** 验证安装包校验的大小、清单摘要与资产摘要三重比对。 */
class UpdateVerifierTest {
    private val bytes = "abc".toByteArray()
    private val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val assetName = "AttendanceTool_0.6.0_android_arm64-v8a.apk"

    private fun candidate(size: Long = bytes.size.toLong(), digest: String? = null) = UpdateCandidate(
        version = SemanticVersion.parse("0.6.0"),
        tagName = "v0.6.0",
        notes = "",
        asset = GitHubAsset(
            name = assetName,
            browserDownloadUrl = "https://github.com/michaelchui007/Attendance_tool/releases/download/v0.6.0/$assetName",
            digest = digest,
            size = size,
        ),
        releasePageUrl = "https://github.com/michaelchui007/Attendance_tool/releases/tag/v0.6.0",
        mandatory = false,
    )

    @Test
    fun `三项一致时通过`() {
        val checksums = "$digest  $assetName"

        assertEquals(digest, UpdateVerifier.verify(bytes.size.toLong(), digest, candidate(), checksums))
        assertEquals(
            digest,
            UpdateVerifier.verify(bytes.size.toLong(), digest.uppercase(), candidate(digest = "sha256:$digest"), checksums),
        )
    }

    @Test
    fun `大小不一致时拒绝`() {
        val error = assertFailsWith<UpdateException> {
            UpdateVerifier.verify(bytes.size + 1L, digest, candidate(), "$digest  $assetName")
        }

        assertEquals("下载文件大小与 Release 记录不一致，请重新下载。", error.message)
    }

    @Test
    fun `清单摘要不一致时拒绝`() {
        val error = assertFailsWith<UpdateException> {
            UpdateVerifier.verify(bytes.size.toLong(), digest, candidate(), "${"b".repeat(64)}  $assetName")
        }

        assertEquals("安装包 SHA-256 校验失败，已阻止安装。", error.message)
    }

    @Test
    fun `资产摘要不一致时拒绝`() {
        val error = assertFailsWith<UpdateException> {
            UpdateVerifier.verify(
                bytes.size.toLong(),
                digest,
                candidate(digest = "sha256:${"b".repeat(64)}"),
                "$digest  $assetName",
            )
        }

        assertEquals("安装包与 GitHub 资产摘要不一致，已阻止安装。", error.message)
    }

    @Test
    fun `清单缺少当前安装包时拒绝`() {
        val error = assertFailsWith<UpdateException> {
            UpdateVerifier.verify(bytes.size.toLong(), digest, candidate(), "$digest  other.apk")
        }

        assertEquals("发布页的 SHA256SUMS.txt 中没有当前安装包的校验值。", error.message)
    }
}
