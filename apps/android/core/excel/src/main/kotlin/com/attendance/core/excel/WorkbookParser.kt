package com.attendance.core.excel

import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.engine.model.CompensatoryLeaveRecord
import com.attendance.core.engine.model.GeneralLeaveRecord
import com.attendance.core.engine.model.PunchRecord
import com.attendance.core.engine.model.PunchType
import com.attendance.core.engine.resolveWorkDate
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit
import java.util.regex.Pattern
import kotlin.math.abs

/** 报表无法解析时抛出，文案与 Python 引擎一致。 */
class AttendanceParseException(message: String) : IllegalArgumentException(message)

/** Java 正则结果快照，提供与 Kotlin MatchResult 相同的分组和范围访问方式。 */
private data class RegexMatch(
    val groupValues: List<String>,
    val range: IntRange,
)

/** 把企业微信考勤报表解析为考勤来源，规则与 Python 引擎的 parser 一致。 */
object WorkbookParser {
    private const val DETAIL_SHEET = "打卡详情"
    private const val SUMMARY_SHEET = "概况统计与打卡明细"

    private val METADATA_RANGE = regex("统计时间\\s*:\\s*(\\d{2})-(\\d{2})\\s*[～~\\-]\\s*(\\d{2})-(\\d{2})")
    private val METADATA_YEAR = regex("制表时间\\s*:\\s*(\\d{4})-")
    private val METADATA_GENERATED = regex("制表时间\\s*:\\s*(\\d{4}-\\d{2}-\\d{2})(?:\\s+(\\d{1,2}:\\d{2}))?")
    private val DATE = regex("(\\d{4})/(\\d{2})/(\\d{2})")
    private val TIME = regex("(\\d{1,2}):(\\d{2})(?::(\\d{2}))?")
    private val COMPENSATORY_LEAVE = regex("调休(?:假)?\\s*(\\d+(?:\\.\\d+)?)\\s*小时")
    private val GENERAL_LEAVE = regex("(年假|事假|病假|婚假|产假|陪产假|餐超假|丧假|育儿假)(\\d+(?:\\.\\d+)?)(小时|天)")
    private val LEAVE_DATETIME = regex("(?:(\\d{4})[/年-])?(\\d{1,2})[/月-](\\d{1,2})日?\\s+(\\d{1,2}):(\\d{2})")
    private val LEAVE_ITEM_BOUNDARY = regex("[；;\\n]|(?:年假|事假|病假|婚假|产假|陪产假|丧假|育儿假|补卡申请)")

    /**
     * 编译与 Python `re` 语义一致的 Unicode 正则。
     *
     * Android 不支持 `Pattern.UNICODE_CHARACTER_CLASS`，因此把 `\s` 显式替换为与 Python
     * `str.isspace()` 相同的字符集合。
     */
    private fun regex(pattern: String): Pattern = Pattern.compile(pattern.replace("\\s", UNICODE_SPACE))

    private const val UNICODE_SPACE =
        "[ \\t\\n\\u000B\\f\\r\\u001C-\\u001F\\u0085\\u00A0\\u1680\\u2000-\\u200A" +
            "\\u2028\\u2029\\u202F\\u205F\\u3000]"

    /** 收集全部匹配，避免复用 Matcher 时丢失已匹配结果。 */
    private fun findMatches(pattern: Pattern, text: String): List<RegexMatch> {
        val matcher = pattern.matcher(text)
        val matches = mutableListOf<RegexMatch>()
        while (matcher.find()) {
            matches.add(
                RegexMatch(
                    groupValues = (0..matcher.groupCount()).map { matcher.group(it).orEmpty() },
                    range = matcher.start()..(matcher.end() - 1),
                ),
            )
        }
        return matches
    }

