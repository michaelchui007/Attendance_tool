package com.attendance.core.excel

import com.attendance.core.engine.AttendanceReport
import com.attendance.core.engine.DailyAttendanceResult
import com.attendance.core.engine.HolidayCalendar
import com.attendance.core.engine.MonthlySummary
import com.attendance.core.engine.NormalizedSettings
import com.attendance.core.engine.ReportSummary
import com.attendance.core.engine.Schedules
import com.attendance.core.engine.SourceMerger
import com.attendance.core.engine.calculateAttendance
import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.engine.model.CompensatoryLeaveRecord
import com.attendance.core.engine.model.GeneralLeaveRecord
import com.attendance.core.engine.model.PunchRecord
import com.attendance.core.engine.model.RecordSource
import com.attendance.core.model.CalculationSettings
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 生成与桌面端 `scripts/engine_json.py` 同构的 canonical JSON。
 *
 * 字段名、取值口径和排序规则都与 Python 基准保持一致，差分测试据此逐字段比对。
 * 故意不输出本机绝对路径和缓存命中数，保证同一组报表在不同机器上结果相同。
 */
object EngineJson {
    /** 基准 JSON 的结构版本，与 `scripts/engine_json.py` 的 SCHEMA_VERSION 对应。 */
    const val SCHEMA_VERSION = 1

    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private const val WEEKDAYS = "一二三四五六日"

    /**
     * 读取报表、合并来源并计算，产出完整的基准结构。
     *
     * Args:
     *     paths: 同一员工的一个或多个源报表路径。
     *     sourceChoices: 按日期指定的冲突来源内容标识。
     *
     * Returns:
     *     与 Python 基准同构的 JSON 对象。
     */
    fun build(paths: List<String>, sourceChoices: Map<String, String> = emptyMap()): JsonObject {
        val source = SourceMerger(PoiSourceReader()).merge(paths, sourceChoices).source
        val settings = Schedules.normalize(CalculationSettings())
        val calendar = HolidayCalendar.forPeriod(source.startDate, source.endDate)
        val report = calculateAttendance(source, calendar, settings)
        return payload(source, report, settings, calendar)
    }

    /** 组装顶层结构，字段顺序不影响比对，仅用于阅读。 */
    private fun payload(
        source: AttendanceSource,
        report: AttendanceReport,
        settings: NormalizedSettings,
        calendar: HolidayCalendar,
    ): JsonObject = obj(
        "schemaVersion" to JsonPrimitive(SCHEMA_VERSION),
        "employee" to obj(
            "name" to JsonPrimitive(source.employeeName),
            "account" to JsonPrimitive(source.employeeAccount),
        ),
        "period" to obj(
            "startDate" to JsonPrimitive(source.startDate.toString()),
            "endDate" to JsonPrimitive(source.endDate.toString()),
        ),
        "settings" to settings(settings),
        "calendarMode" to JsonPrimitive("offline-builtin"),
        "calendar" to calendar(calendar),
        "sources" to sourceFiles(source),
        "conflicts" to conflicts(source),
        "sourceChoices" to JsonObject(source.sourceChoices.mapValues { JsonPrimitive(it.value) }),
        "coverage" to coverage(source, report),
        "sourceData" to obj(
            "punches" to punches(source.records),
            "compensatoryLeaves" to compensatoryLeaves(source.compensatoryLeaveRecords),
            "generalLeaves" to generalLeaves(source.leaveRecords),
        ),
        "days" to JsonArray(report.days.map(::day)),
        "summary" to summary(report.summary()),
        "monthlySummaries" to monthly(report.monthlySummaries()),
        "exportBlocked" to JsonPrimitive(source.conflicts.any { !it.resolved }),
    )

    /** 已校验的系统配置，缺省午休保持 null。 */
    private fun settings(value: NormalizedSettings): JsonObject = obj(
        "workdayStart" to JsonPrimitive(value.schedule.workdayStart),
        "workdayEnd" to JsonPrimitive(value.schedule.workdayEnd),
        "lunchStart" to text(value.schedule.lunchStart),
        "lunchEnd" to text(value.schedule.lunchEnd),
        "netScheduleMinutes" to JsonPrimitive(value.schedule.netScheduleMinutes),
        "standardMinutes" to JsonPrimitive(value.standardMinutes),
        "dayBoundary" to JsonPrimitive(value.dayBoundary),
        "locationBenefitEnabled" to JsonPrimitive(false),
        "dateRules" to JsonArray(
            value.dateRules.map { rule ->
                obj(
                    "workdayStart" to JsonPrimitive(rule.schedule.workdayStart),
                    "workdayEnd" to JsonPrimitive(rule.schedule.workdayEnd),
                    "lunchStart" to text(rule.schedule.lunchStart),
                    "lunchEnd" to text(rule.schedule.lunchEnd),
                    "netScheduleMinutes" to JsonPrimitive(rule.schedule.netScheduleMinutes),
                    "id" to JsonPrimitive(rule.id),
                    "name" to JsonPrimitive(rule.name),
                    "startDate" to JsonPrimitive(rule.startDate.toString()),
                    "endDate" to JsonPrimitive(rule.endDate.toString()),
                )
            },
        ),
    )

