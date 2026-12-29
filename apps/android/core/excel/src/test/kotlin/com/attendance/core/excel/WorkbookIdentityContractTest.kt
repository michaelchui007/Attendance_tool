package com.attendance.core.excel

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * 验证工作簿内容标识的稳定范围和拒绝分支。
 *
 * 基准值由桌面端 Python `workbook_fingerprint` 对同一组包条目计算，
 * 因此这里既覆盖“哪些差异不应改变标识”，也覆盖“哪些包必须被拒绝”。
 */
class WorkbookIdentityContractTest {
    private val mainNs = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private val relNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private val packageNs = "http://schemas.openxmlformats.org/package/2006/relationships"
    private val contentNs = "http://schemas.openxmlformats.org/package/2006/content-types"
    private val worksheetRelation = "$relNs/worksheet"
    private val worksheetType =
        "application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"
    private val workbookType =
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"

    private val sheetRow = """<sheet name="打卡详情" sheetId="1" r:id="rId1"/>"""
    private val stateRow = """<sheet name="_考勤工具配置" sheetId="2" r:id="rId2"/>"""
    private val sheetLink =
        """<Relationship Id="rId1" Type="$worksheetRelation" Target="worksheets/sheet1.xml"/>"""
    private val stateLink =
        """<Relationship Id="rId2" Type="$worksheetRelation" Target="/xl/worksheets/attendance-state.xml"/>"""
    private val workbookOverride =
        """<Override PartName="/xl/workbook.xml" ContentType="$workbookType"/>"""
    private val sheetOverride =
        """<Override PartName="/xl/worksheets/sheet1.xml" ContentType="$worksheetType"/>"""
    private val stateOverride =
        """<Override PartName="/xl/worksheets/attendance-state.xml" ContentType="$worksheetType"/>"""

    @Test
    fun `命名空间前缀、属性顺序和排版差异不改变指纹`() {
        assertEquals(PYTHON_REFERENCE, WorkbookIdentity.fingerprint(zipPackage(baseEntries())))
        assertEquals(PYTHON_REFERENCE, WorkbookIdentity.fingerprint(zipPackage(reformattedEntries())))
    }

    @Test
    fun `用户工作表内容变化会改变指纹`() {
        val changed = baseEntries().toMutableMap().apply {
            put("xl/worksheets/sheet1.xml", worksheet("乙"))
        }

        assertNotEquals(PYTHON_REFERENCE, WorkbookIdentity.fingerprint(zipPackage(changed)))
    }

    @Test
    fun `配置表内容变化不影响指纹`() {
        assertEquals(PYTHON_REFERENCE, WorkbookIdentity.fingerprint(zipPackage(configuredEntries("甲"))))
        assertEquals(PYTHON_REFERENCE, WorkbookIdentity.fingerprint(zipPackage(configuredEntries("乙"))))
    }

