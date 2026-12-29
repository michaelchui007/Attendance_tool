package com.attendance.core.engine

import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.engine.model.CalculationStatus
import com.attendance.core.engine.model.CompensatoryLeaveRecord
import com.attendance.core.engine.model.DayOverride
import com.attendance.core.engine.model.DayType
import com.attendance.core.engine.model.GeneralLeaveRecord
import com.attendance.core.engine.model.PunchRecord
import com.attendance.core.engine.model.PunchType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/** 单项待处理原因，原始异常事实与待办分开记录。 */
data class AttentionReason(val code: String, val message: String, val action: String)

/** 单日计算结果，字段与 Python 引擎一一对应。 */
class DailyAttendanceResult(
    val workDate: LocalDate,
    val dayType: DayType,
    val status: CalculationStatus,
    val requiredStandardMinutes: Int,
    var actualRegularMinutes: Int?,
    var actualEffectiveMinutes: Int?,
    var extraMinutes: Int?,
    var compensatoryLeaveMinutes: Int?,
    var netExtraMinutes: Int?,
    val firstCheckIn: LocalDateTime?,
    val lastCheckOut: LocalDateTime?,
    val records: List<PunchRecord>,
    val messages: MutableList<String>,
    var leaveRequestedMinutes: Int?,
    val leaveRecords: List<CompensatoryLeaveRecord>,
    val originalFirstCheckIn: LocalDateTime?,
    val originalLastCheckOut: LocalDateTime?,
    var isEdited: Boolean,
    var requiresReview: Boolean,
    val covered: Boolean,
    val sourceIds: List<String>,
    val schedule: Schedule,
    val scheduleSource: String,
    val generalLeaveRecords: List<GeneralLeaveRecord>,
    var generalLeaveRequestedMinutes: Int,
    val generalLeaveRequestedByType: Map<String, Int>,
) {
    var rawDurationMinutes: Int? = null
    var lunchDeductionMinutes: Int = 0
    var autoCompensatoryLeaveMinutes: Int? = 0
    var isLeaveEdited: Boolean = false
    var leaveReason: String = ""
    var attentionReasons: List<AttentionReason> = emptyList()
    var needsAttention: Boolean = false
    var resolutionStatus: String = "normal"
    var shortfallMinutes: Int = 0
    var sickLeaveMinutes: Int = 0
    var personalLeaveMinutes: Int = 0
    var annualLeaveMinutes: Int = 0
    var annualNonOffsetMinutes: Int = 0
    var annualCoveredMinutes: Int = 0
    var otherLeaveMinutes: Int = 0
    var mealAllowance: Int = 0
    var generalLeaveDeductedByType: Map<String, Int> = emptyMap()
    var sickCompensatoryMinutes: Int = 0
    var sickRegularMinutes: Int = 0
    var personalCompensatoryMinutes: Int = 0
    var personalRegularMinutes: Int = 0
    var autoNetExtraMinutes: Int? = null
    var balanceAdjustmentMinutes: Int? = null
    var balanceAdjustmentReason: String = ""
    var isBalanceEdited: Boolean = false
}

/** 校验后的单日修订。 */
private class DayChange(
    val times: Pair<LocalDateTime?, LocalDateTime?>? = null,
    val compensatoryLeaveMinutes: Int? = null,
    val leaveReason: String = "",
    val balanceAdjustmentMinutes: Int? = null,
    val balanceAdjustmentReason: String = "",
    val schedule: com.attendance.core.engine.model.ScheduleInput? = null,
)

private const val STANDARD_MINUTES = 8 * 60
private val WORKDAY_BOUNDARY: LocalTime = LocalTime.of(4, 0)

/** 按凌晨 04:00 划分考勤日。 */
internal fun resolveWorkDate(timestamp: LocalDateTime): LocalDate =
    if (timestamp.toLocalTime().isBefore(WORKDAY_BOUNDARY)) timestamp.toLocalDate().minusDays(1) else timestamp.toLocalDate()

