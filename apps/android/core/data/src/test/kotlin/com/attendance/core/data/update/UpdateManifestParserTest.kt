package com.attendance.core.data.update

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class UpdateManifestParserTest {
    @Test
    fun `完整 manifest 被解析并规范化摘要`() {
        val manifest = UpdateManifestParser.parse(
            """
            {
              "version": "v0.5.1",
              "apkUrl": "https://updates.example.com/app.apk",
              "sha256": "AABBCCDDEEFF00112233445566778899AABBCCDDEEFF00112233445566778899",
              "sizeBytes": 1024,
              "notes": "修复问题",
              "mandatory": true,
              "releasePageUrl": "https://updates.example.com/release"
            }
            """.trimIndent(),
        )

        assertEquals("v0.5.1", manifest.version)
        assertEquals(1024, manifest.sizeBytes)
        assertEquals(true, manifest.mandatory)
        assertEquals(manifest.sha256, manifest.sha256.lowercase())
    }

    @Test
    fun `非 HTTPS 地址和非法摘要被拒绝`() {
        val insecure = """
            {"version":"0.5.1","apkUrl":"http://updates.example.com/app.apk","sha256":"${"a".repeat(64)}"}
        """.trimIndent()
        val invalidDigest = """
            {"version":"0.5.1","apkUrl":"https://updates.example.com/app.apk","sha256":"abc"}
        """.trimIndent()

        assertFailsWith<UpdateException> { UpdateManifestParser.parse(insecure) }
        assertFailsWith<UpdateException> { UpdateManifestParser.parse(invalidDigest) }
    }
}
