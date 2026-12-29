package com.attendance.core.engine

import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.engine.model.CalculationStatus
import com.attendance.core.engine.model.CompensatoryLeaveRecord
import com.attendance.core.engine.model.GeneralLeaveRecord
import com.attendance.core.engine.model.PunchRecord
import com.attendance.core.engine.model.PunchType
import com.attendance.core.model.CalculationSettings
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.io.TempDir

/** 以内存来源模拟工作簿读取，测试只验证合并规则，不依赖真实报表。 */
private class FakeSourceReader : SourceReader {
    private val sources = mutableMapOf<String, AttendanceSource>()
    private val identities = mutableMapOf<String, String>()
    var readCount: Int = 0
        private set

    fun register(path: Path, identity: String, source: AttendanceSource) {
        val key = path.toFile().canonicalPath
        identities[key] = identity
        sources[key] = source
    }

    override fun read(path: String): AttendanceSource {
        readCount += 1
        return sources[File(path).canonicalPath] ?: error("未注册来源：$path")
    }

    override fun identity(path: String): String =
        identities[File(path).canonicalPath] ?: error("未注册内容标识：$path")
}

private fun punch(day: LocalDate, clock: String, type: PunchType): PunchRecord {
    val timestamp = LocalDateTime.parse("${day}T$clock")
    return PunchRecord("测试员工", "tester", timestamp, resolveWorkDate(timestamp), type, "测试地点", "正常")
}

private fun source(
    start: LocalDate,
    end: LocalDate,
    records: List<PunchRecord> = emptyList(),
    compensatory: List<CompensatoryLeaveRecord> = emptyList(),
    general: List<GeneralLeaveRecord> = emptyList(),
    generatedAt: LocalDateTime? = null,
    account: String = "tester",
) = AttendanceSource(
    inputPath = "unused.xlsx",
    employeeName = "测试员工",
    employeeAccount = account,
    startDate = start,
    endDate = end,
    records = records,
    compensatoryLeaveRecords = compensatory,
    leaveRecords = general,
    generatedAt = generatedAt,
)

private fun calculate(source: AttendanceSource) = calculateAttendance(
    source,
    HolidayCalendar.forPeriod(source.startDate, source.endDate),
    Schedules.normalize(CalculationSettings()),
)

class SourceMergerTest {
    @TempDir
    lateinit var tempDir: Path

    private fun file(name: String, content: String = name): Path =
        Files.writeString(tempDir.resolve(name), content)

    @Test
    fun `重复内容只合并一次并保留原始选择路径`() {
        val reader = FakeSourceReader()
        val day = LocalDate.of(2026, 12, 8)
        val records = listOf(punch(day, "09:00", PunchType.CHECK_IN), punch(day, "18:00", PunchType.CHECK_OUT))
        val first = file("甲.xlsx")
        val clone = file("甲副本.xlsx")
        val identity = "a".repeat(64)
        reader.register(first, identity, source(day, day, records))
        reader.register(clone, identity, source(day, day, records))

        val result = SourceMerger(reader).merge(listOf(first.toString(), clone.toString()))

        assertEquals(0, result.cacheHits)
        assertEquals(2, result.source.files.size)
        assertEquals(null, result.source.files[0].duplicateOf)
        assertEquals(result.source.files[0].id, result.source.files[1].duplicateOf)
        assertEquals(first.toString(), result.source.files[0].inputPath)
        assertEquals(clone.toString(), result.source.files[1].inputPath)
        assertEquals(first.toFile().canonicalPath, result.source.inputPath)
        assertEquals(2, result.source.records.size)
        assertEquals(1, result.source.records.first().sources.size)
        assertTrue(result.source.conflicts.isEmpty())
    }

    @Test
    fun `互补上下班跨文件合并且不形成冲突`() {
        val reader = FakeSourceReader()
        val upperDay = LocalDate.of(2026, 10, 31)
        val lowerDay = LocalDate.of(2026, 11, 1)
        val upper = file("月末.xlsx")
        val lower = file("月初.xlsx")
        reader.register(upper, "b".repeat(64), source(upperDay, upperDay,
            listOf(punch(upperDay, "09:00", PunchType.CHECK_IN))))
        reader.register(lower, "c".repeat(64), source(lowerDay, lowerDay,
            listOf(punch(lowerDay, "03:59", PunchType.CHECK_OUT))))

        val merged = SourceMerger(reader).merge(listOf(lower.toString(), upper.toString())).source

        assertTrue(merged.conflicts.isEmpty())
        assertEquals(upperDay, merged.startDate)
        assertEquals(lowerDay, merged.endDate)
        assertEquals(setOf(upperDay, lowerDay), merged.coveredDates)
        assertEquals(2, merged.records.size)
        assertEquals(upperDay, merged.records.last().workDate)
        assertEquals(2, calculate(merged).days.first().records.size)
    }

