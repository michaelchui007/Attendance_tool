package com.attendance.core.engine

import com.attendance.core.engine.model.ScheduleInput
import com.attendance.core.model.CalculationSettings
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** 校验后的作息方案，午休为空表示无午休。 */
data class Schedule(
    val workdayStart: String,
    val workdayEnd: String,
    val lunchStart: String?,
    val lunchEnd: String?,
    val netScheduleMinutes: Int,
)

/** 校验后的日期段规则。 */
data class DateRule(
    val id: String,
    val name: String,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val schedule: Schedule,
)

/** 校验后的系统配置，标准工时与作息相互独立。 */
data class NormalizedSettings(
    val standardMinutes: Int,
    val schedule: Schedule,
    val dateRules: List<DateRule>,
    val dayBoundary: String = "04:00",
)

/** 作息与系统配置校验，错误文案与 Python 引擎保持一致。 */
object Schedules {
    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun minuteValue(value: Int, label: String, allowZero: Boolean = false): Int {
        val low = if (allowZero) 0 else 1
        require(value in low..1440) { "${label}须为${low}～1440的整数分钟" }
        return value
    }

    fun clock(value: String): LocalTime {
        val parsed = try {
            LocalTime.parse(value, CLOCK)
        } catch (error: DateTimeParseException) {
            throw IllegalArgumentException("作息时间须为 HH:mm")
        }
        if (parsed.format(CLOCK) != value) throw IllegalArgumentException("作息时间须为 HH:mm")
        return parsed
    }

    fun validateSchedule(input: ScheduleInput): Schedule {
        val start = clock(input.workdayStart)
        val end = clock(input.workdayEnd)
        require(start.isBefore(end)) { "正常下班必须晚于上班，当前仅支持同日作息" }
        val lunchStart = input.lunchStart
        val lunchEnd = input.lunchEnd
        require((lunchStart == null) == (lunchEnd == null)) { "无午休时开始与结束均须为空" }
        var pause = 0
        if (lunchStart != null && lunchEnd != null) {
            val left = clock(lunchStart)
            val right = clock(lunchEnd)
            val inside = !left.isBefore(start) && left.isBefore(right) && !right.isAfter(end)
            require(inside) { "午休须在正常上下班范围内且结束晚于开始" }
            pause = right.toSecondOfDay() / 60 - left.toSecondOfDay() / 60
        }
        val net = end.toSecondOfDay() / 60 - start.toSecondOfDay() / 60 - pause
        require(net > 0) { "正常工作时段净时长必须大于零" }
        return Schedule(input.workdayStart, input.workdayEnd, lunchStart, lunchEnd, net)
    }

    /** 把界面配置规范化为引擎内部配置，日期段按开始日期排序且不允许重叠。 */
    fun normalize(settings: CalculationSettings): NormalizedSettings {
        val schedule = validateSchedule(
            ScheduleInput(settings.workdayStart, settings.workdayEnd, settings.lunchStart, settings.lunchEnd))
        val standard = minuteValue(settings.standardMinutes, "标准工时")
        val identifiers = mutableSetOf<String>()
        val rules = settings.dateRules.mapIndexed { index, rule ->
            val startDate = parseRuleDate(rule.startDate)
            val endDate = parseRuleDate(rule.endDate)
            require(!startDate.isAfter(endDate)) { "日期规则结束日期不能早于开始" }
            val id = rule.id.ifBlank { "rule-$index" }
            require(identifiers.add(id)) { "日期规则标识不能重复" }
            val name = rule.name.ifBlank { "$startDate～$endDate" }
            DateRule(id, name, startDate, endDate,
                validateSchedule(ScheduleInput(rule.workdayStart, rule.workdayEnd, rule.lunchStart, rule.lunchEnd)))
        }.sortedBy { it.startDate }
        rules.zipWithNext().forEach { (previous, current) ->
            require(current.startDate.isAfter(previous.endDate)) { "日期规则重叠：${previous.name} 与 ${current.name}" }
        }
        return NormalizedSettings(standard, schedule, rules)
    }

    private fun parseRuleDate(value: String): LocalDate = try {
        LocalDate.parse(value)
    } catch (error: DateTimeParseException) {
        throw IllegalArgumentException("日期规则须包含有效起止日期")
    }

    /** 按单日覆盖、日期段、默认作息的优先级确定当天作息。 */
    fun scheduleForDay(settings: NormalizedSettings, workDate: LocalDate, override: ScheduleInput?): Pair<Schedule, String> {
        var selected = settings.schedule
        var label = "默认规则"
        for (rule in settings.dateRules) {
            if (!workDate.isBefore(rule.startDate) && !workDate.isAfter(rule.endDate)) {
                selected = rule.schedule
                label = rule.name
                break
            }
        }
        if (override != null) {
            selected = validateSchedule(override)
            label = "单日覆盖"
        }
        return selected to label
    }
}