private fun dateRange(start: LocalDate, end: LocalDate): Sequence<LocalDate> =
    generateSequence(start) { current -> if (current.isBefore(end)) current.plusDays(1) else null }

private fun minutesBetween(start: LocalDateTime, end: LocalDateTime): Int =
    maxOf(0, ChronoUnit.MINUTES.between(start, end).toInt())

/** 返回请假可计入的正常工作区间，显式无午休时保留完整区间。 */
private fun scheduleIntervals(workDate: LocalDate, schedule: Schedule): List<Pair<LocalDateTime, LocalDateTime>> {
    val start = workDate.atTime(LocalTime.parse(schedule.workdayStart))
    val end = workDate.atTime(LocalTime.parse(schedule.workdayEnd))
    val lunchStart = schedule.lunchStart
    val lunchEnd = schedule.lunchEnd
    if (lunchStart == null || lunchEnd == null) return listOf(start to end)
    return listOf(start to workDate.atTime(LocalTime.parse(lunchStart)), workDate.atTime(LocalTime.parse(lunchEnd)) to end)
}

/** 合并重复和重叠申请区间，防止同一时段被多次扣减。 */
private fun mergeMinutes(intervals: List<Pair<LocalDateTime, LocalDateTime>>): Int {
    val merged = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
    for ((start, end) in intervals.sortedBy { it.first }) {
        val last = merged.lastOrNull()
        if (last != null && !start.isAfter(last.second)) {
            merged[merged.lastIndex] = last.first to maxOf(end, last.second)
        } else {
            merged += start to end
        }
    }
    return merged.sumOf { minutesBetween(it.first, it.second) }
}

/**
 * 从原申请区间分配当日调休量，无法确定的申请保持未知。
 *
 * Returns:
 *     当日申请分钟数（未知为 null）、去重的原始依据、调整或异常说明。
 */
private fun leaveForDay(
    source: AttendanceSource, workDate: LocalDate, isWorkday: Boolean, schedule: Schedule,
): Triple<Int?, List<CompensatoryLeaveRecord>, MutableList<String>> {
    val intervals = mutableListOf<Pair<LocalDateTime, LocalDateTime>>()
    val originals = mutableListOf<CompensatoryLeaveRecord>()
    val seen = mutableSetOf<Any>()
    var simpleMinutes = 0
    var unknown = false
    val notes = mutableListOf<String>()
    val chosen = source.sourceChoices[workDate.toString()]
    for (record in source.compensatoryLeaveRecords) {
        val hasInterval = record.startAt != null && record.endAt != null
        var applies = if (hasInterval) {
            !workDate.isBefore(record.startAt!!.toLocalDate()) && !workDate.isAfter(record.endAt!!.toLocalDate())
        } else {
            record.workDate == workDate
        }
        if (record.parseWarning.isNotEmpty() && record.workDate == workDate) applies = true
        if (!applies) continue
        if (chosen != null && record.sources.isNotEmpty() && record.sources.none { it.sourceId == chosen }) continue
        val key: Any = if (hasInterval) {
            listOf(record.startAt, record.endAt)
        } else {
            listOf(record.workDate, record.description, record.itemIndex)
        }
        if (!seen.add(key)) continue
        originals += record
        if (!isWorkday) continue
        if (record.parseWarning.isNotEmpty()) {
            unknown = true
            notes += record.parseWarning
            continue
        }
        if (hasInterval) {
            for ((windowStart, windowEnd) in scheduleIntervals(workDate, schedule)) {
                val start = maxOf(record.startAt!!, windowStart)
                val end = minOf(record.endAt!!, windowEnd)
                if (start.isBefore(end)) intervals += start to end
            }
        } else {
            val repeatedDates = source.compensatoryLeaveRecords
                .filter { it.description == record.description && it.itemIndex == record.itemIndex }
                .map { it.workDate }.toSet()
            if (record.minutes > STANDARD_MINUTES || repeatedDates.size > 1) {
                unknown = true
                notes += record.parseWarning.ifEmpty { "申请缺少可核验的起止区间，不能确定每日调休量" }
            } else {
                simpleMinutes += record.minutes
                notes += "申请未提供起止区间，暂按源表明确单日时长处理，请核对原记录"
            }
        }
    }
    if (!isWorkday) return Triple(0, originals, if (originals.isEmpty()) mutableListOf() else mutableListOf("休息日不计调休扣减"))
    if (unknown || (simpleMinutes != 0 && intervals.isNotEmpty()) || simpleMinutes > STANDARD_MINUTES) {
        notes += "每日调休分摊待核对，净剩加班暂不计算"
        return Triple(null, originals, notes)
    }
    return Triple(mergeMinutes(intervals) + simpleMinutes, originals, notes)
}

