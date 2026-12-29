package com.attendance.core.data.file

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 验证外部文件名的清洗和扩展名补齐。 */
class FileNamesTest {
    @Test
    fun `只保留最后一个路径分隔符之后的部分`() {
        assertEquals("报表.xlsx", FileNames.sanitize("C:\\Users\\张三\\报表.xlsx"))
        assertEquals("报表.xlsx", FileNames.sanitize("/storage/emulated/0/报表.xlsx"))
    }

    @Test
    fun `非法字符替换为下划线`() {
        assertEquals("报表_2026__.xlsx", FileNames.sanitize("报表:2026*?.xlsx"))
        assertEquals("a_b.xlsx", FileNames.sanitize("a\u0000b.xlsx"))
    }

    @Test
    fun `首尾空白和点号被去掉`() {
        assertEquals("报表.xlsx", FileNames.sanitize("  ..报表.xlsx. "))
    }

    @Test
    fun `没有可用字符时返回空串`() {
        assertEquals("", FileNames.sanitize(""))
        assertEquals("", FileNames.sanitize("   "))
        assertEquals("", FileNames.sanitize("..."))
        assertEquals("", FileNames.sanitize("/"))
    }

    @Test
    fun `超长名称按字节截断并保留扩展名`() {
        val name = FileNames.sanitize("考".repeat(200) + ".xlsx")

        assertTrue(name.endsWith(".xlsx"))
        assertTrue(name.toByteArray(Charsets.UTF_8).size <= 150)
        assertEquals("考".repeat(48) + ".xlsx", name)
    }

    @Test
    fun `截断不会拆开代理对`() {
        val name = FileNames.sanitize("😀".repeat(100))

        assertTrue(name.toByteArray(Charsets.UTF_8).size <= 150)
        assertEquals("😀".repeat(37), name)
    }

    @Test
    fun `补齐 xlsx 扩展名`() {
        assertEquals("报表.xlsx", FileNames.withXlsxExtension("报表"))
        assertEquals("报表.XLSX", FileNames.withXlsxExtension("报表.XLSX"))
        assertEquals("报表.xlsx", FileNames.withXlsxExtension("报表.xlsx"))
    }
}