    fun parse(path: String): AttendanceSource {
        val file = File(path)
        if (!file.exists()) throw AttendanceParseException("源文件不存在：$path")
        if (!path.lowercase().endsWith(".xlsx")) throw AttendanceParseException("当前仅支持 .xlsx 文件")
        PoiWorkbook.open(file).use { workbook ->
            if (!workbook.hasSheet(DETAIL_SHEET)) throw AttendanceParseException("Excel 中缺少“打卡详情”工作表")
            val detail = workbook.sheet(DETAIL_SHEET)
            val metadata = cellText(detail.cell(2, 0))
            val (startDate, endDate) = parsePeriod(metadata)
            val records = mutableListOf<PunchRecord>()
            val employees = linkedSetOf<Pair<String, String>>()
            val compensatory = linkedMapOf<Triple<LocalDate, String, Int>, CompensatoryLeaveRecord>()
            val general = linkedMapOf<Triple<LocalDate, String, Int>, GeneralLeaveRecord>()

            for (rowNumber in 5..detail.lastRowNumber) {
                val naturalDate = parseNaturalDate(detail.cell(rowNumber, 0))
                val name = cellText(detail.cell(rowNumber, 1)).trim()
                val account = cellText(detail.cell(rowNumber, 2)).trim()
                val punchTypeText = cellText(detail.cell(rowNumber, 6)).trim()
                val actualTime = parseTime(detail.cell(rowNumber, 8))
                val status = cellText(detail.cell(rowNumber, 9)).trim()
                val location = cellText(detail.cell(rowNumber, 10)).trim()
                val leaveText = detail.cell(rowNumber, 14)
                collectCompensatoryLeave(compensatory, naturalDate, leaveText, detail.title, rowNumber)
                collectGeneralLeave(general, naturalDate, leaveText, detail.title, rowNumber)
                if (naturalDate == null || name.isEmpty()) continue
                employees += name to account
                if (actualTime == null) continue
                val punchType = when {
                    punchTypeText.contains("上班") -> PunchType.CHECK_IN
                    punchTypeText.contains("下班") -> PunchType.CHECK_OUT
                    else -> continue
                }
                val timestamp = LocalDateTime.of(naturalDate, actualTime)
                records += PunchRecord(name, account, timestamp, resolveWorkDate(timestamp), punchType,
                    location, status, rowNumber)
            }

            if (workbook.hasSheet(SUMMARY_SHEET)) {
                val summary = workbook.sheet(SUMMARY_SHEET)
                for (rowNumber in 5..summary.lastRowNumber) {
                    val naturalDate = parseNaturalDate(summary.cell(rowNumber, 0))
                    val nameCell = summary.cell(rowNumber, 1)
                    if (isTruthy(nameCell)) {
                        employees += cellText(nameCell).trim() to cellText(summary.cell(rowNumber, 2)).trim()
                    }
                    val leaveText = summary.cell(rowNumber, 13)
                    collectCompensatoryLeave(compensatory, naturalDate, leaveText, summary.title, rowNumber)
                    collectGeneralLeave(general, naturalDate, leaveText, summary.title, rowNumber)
                }
            }

            if (employees.isEmpty()) throw AttendanceParseException("没有找到员工信息")
            if (employees.size != 1) {
                throw AttendanceParseException("源文件包含多个员工：" +
                    employees.map { it.first }.sorted().joinToString("、"))
            }
            val (employeeName, employeeAccount) = employees.first()
            return AttendanceSource(
                inputPath = file.absolutePath,
                employeeName = employeeName,
                employeeAccount = employeeAccount,
                startDate = startDate,
                endDate = endDate,
                records = records.sortedBy { it.timestamp },
                compensatoryLeaveRecords = compensatory.values.sortedWith(compareBy({ it.workDate }, { it.description })),
                leaveRecords = general.values.sortedWith(compareBy({ it.workDate }, { it.leaveType }, { it.itemIndex })),
                generatedAt = generatedAt(metadata),
            )
        }
    }

