package com.attendance.core.engine

import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.engine.model.CalculationStatus
import com.attendance.core.model.DayResult
import com.attendance.core.model.Employee
import com.attendance.core.model.EngineResult
import com.attendance.core.model.LeaveTypeSummary
import com.attendance.core.model.Period
import com.attendance.core.model.Summary as ModelSummary
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/** 期间汇总，未知值保持 null，不以 0 代替。 */
data class ReportSummary(
    val requiredStandardMinutes: Int,
    val actualEffectiveMinutes: Int,
    val extraMinutes: Int,
    val compensatoryLeaveMinutes: Int?,
    val netExtraMinutes: Int?,
    val normalDayCount: Int,
    val shortfallMinutes: Int,
    val abnormalDayCount: Int,
    val attentionDayCount: Int,
    val resolvedDayCount: Int,
    val leaveRequestedMinutes: Int?,
    val sickLeaveMinutes: Int,
    val sickCompensatoryMinutes: Int,
    val sickRegularMinutes: Int,
    val personalLeaveMinutes: Int,
    val personalCompensatoryMinutes: Int,
    val personalRegularMinutes: Int,
    val annualLeaveMinutes: Int,
    val annualNonOffsetMinutes: Int,
    val annualCoveredMinutes: Int,
    val otherLeaveMinutes: Int,
    val generalLeaveRequestedMinutes: Int,
    val leaveTypeSummaries: List<LeaveTypeSummary>,
    val mealAllowance: Int,
    val mealDayCount: Int,
    val requiresReview: Boolean,
    val isPartial: Boolean,
)

/** 月度小计，区间不完整时单独标记。 */
data class MonthlySummary(
    val month: String,
    val summary: ReportSummary,
    val hasCoverageGaps: Boolean,
    val isPartial: Boolean,
)