    /** 离线日历说明，年度来源只保留年份与来源类型。 */
    private fun calendar(value: HolidayCalendar): JsonObject = obj(
        "strategy" to JsonPrimitive("online-cache-builtin"),
        "years" to JsonArray(
            value.yearSources.map { year ->
                obj("year" to JsonPrimitive(year.year), "source" to JsonPrimitive(year.source))
            },
        ),
        "warnings" to JsonArray(value.warnings.map { JsonPrimitive(it) }),
    )

    /** 参与合并的文件描述，去掉本机路径与缓存状态。 */
    private fun sourceFiles(source: AttendanceSource): JsonArray = JsonArray(
        source.files.mapIndexed { index, file ->
            obj(
                "inputIndex" to JsonPrimitive(index + 1),
                "id" to JsonPrimitive(file.id),
                "name" to JsonPrimitive(file.name),
                "startDate" to JsonPrimitive(file.startDate.toString()),
                "endDate" to JsonPrimitive(file.endDate.toString()),
                "duplicateOf" to text(file.duplicateOf),
                "generatedAt" to stamp(file.generatedAt),
            )
        },
    )

    /** 来源冲突及当前选择结果。 */
    private fun conflicts(source: AttendanceSource): JsonArray = JsonArray(
        source.conflicts.map { conflict ->
            obj(
                "workDate" to JsonPrimitive(conflict.workDate.toString()),
                "sourceIds" to JsonArray(conflict.sourceIds.map { JsonPrimitive(it) }),
                "reason" to JsonPrimitive(conflict.reason),
                "resolved" to JsonPrimitive(conflict.resolved),
                "selectedSourceId" to text(conflict.selectedSourceId),
                "automatic" to JsonPrimitive(conflict.automatic),
                "selectionReason" to JsonPrimitive(conflict.selectionReason),
            )
        },
    )

    /** 已覆盖日期与未导入日期。 */
    private fun coverage(source: AttendanceSource, report: AttendanceReport): JsonObject {
        val covered = (source.coveredDates ?: emptySet()).map { it.toString() }.sorted()
        return obj(
            "coveredDates" to JsonArray(covered.map { JsonPrimitive(it) }),
            "coveredDayCount" to JsonPrimitive(covered.size),
            "missingDates" to JsonArray(
                report.days.filter { !it.covered }.map { JsonPrimitive(it.workDate.toString()) },
            ),
        )
    }

    /** 合并后的打卡记录。 */
    private fun punches(items: List<PunchRecord>): JsonArray = JsonArray(
        items.map { record ->
            obj(
                "employeeName" to JsonPrimitive(record.employeeName),
                "employeeAccount" to JsonPrimitive(record.employeeAccount),
                "timestamp" to stamp(record.timestamp),
                "workDate" to JsonPrimitive(record.workDate.toString()),
                "punchType" to JsonPrimitive(record.punchType.label),
                "location" to JsonPrimitive(record.location),
                "status" to JsonPrimitive(record.status),
                "sourceRow" to JsonPrimitive(record.sourceRow),
                "sources" to recordSources(record.sources),
            )
        },
    )

    /** 合并后的调休申请记录。 */
    private fun compensatoryLeaves(items: List<CompensatoryLeaveRecord>): JsonArray = JsonArray(
        items.map { record ->
            obj(
                "workDate" to JsonPrimitive(record.workDate.toString()),
                "minutes" to JsonPrimitive(record.minutes),
                "description" to JsonPrimitive(record.description),
                "sourceSheet" to JsonPrimitive(record.sourceSheet),
                "sourceRow" to JsonPrimitive(record.sourceRow),
                "startAt" to stamp(record.startAt),
                "endAt" to stamp(record.endAt),
                "parseWarning" to JsonPrimitive(record.parseWarning),
                "itemIndex" to JsonPrimitive(record.itemIndex),
                "sources" to recordSources(record.sources),
            )
        },
    )