    private fun parsePeriod(metadata: String): Pair<LocalDate, LocalDate> {
        val range = METADATA_RANGE.matcher(metadata)
        val year = METADATA_YEAR.matcher(metadata)
        if (!range.find() || !year.find()) throw AttendanceParseException("无法从报表第二行解析统计日期范围")
        val startMonth = range.group(1).toInt()
        val startDay = range.group(2).toInt()
        val endMonth = range.group(3).toInt()
        val endDay = range.group(4).toInt()
        val endYear = year.group(1).toInt()
        val startYear = if (startMonth > endMonth) endYear - 1 else endYear
        return LocalDate.of(startYear, startMonth, startDay) to LocalDate.of(endYear, endMonth, endDay)
    }

    private fun generatedAt(metadata: String): LocalDateTime? {
        val matcher = METADATA_GENERATED.matcher(metadata)
        if (!matcher.find()) return null
        val stamp = matcher.group(1)
        val clock = matcher.group(2) ?: "00:00"
        return try {
            LocalDateTime.parse("${stamp}T$clock")
        } catch (error: Exception) {
            null
        }
    }

    private fun parseNaturalDate(value: CellValue?): LocalDate? = when (value) {
        is CellValue.DateTime -> value.value.toLocalDate()
        is CellValue.Date -> value.value
        null -> null
        else -> {
            if (!isTruthy(value)) null
            else DATE.matcher(cellText(value)).let { matcher ->
                if (matcher.find()) {
                    LocalDate.of(matcher.group(1).toInt(), matcher.group(2).toInt(), matcher.group(3).toInt())
                } else {
                    null
                }
            }
        }
    }

    private fun parseTime(value: CellValue?): LocalTime? = when (value) {
        is CellValue.DateTime -> value.value.toLocalTime()
        is CellValue.Time -> value.value
        null -> null
        else -> {
            if (!isTruthy(value)) null
            else TIME.matcher(cellText(value).trim()).let { matcher ->
                if (matcher.matches()) {
                    LocalTime.of(matcher.group(1).toInt(), matcher.group(2).toInt(),
                        matcher.group(3)?.takeIf { it.isNotEmpty() }?.toInt() ?: 0)
                } else {
                    null
                }
            }
        }
    }

    /**
     * 解析假勤文字中的区间，并用所在行日期补全年份。
     *
     * Returns:
     *     开始时间、结束时间以及无法确定区间时的提示。
     */
    private fun parseLeaveInterval(description: String, rowDate: LocalDate): Triple<LocalDateTime?, LocalDateTime?, String> {
        val matches = findMatches(LEAVE_DATETIME, description)
        if (matches.isEmpty()) return Triple(null, null, "")
        if (matches.size != 2) return Triple(null, null, "申请起止时间不完整，无法确定每日分摊")
        val first = matches[0]
        val last = matches[1]
        val explicitYear = first.groupValues[1].takeIf { it.isNotEmpty() }?.toInt()
        val years = if (explicitYear != null) listOf(explicitYear) else (rowDate.year - 1..rowDate.year + 1).toList()
        val candidates = mutableListOf<Triple<Boolean, Long, Pair<LocalDateTime, LocalDateTime>>>()
        for (startYear in years) {
            val start = try {
                LocalDateTime.of(startYear, first.groupValues[2].toInt(), first.groupValues[3].toInt(),
                    first.groupValues[4].toInt(), first.groupValues[5].toInt())
            } catch (error: Exception) {
                continue
            }
            val endYear = last.groupValues[1].takeIf { it.isNotEmpty() }?.toInt()
                ?: startYear + if (isMonthDayBefore(last, start)) 1 else 0
            val end = try {
                LocalDateTime.of(endYear, last.groupValues[2].toInt(), last.groupValues[3].toInt(),
                    last.groupValues[4].toInt(), last.groupValues[5].toInt())
            } catch (error: Exception) {
                continue
            }
            if (!end.isAfter(start) || ChronoUnit.DAYS.between(start, end) > 366) continue
            val distance = minOf(
                abs(ChronoUnit.DAYS.between(rowDate, start.toLocalDate())),
                abs(ChronoUnit.DAYS.between(rowDate, end.toLocalDate())),
            )
            val outside = rowDate.isBefore(start.toLocalDate()) || rowDate.isAfter(end.toLocalDate())
            candidates += Triple(outside, distance, start to end)
        }
        if (candidates.isEmpty()) return Triple(null, null, "申请起止时间无效，无法确定每日分摊")
        val best = candidates.minWith(
            compareBy<Triple<Boolean, Long, Pair<LocalDateTime, LocalDateTime>>> { it.first }
                .thenBy { it.second }.thenBy { it.third.first }.thenBy { it.third.second })
        val (start, end) = best.third
        if (rowDate.isBefore(start.toLocalDate()) || rowDate.isAfter(end.toLocalDate())) {
            return Triple(start, end, "申请起止日期与源行日期不一致，请核对申请年份及来源")
        }
        return Triple(start, end, "")
    }

