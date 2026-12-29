package com.attendance.core.engine

import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.engine.model.DayOverride
import com.attendance.core.engine.model.PunchRecord
import com.attendance.core.engine.model.PunchType
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.junit.jupiter.api.io.TempDir

/** 返回固定来源的读取器，内容标识满足合并器的十六进制要求。 */
private class StubSourceReader(private val source: AttendanceSource) : SourceReader {
    override fun read(path: String): AttendanceSource = source

    override fun identity(path: String): String = "0123456789abcdef"
}

/**
 * 引擎实现不会真正挂起，测试用最小续体直接运行挂起函数，
 * 避免为测试单独引入协程依赖；出现真实挂起点时用例会明确失败。
 */
private fun <T> runSuspend(block: suspend () -> T): T {
    var outcome: Result<T>? = null
    block.startCoroutine(Continuation(EmptyCoroutineContext) { outcome = it })
    return checkNotNull(outcome) { "挂起函数没有同步返回" }.getOrThrow()
}

/** 验证计算请求里的每日修订能够到达计算器并影响结果。 */
class KotlinCalculationEngineTest {
    @TempDir
    lateinit var tempDir: Path

    private val workday: LocalDate = LocalDate.of(2026, 11, 3)

    private fun punch(clock: String, type: PunchType): PunchRecord {
        val stamp = LocalDateTime.parse("${workday}T$clock")
        return PunchRecord("测试员工", "tester", stamp, resolveWorkDate(stamp), type, "")
    }

    private fun source(): AttendanceSource = AttendanceSource(
        inputPath = "source.xlsx",
        employeeName = "测试员工",
        employeeAccount = "tester",
        startDate = workday,
        endDate = workday,
        records = listOf(
            punch("09:00", PunchType.CHECK_IN),
            punch("18:00", PunchType.CHECK_OUT),
        ),
    )

    private fun engine(): KotlinCalculationEngine = KotlinCalculationEngine(StubSourceReader(source()))

    private fun workbookPath(): String = Files.writeString(tempDir.resolve("source.xlsx"), "stub").toString()

    @Test
    fun `未提供修订时按源表时间计算`() {
        val result = runSuspend { engine().calculate(CalculationRequest(paths = listOf(workbookPath()))) }

        val day = result.days.single()
        assertEquals("2026-11-03T09:00", day.firstCheckIn)
        assertEquals("2026-11-03T18:00", day.lastCheckOut)
    }

    @Test
    fun `请求中的时间修订生效`() {
        val request = CalculationRequest(
            paths = listOf(workbookPath()),
            overrides = listOf(
                DayOverride(
                    workDate = workday,
                    hasTimes = true,
                    firstCheckIn = LocalDateTime.parse("2026-11-03T10:00"),
                    lastCheckOut = LocalDateTime.parse("2026-11-03T18:00"),
                ),
            ),
        )

        val result = runSuspend { engine().calculate(request) }

        val day = result.days.single()
        assertEquals("2026-11-03T10:00", day.firstCheckIn)
        assertEquals("2026-11-03T18:00", day.lastCheckOut)
    }

    @Test
    fun `请求中的净剩修订生效`() {
        val request = CalculationRequest(
            paths = listOf(workbookPath()),
            overrides = listOf(DayOverride(workDate = workday, balanceAdjustmentMinutes = 0)),
        )

        val result = runSuspend { engine().calculate(request) }

        assertEquals(0, result.days.single().netExtraMinutes)
    }

    @Test
    fun `超出统计期间的修订被拒绝`() {
        val request = CalculationRequest(
            paths = listOf(workbookPath()),
            overrides = listOf(DayOverride(workDate = workday.plusDays(1), balanceAdjustmentMinutes = 0)),
        )

        val error = assertFailsWith<IllegalArgumentException> { runSuspend { engine().calculate(request) } }

        assertEquals("修订日期超出统计期间或重复", error.message)
    }
}
