package com.attendance.core.model

/** 员工身份，多员工场景按账号隔离。 */
data class Employee(val name: String, val account: String)

/** 统计期间，日期为 ISO 字符串。 */
data class Period(val startDate: String, val endDate: String)

/** 按假种汇总的申请量与实际扣减。 */
data class LeaveTypeSummary(
    val leaveType: String,
    val requestedMinutes: Int?,
    val deductedMinutes: Int?,
    val compensatoryMinutes: Int?,
    val plainMinutes: Int,
)

/** 期间汇总，未知值保持 null，不以 0 代替。 */
data class Summary(
    val requiredStandardMinutes: Int,
    val actualEffectiveMinutes: Int,
    val extraMinutes: Int,
    val compensatoryLeaveMinutes: Int?,
    val netExtraMinutes: Int?,
    val shortfallMinutes: Int,
    val sickLeaveMinutes: Int,
    val personalLeaveMinutes: Int,
    val annualLeaveMinutes: Int,
    val mealAllowance: Int,
    val mealDayCount: Int,
    val attentionDayCount: Int,
    val leaveTypeSummaries: List<LeaveTypeSummary>,
)

/** 单日结果，字段含义与 Python 引擎的每日结果一致。 */
data class DayResult(
    val workDate: String,
    val weekday: String,
    val dayType: String,
    val status: String,
    val requiredStandardMinutes: Int,
    val actualEffectiveMinutes: Int?,
    val extraMinutes: Int?,
    val compensatoryLeaveMinutes: Int?,
    val netExtraMinutes: Int?,
    val shortfallMinutes: Int,
    val sickLeaveMinutes: Int,
    val personalLeaveMinutes: Int,
    val annualLeaveMinutes: Int,
    val annualNonOffsetMinutes: Int,
    val annualCoveredMinutes: Int,
    val mealAllowance: Int,
    val leaveRequestedMinutes: Int?,
    val firstCheckIn: String?,
    val lastCheckOut: String?,
    val messages: List<String>,
    val needsAttention: Boolean,
    val covered: Boolean,
    val resolutionStatus: String,
)

/** 一次统计的完整结果。 */
data class EngineResult(
    val employee: Employee,
    val period: Period,
    val summary: Summary,
    val days: List<DayResult>,
    val outputPath: String?,
)