    private fun isMonthDayBefore(last: RegexMatch, start: LocalDateTime): Boolean {
        val month = last.groupValues[2].toInt()
        val day = last.groupValues[3].toInt()
        return month < start.monthValue || (month == start.monthValue && day < start.dayOfMonth)
    }

    /** 截取单项申请，避免后一个假种或补卡文字混入时间解析。 */
    private fun leaveItemSegment(description: String, start: Int): String {
        val fragment = description.substring(start)
        val boundary = LEAVE_ITEM_BOUNDARY.matcher(fragment)
        return if (boundary.find(1)) fragment.substring(0, boundary.start()) else fragment
    }

    /** 按原始申请文本收集非调休假种，并在概况和明细间去重。 */
    private fun collectGeneralLeave(
        records: LinkedHashMap<Triple<LocalDate, String, Int>, GeneralLeaveRecord>,
        workDate: LocalDate?, value: CellValue?, sourceSheet: String, sourceRow: Int,
    ) {
        if (workDate == null) return
        val description = cellText(value).trim()
        if (description.isEmpty() || description == "--") return
        val matches = findMatches(GENERAL_LEAVE, description)
        matches.forEachIndexed { index, match ->
            val quantity = BigDecimal(match.groupValues[2]).toDouble()
            if (quantity <= 0) return@forEachIndexed
            val segment = leaveItemSegment(description, match.range.first)
            val (start, end, rawWarning) = parseLeaveInterval(segment, workDate)
            val daySegment = when {
                segment.contains("上午") -> "上午"
                segment.contains("下午") -> "下午"
                else -> "全天"
            }
            val warning = if (daySegment != "全天" && start == null) "" else rawWarning
            records.putIfAbsent(
                Triple(workDate, description, index),
                GeneralLeaveRecord(workDate, match.groupValues[1], quantity, match.groupValues[3], description,
                    sourceSheet, sourceRow, start, end, daySegment, warning, index))
        }
    }

    /** 收集每项调休申请，按同一天和申请原文去重，保留源行追溯信息。 */
    private fun collectCompensatoryLeave(
        records: LinkedHashMap<Triple<LocalDate, String, Int>, CompensatoryLeaveRecord>,
        workDate: LocalDate?, value: CellValue?, sourceSheet: String, sourceRow: Int,
    ) {
        if (workDate == null) return
        val description = cellText(value).trim()
        val matches = findMatches(COMPENSATORY_LEAVE, description)
        matches.forEachIndexed { index, match ->
            val segmentEnd = if (index + 1 < matches.size) matches[index + 1].range.first else description.length
            var segment = description.substring(match.range.first, segmentEnd)
            val boundary = LEAVE_ITEM_BOUNDARY.matcher(segment)
            if (boundary.find(match.range.last + 1 - match.range.first)) {
                segment = segment.substring(0, boundary.start())
            }
            val minutes = BigDecimal(match.groupValues[1]).multiply(BigDecimal(60))
                .setScale(0, RoundingMode.HALF_UP).toInt()
            if (minutes <= 0) return@forEachIndexed
            val (start, end, warning) = parseLeaveInterval(segment, workDate)
            records.putIfAbsent(
                Triple(workDate, description, index),
                CompensatoryLeaveRecord(workDate, minutes, description, sourceSheet, sourceRow, start, end, warning, index))
        }
    }
}
