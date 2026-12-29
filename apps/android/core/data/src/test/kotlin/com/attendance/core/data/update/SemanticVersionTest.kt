package com.attendance.core.data.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 验证版本号解析与比较，规则与桌面端 semver 一致。 */
class SemanticVersionTest {
    @Test
    fun `解析正式版本`() {
        assertEquals(SemanticVersion(0, 5, 0), SemanticVersion.parse("0.5.0"))
        assertEquals(SemanticVersion(0, 5, 0), SemanticVersion.parse("v0.5.0"))
        assertEquals(SemanticVersion(1, 12, 300), SemanticVersion.parse(" V1.12.300 "))
    }

    @Test
    fun `解析预发布版本并保留标识`() {
        val version = SemanticVersion.parse("0.5.0-beta.1")

        assertEquals(SemanticVersion(0, 5, 0, "beta.1"), version)
        assertTrue(version.isPrerelease)
        assertFalse(SemanticVersion.parse("0.5.0").isPrerelease)
    }

    @Test
    fun `构建元数据不参与比较和输出`() {
        val version = SemanticVersion.parse("1.2.3+build.5")

        assertEquals(SemanticVersion(1, 2, 3), version)
        assertEquals("1.2.3", version.toString())
    }

    @Test
    fun `非法版本号被拒绝`() {
        listOf("", "0.5", "0.5.0.1", "abc", "01.2.3", "1.02.3", "1.2.3-", "1.2.3-01", "1.2.3-beta..1", "v")
            .forEach { text -> assertFailsWith<IllegalArgumentException>("应拒绝：$text") { SemanticVersion.parse(text) } }
    }

    @Test
    fun `按数字段比较`() {
        assertTrue(SemanticVersion.parse("0.5.1") > SemanticVersion.parse("0.5.0"))
        assertTrue(SemanticVersion.parse("1.0.0") > SemanticVersion.parse("0.9.9"))
        assertTrue(SemanticVersion.parse("0.10.0") > SemanticVersion.parse("0.9.9"))
        assertEquals(0, SemanticVersion.parse("0.5.0").compareTo(SemanticVersion.parse("v0.5.0")))
    }

    @Test
    fun `正式版本高于预发布版本`() {
        assertTrue(SemanticVersion.parse("0.5.0") > SemanticVersion.parse("0.5.0-beta.1"))
        assertTrue(SemanticVersion.parse("0.5.0-beta.1") < SemanticVersion.parse("0.5.0"))
    }

    @Test
    fun `预发布标识按语义化规则比较`() {
        assertTrue(SemanticVersion.parse("0.5.0-beta.2") > SemanticVersion.parse("0.5.0-beta.1"))
        assertTrue(SemanticVersion.parse("0.5.0-beta.11") > SemanticVersion.parse("0.5.0-beta.2"))
        assertTrue(SemanticVersion.parse("0.5.0-beta") > SemanticVersion.parse("0.5.0-alpha"))
        assertTrue(SemanticVersion.parse("0.5.0-alpha.1") > SemanticVersion.parse("0.5.0-alpha"))
        assertTrue(SemanticVersion.parse("0.5.0-beta") > SemanticVersion.parse("0.5.0-1"))
    }

    @Test
    fun `输出保持原始格式`() {
        assertEquals("0.5.0", SemanticVersion.parse("v0.5.0").toString())
        assertEquals("0.5.0-beta.1", SemanticVersion.parse("0.5.0-beta.1").toString())
    }
}
