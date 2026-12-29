package com.attendance.core.engine.model

import java.time.LocalDate
import java.time.LocalDateTime

/** 打卡类型。 */
enum class PunchType(val label: String) {
    CHECK_IN("上班"),
    CHECK_OUT("下班"),
}

/** 日期类型，判定结果与 Python 引擎一致。 */
enum class DayType(val label: String) {
    NORMAL_WORKDAY("普通工作日"),
    MAKEUP_WORKDAY("国家调休工作日"),
    STATUTORY_HOLIDAY("国家节假日"),
    ORDINARY_WEEKEND("普通周末");

    val isWorkday: Boolean get() = this == NORMAL_WORKDAY || this == MAKEUP_WORKDAY
}

/** 单日计算状态。 */
enum class CalculationStatus(val label: String) {
    SUCCESS("正常"),
    MISSING_CHECK_IN("缺少上班卡"),
    MISSING_CHECK_OUT("缺少下班卡"),
    MISSING_BOTH("全天缺卡"),
    INVALID_TIME_RANGE("时间范围异常"),
    NOT_IMPORTED("未导入"),
    SOURCE_CONFLICT("来源冲突"),
}

/** 记录来源，用于多文件重叠时按来源筛选。 */
data class RecordSource(
    val sourceId: String,
    val path: String,
    val name: String,
    val sourceSheet: String,
    val sourceRow: Int,
)

/** 单条打卡记录。 */
data class PunchRecord(
    val employeeName: String,
    val employeeAccount: String,
    val timestamp: LocalDateTime,
    val workDate: LocalDate,
    val punchType: PunchType,
    val location: String,
    val status: String = "",
    val sourceRow: Int = 0,
    val sources: List<RecordSource> = emptyList(),
)

/** 调休申请记录。 */
data class CompensatoryLeaveRecord(
    val workDate: LocalDate,
    val minutes: Int,
    val description: String,
    val sourceSheet: String,
    val sourceRow: Int = 0,
    val startAt: LocalDateTime? = null,
    val endAt: LocalDateTime? = null,
    val parseWarning: String = "",
    val itemIndex: Int = 0,
    val sources: List<RecordSource> = emptyList(),
)

/** 病假、年假等非调休申请记录。 */
data class GeneralLeaveRecord(
    val workDate: LocalDate,
    val leaveType: String,
    val quantity: Double,
    val unit: String,
    val description: String,
    val sourceSheet: String,
    val sourceRow: Int = 0,
    val startAt: LocalDateTime? = null,
    val endAt: LocalDateTime? = null,
    val daySegment: String = "",
    val parseWarning: String = "",
    val itemIndex: Int = 0,
    val sources: List<RecordSource> = emptyList(),
)

/** 参与合并的源文件描述。 */
data class SourceFile(
    val id: String,
    val path: String,
    val name: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val duplicateOf: String? = null,
    val inputPath: String = path,
    val cacheHit: Boolean = false,
    val generatedAt: LocalDateTime? = null,
)

/** 多文件内容冲突，待用户选择来源。 */
data class SourceConflict(
    val workDate: LocalDate,
    val sourceIds: List<String>,
    val resolved: Boolean,
    val selectedSourceId: String?,
    val reason: String = "",
    val automatic: Boolean = false,
    val selectionReason: String = "",
)

/** 单个或合并后的考勤来源。 */
data class AttendanceSource(
    val inputPath: String,
    val employeeName: String,
    val employeeAccount: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val records: List<PunchRecord>,
    val compensatoryLeaveRecords: List<CompensatoryLeaveRecord> = emptyList(),
    val leaveRecords: List<GeneralLeaveRecord> = emptyList(),
    val generatedAt: LocalDateTime? = null,
    val files: List<SourceFile> = emptyList(),
    val coveredDates: Set<LocalDate>? = null,
    val conflicts: List<SourceConflict> = emptyList(),
    val sourceChoices: Map<String, String> = emptyMap(),
)

/** 单日作息覆盖输入。 */
data class ScheduleInput(
    val workdayStart: String,
    val workdayEnd: String,
    val lunchStart: String?,
    val lunchEnd: String?,
)

/** 每日人工修订输入，字段含义与桌面端一致。 */
data class DayOverride(
    val workDate: LocalDate,
    val hasTimes: Boolean = false,
    val firstCheckIn: LocalDateTime? = null,
    val lastCheckOut: LocalDateTime? = null,
    val resetTimes: Boolean = false,
    val compensatoryLeaveMinutes: Int? = null,
    val leaveReason: String? = null,
    val balanceAdjustmentMinutes: Int? = null,
    val balanceAdjustmentReason: String? = null,
    val schedule: ScheduleInput? = null,
)