/**
 * 将非调休申请按工作日分摊，并保留每种假的原始申请量。
 * 小时制跨天申请按覆盖的工作日平均分配；天制申请先按当日标准工时折算。
 */
private fun generalLeaveForDay(
    source: AttendanceSource, workDate: LocalDate, standard: Int, calendar: HolidayCalendar,
): Triple<List<GeneralLeaveRecord>, Map<String, Int>, List<String>> {
    val applications = linkedMapOf<Triple<String, String, Int>, GeneralLeaveRecord>()
    val chosen = source.sourceChoices[workDate.toString()]
    for (record in source.leaveRecords) {
        val hasInterval = record.startAt != null && record.endAt != null
        val applies = if (hasInterval) {
            !workDate.isBefore(record.startAt!!.toLocalDate()) && !workDate.isAfter(record.endAt!!.toLocalDate())
        } else {
            record.workDate == workDate
        }
        if (!applies) continue
        if (chosen != null && record.sources.isNotEmpty() && record.sources.none { it.sourceId == chosen }) continue
        applications.putIfAbsent(Triple(record.leaveType, record.description, record.itemIndex), record)
    }
    val requested = linkedMapOf<String, Int>()
    val records = mutableListOf<GeneralLeaveRecord>()
    val notes = mutableListOf<String>()
    for (record in applications.values) {
        records += record
        if (record.parseWarning.isNotEmpty()) {
            notes += record.parseWarning
            continue
        }
        val applicationDates = if (record.startAt != null && record.endAt != null) {
            val first = maxOf(source.startDate, record.startAt.toLocalDate())
            val last = minOf(source.endDate, record.endAt.toLocalDate())
            if (!first.isAfter(last)) dateRange(first, last).toList() else emptyList()
        } else {
            listOf(record.workDate)
        }
        val workdays = applicationDates.filter { calendar.classifyDay(it).isWorkday }
        if (workdays.isEmpty() || workDate !in workdays) continue
        val total = (record.quantity * (if (record.unit == "小时") 60 else standard)).toInt()
        val share = total / workdays.size
        val remainder = total % workdays.size
        val allocated = share + if (workdays.indexOf(workDate) < remainder) 1 else 0
        requested[record.leaveType] = (requested[record.leaveType] ?: 0) + allocated
    }
    return Triple(records, requested, notes)
}