    @Test
    fun `同日版本冲突需选择且选择会过滤打卡和假勤`() {
        val reader = FakeSourceReader()
        val day = LocalDate.of(2026, 12, 8)
        val first = file("申请版.xlsx")
        val second = file("无申请版.xlsx")
        val leave = CompensatoryLeaveRecord(day, 480, "调休假8小时", "打卡详情",
            startAt = day.atTime(9, 0), endAt = day.atTime(18, 30))
        val annual = GeneralLeaveRecord(day, "年假", 1.0, "天", "年假1天", "概况统计与打卡明细")
        reader.register(first, "d".repeat(64), source(day, day,
            listOf(punch(day, "09:00", PunchType.CHECK_IN), punch(day, "18:00", PunchType.CHECK_OUT)),
            compensatory = listOf(leave), general = listOf(annual)))
        reader.register(second, "e".repeat(64), source(day, day,
            listOf(punch(day, "10:00", PunchType.CHECK_IN), punch(day, "19:00", PunchType.CHECK_OUT))))

        val merger = SourceMerger(reader)
        val unresolved = merger.merge(listOf(first.toString(), second.toString())).source
        val conflict = unresolved.conflicts.single()
        assertFalse(conflict.resolved)
        assertEquals(null, conflict.selectedSourceId)
        assertEquals(listOf("d".repeat(16), "e".repeat(16)), conflict.sourceIds)
        assertEquals(CalculationStatus.SOURCE_CONFLICT, calculate(unresolved).days.single().status)

        val secondId = unresolved.files.first { it.name == "无申请版.xlsx" }.id
        val selected = merger.merge(
            listOf(first.toString(), second.toString()),
            mapOf(day.toString() to secondId, "2026-12-09" to "unused"),
        ).source
        assertTrue(selected.conflicts.single().resolved)
        assertFalse(selected.conflicts.single().automatic)
        assertEquals("手动选择来源", selected.conflicts.single().selectionReason)
        assertEquals(mapOf(day.toString() to secondId), selected.sourceChoices)
        val result = calculate(selected).days.single()
        assertEquals(listOf(10, 19), result.records.map { it.timestamp.hour })
        assertTrue(result.leaveRecords.isEmpty())
        assertTrue(result.generalLeaveRecords.isEmpty())

        val error = assertFailsWith<IllegalArgumentException> {
            merger.merge(listOf(first.toString(), second.toString()), mapOf(day.toString() to "old-file"))
        }
        assertTrue(error.message!!.contains("选择的来源已失效"))
    }

    @Test
    fun `较早制表时间自动优先且时间不完整时不猜测`() {
        val reader = FakeSourceReader()
        val day = LocalDate.of(2026, 12, 8)
        val old = file("旧.xlsx")
        val new = file("新.xlsx")
        val unknown = file("未知时间.xlsx")
        reader.register(old, "1".repeat(64), source(day, day,
            listOf(punch(day, "08:00", PunchType.CHECK_IN), punch(day, "17:00", PunchType.CHECK_OUT)),
            generatedAt = LocalDateTime.of(2026, 12, 20, 10, 0)))
        reader.register(new, "2".repeat(64), source(day, day,
            listOf(punch(day, "09:00", PunchType.CHECK_IN), punch(day, "18:00", PunchType.CHECK_OUT)),
            generatedAt = LocalDateTime.of(2026, 12, 23, 10, 0)))
        reader.register(unknown, "3".repeat(64), source(day, day,
            listOf(punch(day, "10:00", PunchType.CHECK_IN), punch(day, "19:00", PunchType.CHECK_OUT))))
        val merger = SourceMerger(reader)

        listOf(listOf(new, old), listOf(old, new)).forEach { paths ->
            val merged = merger.merge(paths.map(Path::toString)).source
            val conflict = merged.conflicts.single()
            assertTrue(conflict.resolved)
            assertTrue(conflict.automatic)
            assertEquals("较早制表时间的报表优先", conflict.selectionReason)
            assertEquals("旧.xlsx", merged.files.first { it.id == conflict.selectedSourceId }.name)
            assertEquals(8, calculate(merged).days.single().firstCheckIn!!.hour)
        }

        val newId = "2".repeat(16)
        val manual = merger.merge(listOf(new.toString(), old.toString()), mapOf(day.toString() to newId)).source
        assertFalse(manual.conflicts.single().automatic)
        assertEquals(9, calculate(manual).days.single().firstCheckIn!!.hour)

        val incomplete = merger.merge(listOf(old.toString(), new.toString(), unknown.toString())).source
        assertFalse(incomplete.conflicts.single().resolved)
        assertEquals(3, incomplete.conflicts.single().sourceIds.size)
    }