    /** 合并后的非调休申请记录。 */
    private fun generalLeaves(items: List<GeneralLeaveRecord>): JsonArray = JsonArray(
        items.map { record ->
            obj(
                "workDate" to JsonPrimitive(record.workDate.toString()),
                "leaveType" to JsonPrimitive(record.leaveType),
                "quantity" to JsonPrimitive(record.quantity),
                "unit" to JsonPrimitive(record.unit),
                "description" to JsonPrimitive(record.description),
                "sourceSheet" to JsonPrimitive(record.sourceSheet),
                "sourceRow" to JsonPrimitive(record.sourceRow),
                "startAt" to stamp(record.startAt),
                "endAt" to stamp(record.endAt),
                "daySegment" to JsonPrimitive(record.daySegment),
                "parseWarning" to JsonPrimitive(record.parseWarning),
                "itemIndex" to JsonPrimitive(record.itemIndex),
                "sources" to recordSources(record.sources),
            )
        },
    )

    /** 记录来源，排序规则与 Python `_sources` 一致。 */
    private fun recordSources(items: List<RecordSource>): JsonArray = JsonArray(
        items.sortedWith(compareBy({ it.sourceId }, { it.sourceSheet }, { it.sourceRow }, { it.name }))
            .map { item ->
                obj(
                    "sourceId" to JsonPrimitive(item.sourceId),
                    "name" to JsonPrimitive(item.name),
                    "sourceSheet" to JsonPrimitive(item.sourceSheet),
                    "sourceRow" to JsonPrimitive(item.sourceRow),
                )
            },
    )

    /** 单日计算结果，字段与 Python `_day` 一一对应。 */
    private fun day(item: DailyAttendanceResult): JsonObject = obj(
        "workDate" to JsonPrimitive(item.workDate.toString()),
        "weekday" to JsonPrimitive(WEEKDAYS[item.workDate.dayOfWeek.value - 1].toString()),
        "dayType" to JsonPrimitive(item.dayType.label),
        "status" to JsonPrimitive(item.status.label),
        "covered" to JsonPrimitive(item.covered),
        "requiredStandardMinutes" to JsonPrimitive(item.requiredStandardMinutes),
        "actualRegularMinutes" to number(item.actualRegularMinutes),
        "actualMinutes" to number(item.actualEffectiveMinutes),
        "rawDurationMinutes" to number(item.rawDurationMinutes),
        "lunchDeductionMinutes" to JsonPrimitive(item.lunchDeductionMinutes),
        "overtimeMinutes" to number(item.extraMinutes),
        "leaveRequestedMinutes" to number(item.leaveRequestedMinutes),
        "compensatoryDeductionMinutes" to number(item.compensatoryLeaveMinutes),
        "autoCompensatoryLeaveMinutes" to number(item.autoCompensatoryLeaveMinutes),
        "shortfallMinutes" to JsonPrimitive(item.shortfallMinutes),
        "sickLeaveMinutes" to JsonPrimitive(item.sickLeaveMinutes),
        "sickCompensatoryMinutes" to JsonPrimitive(item.sickCompensatoryMinutes),
        "sickRegularMinutes" to JsonPrimitive(item.sickRegularMinutes),
        "personalLeaveMinutes" to JsonPrimitive(item.personalLeaveMinutes),
        "personalCompensatoryMinutes" to JsonPrimitive(item.personalCompensatoryMinutes),
        "personalRegularMinutes" to JsonPrimitive(item.personalRegularMinutes),
        "annualLeaveMinutes" to JsonPrimitive(item.annualLeaveMinutes),
        "annualNonOffsetMinutes" to JsonPrimitive(item.annualNonOffsetMinutes),
        "annualCoveredMinutes" to JsonPrimitive(item.annualCoveredMinutes),
        "otherLeaveMinutes" to JsonPrimitive(item.otherLeaveMinutes),
        "generalLeaveRequestedMinutes" to JsonPrimitive(item.generalLeaveRequestedMinutes),
        "generalLeaveRequestedByType" to intMap(item.generalLeaveRequestedByType),
        "generalLeaveDeductedByType" to intMap(item.generalLeaveDeductedByType),
        "netMinutes" to number(item.netExtraMinutes),
        "autoNetMinutes" to number(item.autoNetExtraMinutes),
        "balanceAdjustmentMinutes" to number(item.balanceAdjustmentMinutes),
        "balanceAdjustmentReason" to JsonPrimitive(item.balanceAdjustmentReason),
        "mealAllowance" to JsonPrimitive(item.mealAllowance),
        "firstCheckIn" to stamp(item.firstCheckIn),
        "lastCheckOut" to stamp(item.lastCheckOut),
        "originalFirstCheckIn" to stamp(item.originalFirstCheckIn),
        "originalLastCheckOut" to stamp(item.originalLastCheckOut),
        "sourceIds" to JsonArray(item.sourceIds.map { JsonPrimitive(it) }),
        "scheduleSource" to JsonPrimitive(item.scheduleSource),
        "requiresReview" to JsonPrimitive(item.requiresReview),
        "needsAttention" to JsonPrimitive(item.needsAttention),
        "resolutionStatus" to JsonPrimitive(item.resolutionStatus),
        "attentionReasons" to JsonArray(
            item.attentionReasons.map { reason ->
                obj(
                    "code" to JsonPrimitive(reason.code),
                    "message" to JsonPrimitive(reason.message),
                    "action" to JsonPrimitive(reason.action),
                )
            },
        ),
        "isEdited" to JsonPrimitive(item.isEdited),
        "isLeaveEdited" to JsonPrimitive(item.isLeaveEdited),
        "isBalanceEdited" to JsonPrimitive(item.isBalanceEdited),
        "leaveReason" to JsonPrimitive(item.leaveReason),
    )