/** 独立校验每日修订，错误文案与 Python 引擎一致。 */
private fun parseOverrides(source: AttendanceSource, overrides: List<DayOverride>): Map<LocalDate, DayChange> {
    val result = mutableMapOf<LocalDate, DayChange>()
    for (item in overrides) {
        val inPeriod = !item.workDate.isBefore(source.startDate) && !item.workDate.isAfter(source.endDate)
        require(inPeriod && !result.containsKey(item.workDate)) { "修订日期超出统计期间或重复" }
        val coveredDates = source.coveredDates
        require(coveredDates == null || item.workDate in coveredDates) { "${item.workDate} 尚未导入报表，不能应用修订" }
        var times: Pair<LocalDateTime?, LocalDateTime?>? = null
        if (!item.resetTimes && item.hasTimes) {
            for (stamp in listOf(item.firstCheckIn, item.lastCheckOut)) {
                if (stamp != null) {
                    require(stamp.second == 0 && resolveWorkDate(stamp) == item.workDate) {
                        "修订时间须精确到分钟，且属于当天04:00至次日04:00前"
                    }
                }
            }
            val first = item.firstCheckIn
            val last = item.lastCheckOut
            if (first != null && last != null) require(last.isAfter(first)) { "下班时间必须晚于上班时间" }
            times = first to last
        }
        var leaveReason = ""
        val manual = item.compensatoryLeaveMinutes
        if (manual != null) {
            Schedules.minuteValue(manual, "手动调休扣减", allowZero = true)
            leaveReason = item.leaveReason?.trim()?.ifEmpty { "手动调整" } ?: "手动调整"
        }
        var balanceReason = ""
        val balance = item.balanceAdjustmentMinutes
        if (balance != null) {
            require(balance in -1440..1440) { "最终净额调整须为 -24～24 小时内的整数分钟" }
            balanceReason = (item.balanceAdjustmentReason ?: item.leaveReason)?.trim()?.ifEmpty { "手动调整" } ?: "手动调整"
            leaveReason = balanceReason
        }
        result[item.workDate] = DayChange(times, manual, leaveReason, balance, balanceReason, item.schedule)
    }
    return result
}

/** 将仍需用户处理的任务与原始异常事实分开记录。 */
private fun setAttentionState(day: DailyAttendanceResult) {
    if (!day.covered) {
        day.resolutionStatus = "notImported"
        day.attentionReasons = emptyList()
        day.needsAttention = false
        return
    }
    val reasons = mutableListOf<AttentionReason>()
    if (day.status == CalculationStatus.SOURCE_CONFLICT) {
        reasons += AttentionReason("sourceConflict", "多个报表对当天的打卡或调休申请记录不一致",
            "选择当天采用的来源报表，然后重新统计")
    } else {
        val hasRecords = day.requiredStandardMinutes > 0 || day.records.isNotEmpty() ||
            day.firstCheckIn != null || day.lastCheckOut != null
        if (day.status == CalculationStatus.INVALID_TIME_RANGE) {
            reasons += AttentionReason("invalidTimeRange", "下班时间不晚于上班时间，实际工时无法计算",
                "查看原始打卡，并修正上下班日期和时间")
        } else if (!day.isLeaveEdited && day.status != CalculationStatus.SUCCESS &&
            day.otherLeaveMinutes < day.requiredStandardMinutes && hasRecords
        ) {
            val (code, message) = when (day.status) {
                CalculationStatus.MISSING_CHECK_IN -> "missingCheckIn" to "缺少上班打卡，实际工时无法计算"
                CalculationStatus.MISSING_CHECK_OUT -> "missingCheckOut" to "缺少下班打卡，实际工时无法计算"
                else -> "missingBoth" to "缺少上下班打卡，实际工时无法计算"
            }
            reasons += AttentionReason(code, message, "补齐打卡时间；如为公司安排调休，可手动指定当天扣减")
        }
        if (day.requiresReview && !(day.isLeaveEdited || day.isBalanceEdited)) {
            val requested = day.leaveRequestedMinutes
            val (code, message) = when {
                requested == null -> "unknownLeave" to "调休申请的每日时长无法确定，扣减与净额尚未计算"
                requested != 0 && day.actualEffectiveMinutes != null &&
                    day.actualEffectiveMinutes!! >= day.requiredStandardMinutes && day.requiredStandardMinutes > 0 ->
                    "workLeaveConflict" to "已达到标准工时，但当天仍有调休申请"
                else -> "reviewLeave" to "调休申请缺少完整区间或存在来源提示，需要核对扣减"
            }
            reasons += AttentionReason(code, message, "查看原始申请与计算说明，确认后手动指定扣减或修正来源")
        }
    }
    day.attentionReasons = reasons
    day.needsAttention = reasons.isNotEmpty()
    val originalInvalid = day.originalFirstCheckIn == null || day.originalLastCheckOut == null ||
        !day.originalLastCheckOut!!.isAfter(day.originalFirstCheckIn)
    day.resolutionStatus = when {
        reasons.isNotEmpty() -> "pending"
        day.isLeaveEdited || day.isBalanceEdited ||
            (day.isEdited && originalInvalid && day.status == CalculationStatus.SUCCESS) -> "resolved"
        else -> "normal"
    }
}