    @Test
    fun `读取器的内容标识取指纹前 16 位`() {
        val file = Files.createTempFile("attendance-identity-", ".xlsx").toFile()
        try {
            file.writeBytes(zipPackage(baseEntries()))

            assertEquals(PYTHON_REFERENCE.take(16), PoiSourceReader().identity(file.absolutePath))
            assertEquals(PYTHON_REFERENCE.take(16), WorkbookIdentity.of(file.absolutePath))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `缺少必要部件被拒绝`() {
        val entries = baseEntries().toMutableMap().apply { remove("xl/workbook.xml") }

        val error = assertFailsWith<WorkbookIdentityException> {
            WorkbookIdentity.fingerprint(zipPackage(entries))
        }
        assertEquals("工作簿包缺少必要部件：xl/workbook.xml", error.message)
    }

    @Test
    fun `缺少工作表注册信息被拒绝`() {
        val entries = baseEntries().toMutableMap().apply {
            put(
                "xl/workbook.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                    "<workbook xmlns=\"$mainNs\" xmlns:r=\"$relNs\"><calcPr calcId=\"1\"/></workbook>\n",
            )
        }

        val error = assertFailsWith<WorkbookIdentityException> {
            WorkbookIdentity.fingerprint(zipPackage(entries))
        }
        assertEquals("工作簿缺少工作表注册信息", error.message)
    }

    @Test
    fun `工作表引用不存在被拒绝`() {
        val entries = baseEntries().toMutableMap().apply {
            put("xl/workbook.xml", workbook(sheetRow.replace("rId1", "rId9")))
        }

        val error = assertFailsWith<WorkbookIdentityException> {
            WorkbookIdentity.fingerprint(zipPackage(entries))
        }
        assertEquals("工作表引用不存在", error.message)
    }

    @Test
    fun `外部工作表引用被拒绝`() {
        val entries = baseEntries().toMutableMap().apply {
            put(
                "xl/_rels/workbook.xml.rels",
                relationships(
                    """<Relationship Id="rId1" Type="$worksheetRelation" Target="https://example.com/sheet1.xml" TargetMode="External"/>""",
                ),
            )
        }

        val error = assertFailsWith<WorkbookIdentityException> {
            WorkbookIdentity.fingerprint(zipPackage(entries))
        }
        assertEquals("不支持外部工作表引用", error.message)
    }

    @Test
    fun `配置表关系类型不是普通工作表被拒绝`() {
        val entries = configuredEntries("甲").toMutableMap().apply {
            put(
                "xl/_rels/workbook.xml.rels",
                relationships(
                    sheetLink,
                    """<Relationship Id="rId2" Type="$relNs/chartsheet" Target="/xl/worksheets/attendance-state.xml"/>""",
                ),
            )
        }

        val error = assertFailsWith<WorkbookIdentityException> {
            WorkbookIdentity.fingerprint(zipPackage(entries))
        }
        assertEquals("配置工作表引用无效或与其他表共用数据", error.message)
    }

    @Test
    fun `绝对路径条目被拒绝`() {
        val entries = baseEntries().toMutableMap().apply { put("/xl/evil.xml", "<evil/>") }

        val error = assertFailsWith<WorkbookIdentityException> {
            WorkbookIdentity.fingerprint(zipPackage(entries))
        }
        assertEquals("工作簿包包含无效内部路径", error.message)
    }

    @Test
    fun `同名重复条目被拒绝`() {
        val error = assertFailsWith<WorkbookIdentityException> {
            WorkbookIdentity.fingerprint(duplicatedPackage())
        }
        assertEquals("工作簿包重复或解压后过大，无法安全保存配置", error.message)
    }

    @Test
    fun `DOCTYPE 声明被拒绝`() {
        val entries = baseEntries().toMutableMap().apply {
            put(
                "xl/workbook.xml",
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n" +
                    "<!DOCTYPE workbook [<!ENTITY xxe SYSTEM \"file:///etc/passwd\">]>\n" +
                    "<workbook xmlns=\"$mainNs\" xmlns:r=\"$relNs\"><sheets>$sheetRow</sheets>&xxe;</workbook>\n",
            )
        }

        val error = assertFailsWith<WorkbookIdentityException> {
            WorkbookIdentity.fingerprint(zipPackage(entries))
        }
        assertTrue(error.message!!.startsWith("无法解析工作簿 XML"))
    }

    /** 构造不含配置表的最小工作簿包。 */
    private fun baseEntries(): Map<String, String> = linkedMapOf(
        "[Content_Types].xml" to contentTypes(workbookOverride, sheetOverride),
        "xl/workbook.xml" to workbook(sheetRow),
        "xl/_rels/workbook.xml.rels" to relationships(sheetLink),
        "xl/worksheets/sheet1.xml" to worksheet("甲"),
    )

    /**
     * 在基础包上加入独立配置表。
     *
     * Args:
     *     state: 写入配置表的单元格文本，用于验证其内容不影响指纹。
     *
     * Returns:
     *     含配置表的包条目。
     */
    private fun configuredEntries(state: String): Map<String, String> =
        baseEntries().toMutableMap().apply {
            put("[Content_Types].xml", contentTypes(workbookOverride, sheetOverride, stateOverride))
            put("xl/workbook.xml", workbook(sheetRow, stateRow))
            put("xl/_rels/workbook.xml.rels", relationships(sheetLink, stateLink))
            put("xl/worksheets/attendance-state.xml", worksheet(state))
        }

    /** 仅改变前缀、属性顺序、排版和注释，结构与基础包一致。 */
    private fun reformattedEntries(): Map<String, String> = baseEntries().toMutableMap().apply {
        put(
            "[Content_Types].xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                "<ct:Types xmlns:ct=\"$contentNs\">" +
                "<ct:Default ContentType=\"application/vnd.openxmlformats-package.relationships+xml\" Extension=\"rels\"/>" +
                "<ct:Default ContentType=\"application/xml\" Extension=\"xml\"/>" +
                "<ct:Override ContentType=\"$workbookType\" PartName=\"/xl/workbook.xml\"/>" +
                "<ct:Override ContentType=\"$worksheetType\" PartName=\"/xl/worksheets/sheet1.xml\"/>" +
                "</ct:Types>",
        )
        put(
            "xl/workbook.xml",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" +
                "<x:workbook xmlns:x=\"$mainNs\" xmlns:r=\"$relNs\">" +
                "<x:sheets><x:sheet r:id=\"rId1\" sheetId=\"1\" name=\"打卡详情\"/></x:sheets>" +
                "<!-- 注释不参与结构 --></x:workbook>",
        )
        put(
            "xl/_rels/workbook.xml.rels",
            relationships("""<Relationship Target="worksheets/sheet1.xml" Type="$worksheetRelation" Id="rId1"/>"""),
        )
    }

    /**
     * 生成工作簿注册 XML。
     *
     * Args:
     *     sheets: 工作表注册项。
     *
     * Returns:
     *     `xl/workbook.xml` 文本。
     */
    private fun workbook(vararg sheets: String): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<workbook xmlns=\"$mainNs\" xmlns:r=\"$relNs\">\n")
        append("  <sheets>\n")
        sheets.forEach { append("    ").append(it).append('\n') }
        append("  </sheets>\n")
        append("</workbook>\n")
    }

