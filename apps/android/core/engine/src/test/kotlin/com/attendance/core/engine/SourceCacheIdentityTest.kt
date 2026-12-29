package com.attendance.core.engine

import com.attendance.core.engine.model.AttendanceSource
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/** 生成不含记录的空来源，标识测试不关心解析内容。 */
private fun emptySource(path: String): AttendanceSource = AttendanceSource(
    inputPath = path,
    employeeName = "测试员工",
    employeeAccount = "tester",
    startDate = LocalDate.of(2026, 12, 8),
    endDate = LocalDate.of(2026, 12, 8),
    records = emptyList(),
)

/** 返回固定内容标识的读取器，用于单独验证标识校验规则。 */
private class FixedIdentityReader(var identity: String) : SourceReader {
    var identityCalls: Int = 0
        private set
    var readCalls: Int = 0
        private set

    override fun read(path: String): AttendanceSource {
        readCalls += 1
        return emptySource(path)
    }

    override fun identity(path: String): String {
        identityCalls += 1
        return identity
    }
}

/** 不提供内容标识的读取器，模拟遗漏实现的来源。 */
private class NoIdentityReader : SourceReader {
    override fun read(path: String): AttendanceSource = emptySource(path)
}

/** 验证内容标识在缓存入口的规范化、校验和短路规则。 */
class SourceCacheIdentityTest {
    @TempDir
    lateinit var tempDir: Path

    private fun file(name: String): File = Files.writeString(tempDir.resolve(name), name).toFile()

    @Test
    fun `完整摘要统一小写并截取前 16 位`() {
        val reader = FixedIdentityReader("ABCDEF0123456789" + "0".repeat(48))

        val result = SourceCache().read(file("甲.xlsx"), reader)

        assertEquals("abcdef0123456789", result.identity)
        assertFalse(result.cacheHit)
        assertEquals(1, reader.identityCalls)
        assertEquals(1, reader.readCalls)
    }

    @Test
    fun `标识首尾空白不影响结果`() {
        val reader = FixedIdentityReader("  " + "a".repeat(64) + "\n")

        val result = SourceCache().read(file("乙.xlsx"), reader)

        assertEquals("a".repeat(16), result.identity)
    }

    @Test
    fun `标识不足 16 位或含非十六进制字符被拒绝且不解析`() {
        val invalid = listOf(
            "abc",
            "0123456789abcde",
            "g".repeat(16),
            "０１２３４５６７８９abcdef",
            "١٢٣٤٥٦٧٨٩٠١٢٣٤٥٦",
        )
        invalid.forEach { identity ->
            val reader = FixedIdentityReader(identity)

            val error = assertFailsWith<IllegalArgumentException> {
                SourceCache().read(file("丙.xlsx"), reader)
            }

            assertTrue(
                error.message!!.contains("工作簿内容标识须为至少 16 位十六进制"),
                "标识 $identity 应被拒绝，实际错误：${error.message}",
            )
            assertEquals(0, reader.readCalls)
        }
    }

    @Test
    fun `读取器未提供内容标识时合并直接失败`() {
        val path = file("丁.xlsx")

        val error = assertFailsWith<IllegalArgumentException> {
            SourceMerger(NoIdentityReader()).merge(listOf(path.toString()))
        }

        assertTrue(error.message!!.contains("来源读取器未提供内容标识"))
    }

    @Test
    fun `缓存命中时不重算内容标识`() {
        val reader = FixedIdentityReader("1".repeat(64))
        val cache = SourceCache()
        val path = file("戊.xlsx")

        val first = cache.read(path, reader)
        reader.identity = "invalid"
        val second = cache.read(path, reader)

        assertFalse(first.cacheHit)
        assertTrue(second.cacheHit)
        assertEquals(first.identity, second.identity)
        assertEquals(1, reader.identityCalls)
        assertEquals(1, reader.readCalls)
    }
}