/**
 * 按有效来源、独立标准及当日规则计算，不修改原始资料。
 *
 * Args:
 *     source: 已解析或合并的源记录。
 *     calendar: 离线工作日历。
 *     settings: 已校验的系统配置。
 *     overrides: 每日打卡、手动扣减或作息覆盖。
 *
 * Returns:
 *     含日结果、自动值、修订审计和来源的完整报告。
 */
fun calculateAttendance(
    source: AttendanceSource,
    calendar: HolidayCalendar,
    settings: NormalizedSettings,
    overrides: List<DayOverride> = emptyList(),
): AttendanceReport {
    val changes = parseOverrides(source, overrides)
    val grouped = mutableMapOf<LocalDate, MutableList<PunchRecord>>()
    for (record in source.records) {
        if (record.workDate.isBefore(source.startDate) || record.workDate.isAfter(source.endDate)) continue
        val chosen = source.sourceChoices[record.workDate.toString()]
        if (chosen == null || record.sources.isEmpty() || record.sources.any { it.sourceId == chosen }) {
            grouped.getOrPut(record.workDate) { mutableListOf() } += record
        }
    }
    val unresolved = source.conflicts.filter { !it.resolved }.map { it.workDate }.toSet()
    val results = mutableListOf<DailyAttendanceResult>()
    val standard = settings.standardMinutes

    for (workDate in dateRange(source.startDate, source.endDate)) {
        val change = changes[workDate]
        val (schedule, scheduleSource) = Schedules.scheduleForDay(settings, workDate, change?.schedule)
        val records = (grouped[workDate] ?: mutableListOf()).sortedBy { it.timestamp }
        val dayType = calendar.classifyDay(workDate)
        val covered = source.coveredDates?.contains(workDate) ?: true
        val (requested, leaveRecords, messages) = leaveForDay(source, workDate, dayType.isWorkday, schedule)
        val (generalRecords, generalRequested, generalNotes) = generalLeaveForDay(source, workDate, standard, calendar)
        messages += generalNotes
        val originalStart = records.filter { it.punchType == PunchType.CHECK_IN }.minOfOrNull { it.timestamp }
        val originalEnd = records.filter { it.punchType == PunchType.CHECK_OUT }.maxOfOrNull { it.timestamp }
        val first = change?.times?.first ?: originalStart
        val last = change?.times?.second ?: originalEnd
        var status = CalculationStatus.SUCCESS
        if (first == null && last == null) {
            status = CalculationStatus.MISSING_BOTH
        } else if (first == null) {
            status = CalculationStatus.MISSING_CHECK_IN
        } else if (last == null) {
            status = CalculationStatus.MISSING_CHECK_OUT
        } else if (!last.isAfter(first)) {
            status = CalculationStatus.INVALID_TIME_RANGE
        }
        if (!covered) {
            status = CalculationStatus.NOT_IMPORTED
        } else if (workDate in unresolved) {
            status = CalculationStatus.SOURCE_CONFLICT
        }
        val selectedSource = source.sourceChoices[workDate.toString()]
        val recordSourceIds = (records.flatMap { it.sources } + leaveRecords.flatMap { it.sources })
            .filter { selectedSource == null || it.sourceId == selectedSource }.map { it.sourceId }
        val fileIds = source.files.filter {
            it.duplicateOf == null && !workDate.isBefore(it.startDate) && !workDate.isAfter(it.endDate) &&
                (selectedSource == null || it.id == selectedSource)
        }.map { it.id }
        val day = DailyAttendanceResult(
            workDate = workDate,
            dayType = dayType,
            status = status,
            requiredStandardMinutes = if (covered && dayType.isWorkday) standard else 0,
            actualRegularMinutes = null,
            actualEffectiveMinutes = null,
            extraMinutes = null,
            compensatoryLeaveMinutes = requested,
            netExtraMinutes = requested?.let { -it },
            firstCheckIn = first,
            lastCheckOut = last,
            records = records,
            messages = messages,
            leaveRequestedMinutes = requested,
            leaveRecords = leaveRecords,
            originalFirstCheckIn = originalStart,
            originalLastCheckOut = originalEnd,
            isEdited = first != originalStart || last != originalEnd,
            requiresReview = requested == null || generalNotes.isNotEmpty() ||
                leaveRecords.any { it.parseWarning.isNotEmpty() || it.startAt == null },
            covered = covered,
            sourceIds = (recordSourceIds + fileIds).distinct().sorted(),
            schedule = schedule,
            scheduleSource = scheduleSource,
            generalLeaveRecords = generalRecords,
            generalLeaveRequestedMinutes = generalRequested.values.sum(),
            generalLeaveRequestedByType = generalRequested,
        )
        if (!covered || status == CalculationStatus.SOURCE_CONFLICT) {
            day.leaveRequestedMinutes = null
            day.compensatoryLeaveMinutes = null
            day.netExtraMinutes = null
            day.autoCompensatoryLeaveMinutes = null
            day.requiresReview = covered
            day.messages.clear()
            day.messages += if (!covered) "日期尚未导入，不计入已覆盖期间汇总" else "来源记录冲突，请先选择当天采用的报表版本"
            setAttentionState(day)
            results += day
            continue
        }
        if (day.isEdited) messages += "已使用手动修订的上下班时间，原始打卡记录保留"
        if (status == CalculationStatus.SUCCESS) {
            val raw = minutesBetween(first!!, last!!)
            if (dayType.isWorkday && schedule.lunchStart != null && schedule.lunchEnd != null) {
                val left = workDate.atTime(LocalTime.parse(schedule.lunchStart))
                val right = workDate.atTime(LocalTime.parse(schedule.lunchEnd))
                day.lunchDeductionMinutes = minutesBetween(maxOf(first, left), minOf(last, right))
            }
            val effective = maxOf(0, raw - day.lunchDeductionMinutes)
            day.rawDurationMinutes = raw
            day.actualEffectiveMinutes = effective
            day.actualRegularMinutes = if (dayType.isWorkday) minOf(effective, standard) else 0
            day.extraMinutes = if (dayType.isWorkday) maxOf(0, effective - standard) else effective
            if (requested != null) {
                val gap = if (dayType.isWorkday) maxOf(standard - effective, 0) else 0
                day.compensatoryLeaveMinutes = minOf(requested, gap)
                // 总工时制度：调休只覆盖自身扣减的缺口，未覆盖的余量计为工时不足。
                day.shortfallMinutes = maxOf(gap - day.compensatoryLeaveMinutes!!, 0)
                day.netExtraMinutes = day.extraMinutes!! - day.compensatoryLeaveMinutes!! - day.shortfallMinutes
                if (requested != 0) {
                    messages += "当日申请 $requested 分钟，自动扣减 ${day.compensatoryLeaveMinutes} 分钟（不超过剩余标准工时）"
                }
                if (requested != 0 && effective >= standard) {
                    day.requiresReview = true
                    messages += "已满标准工时但仍有调休申请，请核对打卡与申请是否冲突"
                }
            }
        } else {
            messages += "${status.label}，实际工时及加班未计算"
            if (requested != null && requested != 0) {
                messages += "按已确定的当日调休扣减 $requested 分钟；缺卡无法核验剩余标准工时"
            }
        }
        day.autoCompensatoryLeaveMinutes = day.compensatoryLeaveMinutes
        val manual = change?.compensatoryLeaveMinutes
        if (status == CalculationStatus.SUCCESS && dayType.isWorkday && requested == 0 &&
            leaveRecords.isEmpty() && manual == null
        ) {
            // 完整出勤且没有调休依据时单列不足；病假、事假在下方按缺口扣减，未覆盖部分继续保留。
            day.shortfallMinutes = maxOf(standard - day.actualEffectiveMinutes!!, 0)
            day.netExtraMinutes = day.extraMinutes!! - day.shortfallMinutes
            val hasLeave = (generalRequested["病假"] ?: 0) != 0 || (generalRequested["事假"] ?: 0) != 0
            if (day.shortfallMinutes != 0 && !hasLeave) {
                messages += "实际工时不足标准 ${day.shortfallMinutes} 分钟，计入工时不足扣减（非调休）"
            }
        }
        if (manual != null) {
            day.compensatoryLeaveMinutes = manual
            day.shortfallMinutes = 0
            day.netExtraMinutes = (day.extraMinutes ?: 0) - manual
            day.isLeaveEdited = true
            day.isEdited = true
            day.leaveReason = change.leaveReason
            messages += "手动指定扣减 $manual 分钟，替代自动值；原因：${day.leaveReason}"
            messages += "当天扣减已手动处理，缺卡和原始申请提示保留用于追溯"
        }
        // 病假、事假只承担实际不足部分；年假等其他假种单独扣减，不冒充实调休。
        val generalDeducted = linkedMapOf<String, Int>()
        if (dayType.isWorkday) {
            val actual = day.actualEffectiveMinutes ?: 0
            val positiveComp = maxOf(day.compensatoryLeaveMinutes ?: 0, 0)
            var remaining = maxOf(standard - actual - positiveComp, 0)
            // 病假与事假共用同一段当日缺口，按顺序扣减，避免同一段缺口被扣两次。
            for (leaveType in listOf("病假", "事假")) {
                val requestedAmount = generalRequested[leaveType] ?: 0
                if (requestedAmount == 0) continue
                // 全天缺卡是否已被解释，要连同当天已经扣减的其它假种一起判断。
                val alreadyExplained = generalDeducted.values.sum()
                val fullDayExplained = status == CalculationStatus.MISSING_BOTH &&
                    requestedAmount + alreadyExplained >= standard
                if (status == CalculationStatus.SUCCESS || fullDayExplained) {
                    val deducted = minOf(requestedAmount, remaining)
                    generalDeducted[leaveType] = deducted
                    remaining -= deducted
                    if (day.shortfallMinutes != 0) {
                        // 假勤覆盖的缺口不再计为工时不足，未被覆盖的余量继续保留。
                        day.netExtraMinutes = (day.netExtraMinutes ?: 0) + deducted
                        day.shortfallMinutes = maxOf(day.shortfallMinutes - deducted, 0)
                    }
                } else {
                    day.netExtraMinutes = null
                    day.requiresReview = true
                    messages += "${leaveType}不足以解释全天缺卡，无法确认实际工时与${leaveType}实扣"
                }
            }
            val annualRequested = generalRequested["年假"] ?: 0
            if (annualRequested != 0) {
                generalDeducted["年假"] = annualRequested
                // 全天年假且无需打卡时，年假覆盖标准工时，当天净额回正到 0。
                val noAttendance = day.actualEffectiveMinutes == null || day.actualEffectiveMinutes == 0
                if (status == CalculationStatus.MISSING_BOTH && standard > 0 && annualRequested >= standard && noAttendance) {
                    day.annualCoveredMinutes = standard
                    messages += "全天年假 $annualRequested 分钟覆盖标准工时且无需打卡，当天净额按 0 计"
                }
            }
            val coveredByLeave = (day.compensatoryLeaveMinutes ?: 0) != 0 ||
                (generalDeducted["病假"] ?: 0) != 0 || (generalDeducted["事假"] ?: 0) != 0
            if (day.shortfallMinutes != 0 && coveredByLeave) {
                messages += "假勤覆盖后仍有 ${day.shortfallMinutes} 分钟工时缺口，计入工时不足扣减"
            }
            for ((leaveType, amount) in generalDeducted) {
                if (amount != 0) {
                    messages += "${leaveType}当日申请 ${generalRequested[leaveType]} 分钟，实际扣减 $amount 分钟"
                }
            }
        }
        day.generalLeaveDeductedByType = generalDeducted
        day.sickLeaveMinutes = generalDeducted["病假"] ?: 0
        day.personalLeaveMinutes = generalDeducted["事假"] ?: 0
        day.annualLeaveMinutes = generalDeducted["年假"] ?: 0
        day.otherLeaveMinutes = generalDeducted.values.sum()
        day.annualNonOffsetMinutes = if (day.annualLeaveMinutes != 0) (day.actualEffectiveMinutes ?: 0) else 0
        if (day.netExtraMinutes != null) {
            day.netExtraMinutes = day.netExtraMinutes!! - day.otherLeaveMinutes - day.annualNonOffsetMinutes +
                day.annualCoveredMinutes
        }
        if (day.annualNonOffsetMinutes != 0) {
            messages += "年假日实际出勤 ${day.annualNonOffsetMinutes} 分钟不计抵扣，按最终需求口径另计净额"
        }
        day.autoNetExtraMinutes = day.netExtraMinutes
        val balance = change?.balanceAdjustmentMinutes
        if (balance != null) {
            day.balanceAdjustmentMinutes = balance
            day.balanceAdjustmentReason = change.balanceAdjustmentReason
            day.leaveReason = day.balanceAdjustmentReason
            day.isBalanceEdited = true
            day.isEdited = true
            day.netExtraMinutes = balance
            messages += "人工将当天最终净额指定为 $balance 分钟；原因：${day.balanceAdjustmentReason}"
        }
        // 工作日看最终净额；休息日必须按真实工时，人工净额不能伪造出勤。
        val mealBasis = if (dayType.isWorkday) day.netExtraMinutes else day.actualEffectiveMinutes
        if (day.covered && mealBasis != null) {
            val threshold = if (dayType.isWorkday) 120 else 600
            day.mealAllowance = if (mealBasis > threshold) 25 else 0
        }
        if (change?.schedule != null) day.isEdited = true
        if (schedule.netScheduleMinutes != standard) {
            messages += "作息净时长 ${schedule.netScheduleMinutes} 分钟，独立标准工时 $standard 分钟"
        }
        if (day.lunchDeductionMinutes != 0) messages += "扣除午休 ${day.lunchDeductionMinutes} 分钟"
        if (messages.isEmpty()) messages += "按实际打卡计算，不加计地点福利"
        setAttentionState(day)
        results += day
    }

    // 第二遍只拆分病假、事假实扣来源，不再改变每日或月度净额。
    val byMonth = results.filter { it.covered }.groupBy { it.workDate.toString().substring(0, 7) }
    for (days in byMonth.values) {
        if (days.any { it.autoNetExtraMinutes == null }) continue
        val baseValues = days.map { (it.autoNetExtraMinutes ?: 0) + it.sickLeaveMinutes + it.personalLeaveMinutes }
        var available = maxOf(baseValues.sum(), 0)
        for (day in days.sortedBy { it.workDate }) {
            day.sickCompensatoryMinutes = minOf(day.sickLeaveMinutes, available)
            day.sickRegularMinutes = day.sickLeaveMinutes - day.sickCompensatoryMinutes
            available -= day.sickCompensatoryMinutes
        }
        // 事假与病假共用月度加班余额，病假先占，事假使用剩余额度。
        for (day in days.sortedBy { it.workDate }) {
            day.personalCompensatoryMinutes = minOf(day.personalLeaveMinutes, available)
            day.personalRegularMinutes = day.personalLeaveMinutes - day.personalCompensatoryMinutes
            available -= day.personalCompensatoryMinutes
        }
    }
    return AttendanceReport(source, results, settings, calendar)
}
