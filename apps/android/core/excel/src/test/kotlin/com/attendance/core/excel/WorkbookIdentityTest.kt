package com.attendance.core.excel

import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** 验证 Kotlin 工作簿指纹与桌面端 Python 基准保持一致。 */
class WorkbookIdentityTest {
    private val mainNs = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private val relNs = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private val packageNs = "http://schemas.openxmlformats.org/package/2006/relationships"
    private val contentNs = "http://schemas.openxmlformats.org/package/2006/content-types"
    private val worksheetRelation = "$relNs/worksheet"

    @Test
    fun `无配置表的指纹与 Python 基准一致`() {
        val data = zipPackage(baseEntries())

        assertEquals(PYTHON_REFERENCE, WorkbookIdentity.fingerprint(data))
        val file = Files.createTempFile("attendance-identity-", ".xlsx").toFile()
        try {
            file.writeBytes(data)
            assertEquals(PYTHON_REFERENCE.take(16), WorkbookIdentity.of(file.absolutePath))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `配置表及其注册项不影响源内容指纹`() {
        val configured = zipPackage(configuredEntries())

        assertEquals(PYTHON_REFERENCE, WorkbookIdentity.fingerprint(configured))
        assertEquals(
            WorkbookIdentity.fingerprint(zipPackage(baseEntries())),
            WorkbookIdentity.fingerprint(configured),
        )
    }

    @Test
    fun `重复配置表名称被拒绝`() {
        val entries = baseEntries().toMutableMap()
        entries["xl/workbook.xml"] = """
            <?xml version="1.0" encoding="UTF-8"?>
            <workbook xmlns="$mainNs" xmlns:r="$relNs">
              <sheets>
                <sheet name="打卡详情" sheetId="1" r:id="rId1"/>
                <sheet name="_考勤工具配置" sheetId="2" r:id="rId2"/>
                <sheet name="_考勤工具配置" sheetId="3" r:id="rId3"/>
              </sheets>
            </workbook>
        """.trimIndent()
        entries["xl/_rels/workbook.xml.rels"] = relationships(
            """<Relationship Id="rId1" Type="$worksheetRelation" Target="worksheets/sheet1.xml"/>""",
            """<Relationship Id="rId2" Type="$worksheetRelation" Target="worksheets/state-2.xml"/>""",
            """<Relationship Id="rId3" Type="$worksheetRelation" Target="worksheets/state-3.xml"/>""",
        )

        val error = assertFailsWith<WorkbookIdentityException> {
            WorkbookIdentity.fingerprint(zipPackage(entries))
        }
        assertEquals("配置工作表名称重复", error.message)
    }

    @Test
    fun `配置表与用户表共用部件被拒绝`() {
        val entries = configuredEntries().toMutableMap()
        entries["xl/_rels/workbook.xml.rels"] = relationships(
            """<Relationship Id="rId1" Type="$worksheetRelation" Target="worksheets/sheet1.xml"/>""",
            """<Relationship Id="rId2" Type="$worksheetRelation" Target="worksheets/sheet1.xml"/>""",
        )

        val error = assertFailsWith<WorkbookIdentityException> {
            WorkbookIdentity.fingerprint(zipPackage(entries))
        }
        assertEquals("配置工作表引用无效或与其他表共用数据", error.message)
    }

    @Test
    fun `包内上级目录路径被拒绝`() {
        val entries = baseEntries().toMutableMap()
        entries["../outside.xml"] = "<outside/>"

        val error = assertFailsWith<WorkbookIdentityException> {
            WorkbookIdentity.fingerprint(zipPackage(entries))
        }
        assertEquals("工作簿包包含无效内部路径", error.message)
    }

    /** 构造不含考勤工具配置表的最小工作簿包。 */
    private fun baseEntries(): Map<String, String> = linkedMapOf(
        "[Content_Types].xml" to """
            <?xml version="1.0" encoding="UTF-8"?>
            <Types xmlns="$contentNs">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Default Extension="xml" ContentType="application/xml"/>
              <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
              <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
            </Types>
        """.trimIndent() + "\n",
        "xl/workbook.xml" to """
            <?xml version="1.0" encoding="UTF-8"?>
            <x:workbook xmlns:x="$mainNs" xmlns:r="$relNs" xmlns:mc="urn:mc" xmlns:x14ac="urn:x14ac" mc:Ignorable="x14ac">
              <x:fileVersion appName="xl&quot;\" lastEdited="7&#10;9" 名称="中文"/>
              <!-- 注释不参与结构 -->
              <x:sheets>
                <x:sheet name="打卡详情" sheetId="1" r:id="rId1"/>
              </x:sheets>
              <x:definedNames><x:definedName name="x"> 　值${'\t'} </x:definedName></x:definedNames>
              <x:calcPr calcId="191029" fullCalcOnLoad="1"/>
            </x:workbook>
        """.trimIndent() + "\n",
        "xl/_rels/workbook.xml.rels" to relationships(
            """<Relationship Id="rId1" Type="$worksheetRelation" Target="worksheets/sheet1.xml"/>""",
        ),
        "xl/worksheets/sheet1.xml" to """
            <?xml version="1.0" encoding="UTF-8"?>
            <worksheet xmlns="$mainNs">
              <sheetData>
                <row r="1"><c r="A1" t="inlineStr"><is><t xml:space="preserve">  中文${'\t'} </t></is></c></row>
              </sheetData>
            </worksheet>
        """.trimIndent() + "\n",
        "xl/styles.xml" to
            """<styleSheet xmlns="$mainNs"><fonts count="1"/></styleSheet>""",
        "xl/é.xml" to "<é/>",
        "xl/\uE000.xml" to "<private/>",
        "xl/😀.xml" to "<emoji/>",
        "docProps/core.xml" to "<core><title>考勤</title></core>",
    )

    /** 在基础工作簿上加入独立配置表，同时改变注册 XML 的前缀和排版。 */
    private fun configuredEntries(): Map<String, String> = baseEntries().toMutableMap().apply {
        put("[Content_Types].xml", """
            <?xml version="1.0" encoding="UTF-8"?>
            <Types xmlns="$contentNs"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/worksheets/attendance-state.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>
        """.trimIndent())
        put("xl/workbook.xml", """
            <?xml version="1.0" encoding="UTF-8"?>
            <workbook xmlns="$mainNs" xmlns:r="$relNs" xmlns:mc="urn:mc" xmlns:x14ac="urn:x14ac" mc:Ignorable="x14ac"><fileVersion appName="xl&quot;\" lastEdited="7&#10;9" 名称="中文"/><sheets><sheet name="打卡详情" sheetId="1" r:id="rId1"/><sheet name="_考勤工具配置" sheetId="2" r:id="rId2"/></sheets><definedNames><definedName name="x"> 　值${'\t'} </definedName></definedNames><calcPr calcId="191029" fullCalcOnLoad="1"/></workbook>
        """.trimIndent())
        put("xl/_rels/workbook.xml.rels", relationships(
            """<Relationship Id="rId1" Type="$worksheetRelation" Target="worksheets/sheet1.xml"/>""",
            """<Relationship Id="rId2" Type="$worksheetRelation" Target="/xl/worksheets/attendance-state.xml"/>""",
        ))
        put(
            "xl/worksheets/attendance-state.xml",
            """<worksheet xmlns="$mainNs"><sheetData/></worksheet>""",
        )
    }

    /** 生成关系注册 XML。 */
    private fun relationships(vararg links: String): String = buildString {
        // 不使用 trimIndent：多条关系会在插值后引入更浅的缩进，导致 XML 声明前残留空格而解析失败。
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<Relationships xmlns=\"$packageNs\">\n")
        links.forEach { append("  ").append(it).append('\n') }
        append("</Relationships>\n")
    }

    /** 把 UTF-8 文本条目写入 ZIP 包。 */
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

    private companion object {
        /** 由桌面端 Python `workbook_fingerprint` 对同字节内容计算。 */
        const val PYTHON_REFERENCE =
            "c374282bbbe4969bba7f335f0079302354ad2d380a38c437f71f5724f2f55b2b"
    }
}
