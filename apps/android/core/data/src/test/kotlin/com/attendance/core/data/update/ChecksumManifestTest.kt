package com.attendance.core.data.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** 验证校验清单解析。 */
class ChecksumManifestTest {
    private val digest = "a".repeat(64)
    private val assetName = "AttendanceTool_0.6.0_android_arm64-v8a.apk"

    @Test
    fun `按资产名取出校验值`() {
        val checksums = "$digest  $assetName\n${"b".repeat(64)}  other.apk\n"

        assertEquals(digest, ChecksumManifest.digestOf(checksums, assetName))
    }

    @Test
    fun `兼容带星号的文件名并统一小写`() {
        val checksums = "${digest.uppercase()} *$assetName"

        assertEquals(digest, ChecksumManifest.digestOf(checksums, assetName))
    }

    @Test
    fun `缺少资产或摘要格式非法时拒绝`() {
        val message = "发布页的 SHA256SUMS.txt 中没有当前安装包的校验值。"

        assertEquals(message, assertFailsWith<UpdateException> { ChecksumManifest.digestOf("", assetName) }.message)
        assertEquals(
            message,
            assertFailsWith<UpdateException> { ChecksumManifest.digestOf("${"a".repeat(63)}  $assetName", assetName) }.message,
        )
        assertEquals(
            message,
            assertFailsWith<UpdateException> { ChecksumManifest.digestOf("$digest  ${assetName}x", assetName) }.message,
        )
    }
}