    @Test
    fun `多来源缺少账号或员工不同禁止合并`() {
        val reader = FakeSourceReader()
        val firstDay = LocalDate.of(2026, 11, 1)
        val secondDay = LocalDate.of(2026, 12, 1)
        val first = file("无账号十一月.xlsx")
        val second = file("无账号十二月.xlsx")
        val employee = file("有账号十一月.xlsx")
        val other = file("其他员工.xlsx")
        reader.register(first, "4".repeat(64), source(firstDay, firstDay, account = ""))
        reader.register(second, "5".repeat(64), source(secondDay, secondDay, account = ""))
        reader.register(employee, "7".repeat(64), source(firstDay, firstDay))
        reader.register(other, "6".repeat(64), source(secondDay, secondDay, account = "other"))
        val merger = SourceMerger(reader)

        assertEquals("", merger.merge(listOf(first.toString())).source.employeeAccount)
        assertTrue(
            assertFailsWith<IllegalArgumentException> {
                merger.merge(listOf(first.toString(), second.toString()))
            }.message!!.contains("不能仅凭姓名")
        )
        assertTrue(
            assertFailsWith<IllegalArgumentException> {
                merger.merge(listOf(employee.toString(), other.toString()))
            }.message!!.contains("不同员工")
        )
    }

    @Test
    fun `跨月同一申请去重并保留双方来源`() {
        val reader = FakeSourceReader()
        val november = LocalDate.of(2026, 11, 30)
        val december = LocalDate.of(2026, 12, 1)
        val start = november.atTime(9, 0)
        val end = december.atTime(18, 30)
        fun compensatory(day: LocalDate) = CompensatoryLeaveRecord(day, 960, "调休假16小时", "打卡详情",
            startAt = start, endAt = end)
        fun annual(day: LocalDate) = GeneralLeaveRecord(day, "年假", 2.0, "天", "年假2天", "打卡详情",
            startAt = start, endAt = end, itemIndex = 0)
        val first = file("十一月.xlsx")
        val second = file("十二月.xlsx")
        reader.register(first, "7".repeat(64), source(november, november,
            compensatory = listOf(compensatory(november)), general = listOf(annual(november))))
        reader.register(second, "8".repeat(64), source(december, december,
            compensatory = listOf(compensatory(december)), general = listOf(annual(december))))

        val merged = SourceMerger(reader).merge(listOf(second.toString(), first.toString())).source

        assertTrue(merged.conflicts.isEmpty())
        assertEquals(1, merged.compensatoryLeaveRecords.size)
        assertEquals(2, merged.compensatoryLeaveRecords.single().sources.size)
        assertEquals(1, merged.leaveRecords.size)
        assertEquals(2, merged.leaveRecords.single().sources.size)
    }

    @Test
    fun `无区间申请的解析提示不改变合并身份`() {
        val reader = FakeSourceReader()
        val day = LocalDate.of(2026, 12, 8)
        val first = file("提示甲.xlsx")
        val second = file("提示乙.xlsx")
        fun leave(warning: String) = CompensatoryLeaveRecord(
            workDate = day,
            minutes = 120,
            description = "调休2小时",
            sourceSheet = "打卡详情",
            parseWarning = warning,
            itemIndex = 0,
        )
        reader.register(first, "b".repeat(64), source(day, day, compensatory = listOf(leave("提示甲"))))
        reader.register(second, "c".repeat(64), source(day, day, compensatory = listOf(leave("提示乙"))))

        val merged = SourceMerger(reader).merge(listOf(first.toString(), second.toString())).source

        assertTrue(merged.conflicts.isEmpty())
        assertEquals(1, merged.compensatoryLeaveRecords.size)
        assertEquals(2, merged.compensatoryLeaveRecords.single().sources.size)
    }

    @Test
    fun `缓存命中后文件变化会重新解析`() {
        val reader = FakeSourceReader()
        val cache = SourceCache()
        val merger = SourceMerger(reader, cache)
        val day = LocalDate.of(2026, 12, 8)
        val path = file("缓存.xlsx", "version-one")
        reader.register(path, "9".repeat(64), source(day, day,
            listOf(punch(day, "09:00", PunchType.CHECK_IN))))
        val progress = mutableListOf<Triple<String, Int, Int>>()
        val listener = MergeProgressListener { stage, current, total, _ -> progress += Triple(stage, current, total) }

        val first = merger.merge(listOf(path.toString()), progress = listener)
        val second = merger.merge(listOf(path.toString()))
        assertEquals(0, first.cacheHits)
        assertEquals(1, second.cacheHits)
        assertEquals(1, reader.readCount)
        assertTrue(second.source.files.single().cacheHit)
        assertEquals(listOf(Triple("parse", 1, 1)), progress)

        Files.writeString(path, "version-two")
        reader.register(path, "a".repeat(64), source(day, day,
            listOf(punch(day, "10:00", PunchType.CHECK_IN))))
        val changed = merger.merge(listOf(path.toString()))
        assertEquals(0, changed.cacheHits)
        assertEquals(2, reader.readCount)
        assertEquals(10, changed.source.records.single().timestamp.hour)
    }
}