    /** 期间汇总。 */
    private fun summary(value: ReportSummary): JsonObject = obj(
        "requiredStandardMinutes" to JsonPrimitive(value.requiredStandardMinutes),
        "actualEffectiveMinutes" to JsonPrimitive(value.actualEffectiveMinutes),
        "extraMinutes" to JsonPrimitive(value.extraMinutes),
        "compensatoryLeaveMinutes" to number(value.compensatoryLeaveMinutes),
        "netExtraMinutes" to number(value.netExtraMinutes),
        "normalDayCount" to JsonPrimitive(value.normalDayCount),
        "shortfallMinutes" to JsonPrimitive(value.shortfallMinutes),
        "abnormalDayCount" to JsonPrimitive(value.abnormalDayCount),
        "attentionDayCount" to JsonPrimitive(value.attentionDayCount),
        "resolvedDayCount" to JsonPrimitive(value.resolvedDayCount),
        "leaveRequestedMinutes" to number(value.leaveRequestedMinutes),
        "sickLeaveMinutes" to JsonPrimitive(value.sickLeaveMinutes),
        "sickCompensatoryMinutes" to JsonPrimitive(value.sickCompensatoryMinutes),
        "sickRegularMinutes" to JsonPrimitive(value.sickRegularMinutes),
        "personalLeaveMinutes" to JsonPrimitive(value.personalLeaveMinutes),
        "personalCompensatoryMinutes" to JsonPrimitive(value.personalCompensatoryMinutes),
        "personalRegularMinutes" to JsonPrimitive(value.personalRegularMinutes),
        "annualLeaveMinutes" to JsonPrimitive(value.annualLeaveMinutes),
        "annualNonOffsetMinutes" to JsonPrimitive(value.annualNonOffsetMinutes),
        "annualCoveredMinutes" to JsonPrimitive(value.annualCoveredMinutes),
        "otherLeaveMinutes" to JsonPrimitive(value.otherLeaveMinutes),
        "generalLeaveRequestedMinutes" to JsonPrimitive(value.generalLeaveRequestedMinutes),
        "leaveTypeSummaries" to JsonArray(
            value.leaveTypeSummaries.map { row ->
                obj(
                    "leaveType" to JsonPrimitive(row.leaveType),
                    "requestedMinutes" to number(row.requestedMinutes),
                    "deductedMinutes" to number(row.deductedMinutes),
                    "compensatoryMinutes" to number(row.compensatoryMinutes),
                    "plainMinutes" to JsonPrimitive(row.plainMinutes),
                )
            },
        ),
        "mealAllowance" to JsonPrimitive(value.mealAllowance),
        "mealDayCount" to JsonPrimitive(value.mealDayCount),
        "requiresReview" to JsonPrimitive(value.requiresReview),
        "isPartial" to JsonPrimitive(value.isPartial),
    )

    /** 月度小计，在汇总字段前加月份、后加缺口标记。 */
    private fun monthly(items: List<MonthlySummary>): JsonArray = JsonArray(
        items.map { month ->
            val fields = LinkedHashMap<String, JsonElement>()
            fields["month"] = JsonPrimitive(month.month)
            fields.putAll(summary(month.summary))
            fields["hasCoverageGaps"] = JsonPrimitive(month.hasCoverageGaps)
            fields["isPartial"] = JsonPrimitive(month.isPartial)
            JsonObject(fields)
        },
    )

    private fun obj(vararg pairs: Pair<String, JsonElement>): JsonObject =
        JsonObject(linkedMapOf(*pairs))

    private fun text(value: String?): JsonElement = if (value == null) JsonNull else JsonPrimitive(value)

    private fun number(value: Int?): JsonElement = if (value == null) JsonNull else JsonPrimitive(value)

    private fun stamp(value: LocalDateTime?): JsonElement =
        if (value == null) JsonNull else JsonPrimitive(value.format(STAMP))

    private fun intMap(value: Map<String, Int>): JsonObject =
        JsonObject(value.mapValues { JsonPrimitive(it.value) })
}
