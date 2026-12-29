package com.attendance.core.data.file

import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 验证私有副本的命名、去重、拒绝分支和清理。 */
class WorkbookFileStoreTest {
    @TempDir
    lateinit var tempDir: Path

    private val root: File get() = tempDir.toFile()

    /** 生成带指定标记的最小压缩包，内容不同则摘要不同。 */
    private fun workbook(marker: String): ByteArray {
        val output = ByteArrayOutputStream()
        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("xl/workbook.xml"))
            zip.write("<workbook>$marker</workbook>".toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return output.toByteArray()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `导入后生成按内容命名的副本`() {
        val store = WorkbookFileStore(root)
        val bytes = workbook("甲")

        val imported = store.importWorkbook(ByteArrayInputStream(bytes), "7月考勤.xlsx", now = 1_000L)

        assertEquals(sha256(bytes), imported.id)
        assertEquals("7月考勤.xlsx", imported.displayName)
        assertEquals(bytes.size.toLong(), imported.sizeBytes)
        assertEquals(1_000L, imported.importedAt)
        val file = File(imported.path)
        assertTrue(file.isFile)
        assertEquals(imported.id + "__7月考勤.xlsx", file.name)
        assertContentEquals(bytes, file.readBytes())
        assertEquals(listOf(imported), store.list())
        assertEquals(imported, store.find(imported.id))
    }

    @Test
    fun `重复导入同一内容返回同一副本`() {
        val store = WorkbookFileStore(root)
        val bytes = workbook("甲")
        val first = store.importWorkbook(ByteArrayInputStream(bytes), "7月考勤.xlsx", now = 1_000L)

        val second = store.importWorkbook(ByteArrayInputStream(bytes), "副本.xlsx", now = 2_000L)

        assertEquals(first, second)
        assertEquals(listOf(first), store.list())
        assertEquals(1, root.listFiles()?.size)
    }

    @Test
    fun `无扩展名的压缩包补齐扩展名`() {
        val store = WorkbookFileStore(root)

        val imported = store.importWorkbook(ByteArrayInputStream(workbook("甲")), "7月考勤")

        assertEquals("7月考勤.xlsx", imported.displayName)
    }

    @Test
    fun `无法清洗的显示名使用默认名称`() {
        val store = WorkbookFileStore(root)

        val imported = store.importWorkbook(ByteArrayInputStream(workbook("甲")), "...")

        assertEquals(FileNames.DEFAULT_DISPLAY_NAME, imported.displayName)
    }

    @Test
    fun `非压缩包内容被拒绝且不留文件`() {
        val store = WorkbookFileStore(root)

        val error = assertFailsWith<WorkbookImportException> {
            store.importWorkbook(ByteArrayInputStream("plain text".toByteArray()), "报表.xlsx")
        }

        assertEquals("文件不是有效的 .xlsx 工作簿：报表.xlsx", error.message)
        assertEquals(0, root.listFiles()?.size)
    }

    @Test
    fun `空文件被拒绝`() {
        val store = WorkbookFileStore(root)

        assertFailsWith<WorkbookImportException> {
            store.importWorkbook(ByteArrayInputStream(ByteArray(0)), "报表.xlsx")
        }
    }

    @Test
    fun `旧版 xls 文件被明确拒绝`() {
        val store = WorkbookFileStore(root)
        val ole = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(),
        )

        val error = assertFailsWith<WorkbookImportException> {
            store.importWorkbook(ByteArrayInputStream(ole), "报表.xls")
        }

        assertEquals("暂不支持 .xls 格式，请另存为 .xlsx 后再导入：报表.xls", error.message)
    }

    @Test
    fun `超过大小上限被拒绝且不留文件`() {
        val store = WorkbookFileStore(root, maxBytes = 16)

        val error = assertFailsWith<WorkbookImportException> {
            store.importWorkbook(ByteArrayInputStream(workbook("甲")), "报表.xlsx")
        }

        assertTrue(error.message.orEmpty().startsWith("文件超过"))
        assertEquals(0, root.listFiles()?.size)
    }

    @Test
    fun `移除副本后目录为空`() {
        val store = WorkbookFileStore(root)
        val imported = store.importWorkbook(ByteArrayInputStream(workbook("甲")), "报表.xlsx")

        assertTrue(store.remove(imported.id))
        assertFalse(store.remove(imported.id))
        assertNull(store.find(imported.id))
        assertTrue(store.list().isEmpty())
        assertEquals(0, root.listFiles()?.size)
    }

    @Test
    fun `清除全部副本`() {
        val store = WorkbookFileStore(root)
        store.importWorkbook(ByteArrayInputStream(workbook("甲")), "甲.xlsx")
        store.importWorkbook(ByteArrayInputStream(workbook("乙")), "乙.xlsx")
        assertEquals(2, store.list().size)

        store.clear()

        assertTrue(store.list().isEmpty())
    }

    @Test
    fun `列表按导入时间升序`() {
        val store = WorkbookFileStore(root)
        val later = store.importWorkbook(ByteArrayInputStream(workbook("乙")), "乙.xlsx", now = 2_000L)
        val earlier = store.importWorkbook(ByteArrayInputStream(workbook("甲")), "甲.xlsx", now = 1_000L)

        assertEquals(listOf(earlier, later), store.list())
    }

    @Test
    fun `中断留下的临时文件不会出现在列表中`() {
        val store = WorkbookFileStore(root)
        File(root, "import-123.part").writeBytes(workbook("甲"))
        assertTrue(store.list().isEmpty())

        store.importWorkbook(ByteArrayInputStream(workbook("乙")), "乙.xlsx")

        assertEquals(1, store.list().size)
        assertEquals(1, root.listFiles()?.size)
    }

    @Test
    fun `非法标识不会匹配任何文件`() {
        val store = WorkbookFileStore(root)
        store.importWorkbook(ByteArrayInputStream(workbook("甲")), "甲.xlsx")

        assertNull(store.find(".."))
        assertNull(store.find("../" + "a".repeat(64)))
        assertFalse(store.remove("a".repeat(63)))
        assertEquals(1, store.list().size)
    }

    @Test
    fun `目录不存在时列表为空`() {
        val store = WorkbookFileStore(File(root, "missing"))

        assertTrue(store.list().isEmpty())
    }
}