/** 完整报告，提供期间汇总、月度小计与界面层结果。 */
class AttendanceReport(
    val source: AttendanceSource,
    val days: List<DailyAttendanceResult>,
    val rules: NormalizedSettings,
    val calendar: HolidayCalendar,
) {
    private val coveredDays get() = days.filter { it.covered }

    val requiredStandardMinutes: Int get() = days.sumOf { it.requiredStandardMinutes }
    val actualEffectiveMinutes: Int get() = days.sumOf { it.actualEffectiveMinutes ?: 0 }
    val extraMinutes: Int get() = days.sumOf { it.extraMinutes ?: 0 }
    val compensatoryLeaveMinutes: Int?
        get() = if (coveredDays.any { it.compensatoryLeaveMinutes == null }) null
        else days.sumOf { it.compensatoryLeaveMinutes ?: 0 }
    val netExtraMinutes: Int?
        get() = if (coveredDays.any { it.netExtraMinutes == null }) null
        else coveredDays.sumOf { it.netExtraMinutes ?: 0 }
    val shortfallMinutes: Int get() = coveredDays.sumOf { it.shortfallMinutes }
    val sickLeaveMinutes: Int get() = coveredDays.sumOf { it.sickLeaveMinutes }
    val sickCompensatoryMinutes: Int get() = coveredDays.sumOf { it.sickCompensatoryMinutes }
    val sickRegularMinutes: Int get() = coveredDays.sumOf { it.sickRegularMinutes }
    val personalLeaveMinutes: Int get() = coveredDays.sumOf { it.personalLeaveMinutes }
    val personalCompensatoryMinutes: Int get() = coveredDays.sumOf { it.personalCompensatoryMinutes }
    val personalRegularMinutes: Int get() = coveredDays.sumOf { it.personalRegularMinutes }
    val annualLeaveMinutes: Int get() = coveredDays.sumOf { it.annualLeaveMinutes }
    val annualNonOffsetMinutes: Int get() = coveredDays.sumOf { it.annualNonOffsetMinutes }
    val annualCoveredMinutes: Int get() = coveredDays.sumOf { it.annualCoveredMinutes }
    val otherLeaveMinutes: Int get() = coveredDays.sumOf { it.otherLeaveMinutes }
    val generalLeaveRequestedMinutes: Int get() = coveredDays.sumOf { it.generalLeaveRequestedMinutes }
    val leaveRequestedMinutes: Int?
        get() = if (coveredDays.any { it.leaveRequestedMinutes == null }) null
        else days.sumOf { it.leaveRequestedMinutes ?: 0 }
    val mealAllowance: Int get() = coveredDays.sumOf { it.mealAllowance }
    val mealDayCount: Int get() = coveredDays.count { it.mealAllowance > 0 }
    val abnormalDayCount: Int get() = coveredDays.count { it.status != CalculationStatus.SUCCESS || it.requiresReview }
    val attentionDayCount: Int get() = coveredDays.count { it.needsAttention }
    val resolvedDayCount: Int get() = coveredDays.count { it.resolutionStatus == "resolved" }
    val isPartial: Boolean get() = days.any { !it.covered }

    /** 按假种汇总申请和实际扣减，调休也使用同一披露结构。 */
    fun leaveTypeSummaries(): List<LeaveTypeSummary> {
        val rows = mutableListOf<LeaveTypeSummary>()
        val requested = leaveRequestedMinutes
        val deducted = compensatoryLeaveMinutes
        if ((requested != null && requested != 0) || (deducted != null && deducted != 0)) {
            rows += LeaveTypeSummary("调休假", requested, deducted, deducted, 0)
        }
        val grouped = linkedMapOf<String, IntArray>()
        for (day in coveredDays) {
            for (record in day.generalLeaveRecords) {
                if (record.leaveType !in grouped) grouped[record.leaveType] = intArrayOf(0, 0)
            }
            for ((leaveType, amount) in day.generalLeaveRequestedByType) {
                grouped.getOrPut(leaveType) { intArrayOf(0, 0) }[0] += amount
            }
            for ((leaveType, amount) in day.generalLeaveDeductedByType) {
                grouped.getOrPut(leaveType) { intArrayOf(0, 0) }[1] += amount
            }
        }
        for ((leaveType, values) in grouped.entries.sortedBy { it.key }) {
            val compensatory = when (leaveType) {
                "病假" -> sickCompensatoryMinutes
                "事假" -> personalCompensatoryMinutes
                else -> 0
            }
            val plain = when (leaveType) {
                "病假" -> sickRegularMinutes
                "事假" -> personalRegularMinutes
                "年假" -> values[1]
                else -> 0
            }
            rows += LeaveTypeSummary(leaveType, values[0], values[1], compensatory, plain)
        }
        return rows
    }

    fun summary(): ReportSummary = ReportSummary(
        requiredStandardMinutes = requiredStandardMinutes,
        actualEffectiveMinutes = actualEffectiveMinutes,
        extraMinutes = extraMinutes,
        compensatoryLeaveMinutes = compensatoryLeaveMinutes,
        netExtraMinutes = netExtraMinutes,
        normalDayCount = days.count { it.covered } - abnormalDayCount,
        shortfallMinutes = shortfallMinutes,
        abnormalDayCount = abnormalDayCount,
        attentionDayCount = attentionDayCount,
        resolvedDayCount = resolvedDayCount,
        leaveRequestedMinutes = leaveRequestedMinutes,
        sickLeaveMinutes = sickLeaveMinutes,
        sickCompensatoryMinutes = sickCompensatoryMinutes,
        sickRegularMinutes = sickRegularMinutes,
        personalLeaveMinutes = personalLeaveMinutes,
        personalCompensatoryMinutes = personalCompensatoryMinutes,
        personalRegularMinutes = personalRegularMinutes,
        annualLeaveMinutes = annualLeaveMinutes,
        annualNonOffsetMinutes = annualNonOffsetMinutes,
        annualCoveredMinutes = annualCoveredMinutes,
        otherLeaveMinutes = otherLeaveMinutes,
        generalLeaveRequestedMinutes = generalLeaveRequestedMinutes,
        leaveTypeSummaries = leaveTypeSummaries(),
        mealAllowance = mealAllowance,
        mealDayCount = mealDayCount,
        requiresReview = coveredDays.any { it.requiresReview },
        isPartial = isPartial,
    )

    /** 逐月小计并标出日期缺口及未覆盖完整自然月的统计区间。 */
    fun monthlySummaries(): List<MonthlySummary> {
        val months = days.map { it.workDate.toString().substring(0, 7) }.distinct().sorted()
        return months.map { month ->
            val monthDays = days.filter { it.workDate.toString().startsWith(month) }
            val summary = AttendanceReport(source, monthDays, rules, calendar).summary()
            val first = monthDays.first().workDate
            val last = monthDays.last().workDate
            val partialMonth = first.dayOfMonth != 1 || last.dayOfMonth != YearMonth.parse(month).lengthOfMonth()
            MonthlySummary(month, summary, monthDays.any { !it.covered }, summary.isPartial || partialMonth)
        }
    }

    /** 转换为界面层使用的稳定结果模型。 */
    fun toEngineResult(): EngineResult {
        val summary = summary()
        return EngineResult(
            employee = Employee(source.employeeName, source.employeeAccount),
            period = Period(source.startDate.toString(), source.endDate.toString()),
            summary = ModelSummary(
                requiredStandardMinutes = summary.requiredStandardMinutes,
                actualEffectiveMinutes = summary.actualEffectiveMinutes,
                extraMinutes = summary.extraMinutes,
                compensatoryLeaveMinutes = summary.compensatoryLeaveMinutes,
                netExtraMinutes = summary.netExtraMinutes,
                shortfallMinutes = summary.shortfallMinutes,
                sickLeaveMinutes = summary.sickLeaveMinutes,
                personalLeaveMinutes = summary.personalLeaveMinutes,
                annualLeaveMinutes = summary.annualLeaveMinutes,
                mealAllowance = summary.mealAllowance,
                mealDayCount = summary.mealDayCount,
                attentionDayCount = summary.attentionDayCount,
                leaveTypeSummaries = summary.leaveTypeSummaries,
            ),
            days = days.map { day ->
                DayResult(
                    workDate = day.workDate.toString(),
                    weekday = WEEKDAYS[day.workDate.dayOfWeek.value - 1],
                    dayType = day.dayType.label,
                    status = day.status.label,
                    requiredStandardMinutes = day.requiredStandardMinutes,
                    actualEffectiveMinutes = day.actualEffectiveMinutes,
                    extraMinutes = day.extraMinutes,
                    compensatoryLeaveMinutes = day.compensatoryLeaveMinutes,
                    netExtraMinutes = day.netExtraMinutes,
                    shortfallMinutes = day.shortfallMinutes,
                    sickLeaveMinutes = day.sickLeaveMinutes,
                    personalLeaveMinutes = day.personalLeaveMinutes,
                    annualLeaveMinutes = day.annualLeaveMinutes,
                    annualNonOffsetMinutes = day.annualNonOffsetMinutes,
                    annualCoveredMinutes = day.annualCoveredMinutes,
                    mealAllowance = day.mealAllowance,
                    leaveRequestedMinutes = day.leaveRequestedMinutes,
                    firstCheckIn = day.firstCheckIn?.format(STAMP),
                    lastCheckOut = day.lastCheckOut?.format(STAMP),
                    messages = day.messages.toList(),
                    needsAttention = day.needsAttention,
                    covered = day.covered,
                    resolutionStatus = day.resolutionStatus,
                )
            },
            outputPath = null,
        )
    }

    private companion object {
        val WEEKDAYS = listOf("一", "二", "三", "四", "五", "六", "日")
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    }
}