    /**
     * 生成关系注册 XML。
     *
     * Args:
     *     links: 关系注册项。
     *
     * Returns:
     *     `xl/_rels/workbook.xml.rels` 文本。
     */
    private fun relationships(vararg links: String): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<Relationships xmlns=\"$packageNs\">\n")
        links.forEach { append("  ").append(it).append('\n') }
        append("</Relationships>\n")
    }

    /**
     * 生成内容类型注册 XML。
     *
     * Args:
     *     overrides: 部件内容类型覆盖项。
     *
     * Returns:
     *     `[Content_Types].xml` 文本。
     */
    private fun contentTypes(vararg overrides: String): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<Types xmlns=\"$contentNs\">\n")
        append("  <Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>\n")
        append("  <Default Extension=\"xml\" ContentType=\"application/xml\"/>\n")
        overrides.forEach { append("  ").append(it).append('\n') }
        append("</Types>\n")
    }

    /**
     * 生成只含一个内联字符串单元格的工作表。
     *
     * Args:
     *     cell: A1 单元格的文本。
     *
     * Returns:
     *     工作表 XML 文本。
     */
    private fun worksheet(cell: String): String =
        """<worksheet xmlns="$mainNs"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>$cell</t></is></c></row></sheetData></worksheet>"""

    /**
     * 把 UTF-8 文本条目写入 ZIP 包。
     *
     * Args:
     *     entries: 条目名到文本的映射。
     *
     * Returns:
     *     完整包字节。
     */
    private fun zipPackage(entries: Map<String, String>): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            for ((name, value) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return output.toByteArray()
    }

    /**
     * 构造同名条目出现两次的包，模拟 ZIP 名称混淆。
     *
     * `ZipOutputStream` 不允许重复名称，因此按 ZIP 规范手工写入本地头和中央目录。
     *
     * Returns:
     *     含两个 `xl/workbook.xml` 条目的完整包字节。
     */
    private fun duplicatedPackage(): ByteArray {
        val name = "xl/workbook.xml".toByteArray(Charsets.UTF_8)
        val contents = listOf(
            workbook(sheetRow).toByteArray(Charsets.UTF_8),
            workbook(sheetRow, stateRow).toByteArray(Charsets.UTF_8),
        )
        val output = ByteArrayOutputStream()
        val central = ByteArrayOutputStream()
        contents.forEach { data ->
            val offset = output.size()
            val crc = CRC32().apply { update(data) }.value.toInt()
            output.write(localHeader(name, data.size, crc))
            output.write(data)
            central.write(centralHeader(name, data.size, crc, offset))
        }
        val centralOffset = output.size()
        val centralBytes = central.toByteArray()
        output.write(centralBytes)
        output.write(endRecord(contents.size, centralBytes.size, centralOffset))
        return output.toByteArray()
    }

    /**
     * 生成 ZIP 本地文件头。
     *
     * Args:
     *     name: 条目名字节。
     *     size: 未压缩大小。
     *     crc: 条目内容的 CRC-32。
     *
     * Returns:
     *     本地文件头字节。
     */
    private fun localHeader(name: ByteArray, size: Int, crc: Int): ByteArray =
        record(30 + name.size) {
            putInt(0x04034b50)
            putShort(20)
            putShort(0x0800)
            putShort(0)
            putShort(0)
            putShort(0x0021)
            putInt(crc)
            putInt(size)
            putInt(size)
            putShort(name.size.toShort())
            putShort(0)
            put(name)
        }

    /**
     * 生成 ZIP 中央目录项。
     *
     * Args:
     *     name: 条目名字节。
     *     size: 未压缩大小。
     *     crc: 条目内容的 CRC-32。
     *     offset: 本地文件头在包内的偏移。
     *
     * Returns:
     *     中央目录项字节。
     */
    private fun centralHeader(name: ByteArray, size: Int, crc: Int, offset: Int): ByteArray =
        record(46 + name.size) {
            putInt(0x02014b50)
            putShort(20)
            putShort(20)
            putShort(0x0800)
            putShort(0)
            putShort(0)
            putShort(0x0021)
            putInt(crc)
            putInt(size)
            putInt(size)
            putShort(name.size.toShort())
            putShort(0)
            putShort(0)
            putShort(0)
            putShort(0)
            putInt(0)
            putInt(offset)
            put(name)
        }

    /**
     * 生成 ZIP 中央目录结束记录。
     *
     * Args:
     *     count: 条目总数。
     *     centralSize: 中央目录字节数。
     *     centralOffset: 中央目录在包内的偏移。
     *
     * Returns:
     *     结束记录字节。
     */
    private fun endRecord(count: Int, centralSize: Int, centralOffset: Int): ByteArray =
        record(22) {
            putInt(0x06054b50)
            putShort(0)
            putShort(0)
            putShort(count.toShort())
            putShort(count.toShort())
            putInt(centralSize)
            putInt(centralOffset)
            putShort(0)
        }

    /**
     * 按小端序写入定长二进制记录。
     *
     * Args:
     *     size: 记录字节数上限。
     *     block: 写入字段的回调。
     *
     * Returns:
     *     实际写入的字节。
     */
    private fun record(size: Int, block: ByteBuffer.() -> Unit): ByteArray {
        val buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.block()
        return buffer.array().copyOf(buffer.position())
    }

    private companion object {
        /** 由桌面端 Python `workbook_fingerprint` 对 `baseEntries()` 的包内容计算。 */
        const val PYTHON_REFERENCE =
            "cedc2805b0d3561accf0f1f4f404fb5329ae0a5a7e15a9635b55d3de420f1340"
    }
}
