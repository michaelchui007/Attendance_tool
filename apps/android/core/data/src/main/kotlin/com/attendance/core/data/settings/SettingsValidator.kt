package com.attendance.core.data.settings

import com.attendance.core.model.CalculationSettings
import com.attendance.core.model.DateRule
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * 系统配置校验器。
 *
 * 规则和文案与计算引擎的作息校验保持一致。数据层在保存前拦截无效配置，读取已保存内容时
 * 也用它判断是否仍然可用。校验只读，不修改传入对象。
 */
object SettingsValidator {
    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    /**
     * 校验完整配置。
     *
     * Args:
     *     settings: 待校验的系统配置。
     *
     * Returns:
     *     全部问题；配置有效时为空列表。
     */
    fun validate(settings: CalculationSettings): List<SettingsIssue> {
        val issues = mutableListOf<SettingsIssue>()
        if (settings.standardMinutes !in 1..1440) {
            issues += SettingsIssue("standardMinutes", "标准工时须为1～1440的整数分钟")
        }
        issues += validateSchedule(
            prefix = "",
            workdayStart = settings.workdayStart,
            workdayEnd = settings.workdayEnd,
            lunchStart = settings.lunchStart,
            lunchEnd = settings.lunchEnd,
        )
        issues += validateDateRules(settings.dateRules)
        return issues
    }

    /**
     * 校验一组作息时间。
     *
     * Args:
     *     prefix: 字段路径前缀，默认作息传空串，日期规则传 `dateRules[序号].`。
     *     workdayStart: 上班时间。
     *     workdayEnd: 下班时间。
     *     lunchStart: 午休开始，无午休时为 null。
     *     lunchEnd: 午休结束，无午休时为 null。
     *
     * Returns:
     *     全部问题；作息有效时为空列表。
     */
    fun validateSchedule(
        prefix: String,
        workdayStart: String,
        workdayEnd: String,
        lunchStart: String?,
        lunchEnd: String?,
    ): List<SettingsIssue> {
        val issues = mutableListOf<SettingsIssue>()
        val start = clock("${prefix}workdayStart", workdayStart, issues)
        val end = clock("${prefix}workdayEnd", workdayEnd, issues)
        if ((lunchStart == null) != (lunchEnd == null)) {
            issues += SettingsIssue("${prefix}lunchStart", "无午休时开始与结束均须为空")
            return issues
        }
        val left = lunchStart?.let { clock("${prefix}lunchStart", it, issues) }
        val right = lunchEnd?.let { clock("${prefix}lunchEnd", it, issues) }
        if (start == null || end == null) return issues
        if (!start.isBefore(end)) {
            issues += SettingsIssue("${prefix}workdayEnd", "正常下班必须晚于上班，当前仅支持同日作息")
            return issues
        }
        var pause = 0
        if (left != null && right != null) {
            val inside = !left.isBefore(start) && left.isBefore(right) && !right.isAfter(end)
            if (!inside) {
                issues += SettingsIssue("${prefix}lunchStart", "午休须在正常上下班范围内且结束晚于开始")
                return issues
            }
            pause = right.toSecondOfDay() / 60 - left.toSecondOfDay() / 60
        }
        val net = end.toSecondOfDay() / 60 - start.toSecondOfDay() / 60 - pause
        if (net <= 0) {
            issues += SettingsIssue("${prefix}workdayEnd", "正常工作时段净时长必须大于零")
        }
        return issues
    }

    /**
     * 校验日期规则：起止日期有效、标识唯一、作息合法且日期段互不重叠。
     *
     * Args:
     *     rules: 待校验的日期规则，顺序与设置页一致。
     *
     * Returns:
     *     全部问题；规则全部有效时为空列表。
     */
    private fun validateDateRules(rules: List<DateRule>): List<SettingsIssue> {
        val issues = mutableListOf<SettingsIssue>()
        val identifiers = mutableSetOf<String>()
        val dated = mutableListOf<DatedRule>()
        rules.forEachIndexed { index, rule ->
            val prefix = "dateRules[$index]."
            val start = ruleDate("${prefix}startDate", rule.startDate, issues)
            val end = ruleDate("${prefix}endDate", rule.endDate, issues)
            issues += validateSchedule(
                prefix = prefix,
                workdayStart = rule.workdayStart,
                workdayEnd = rule.workdayEnd,
                lunchStart = rule.lunchStart,
                lunchEnd = rule.lunchEnd,
            )
            // 空白标识与计算引擎一致，按位置生成，位置变化时标识随之变化。
            if (!identifiers.add(rule.id.ifBlank { "rule-$index" })) {
                issues += SettingsIssue("${prefix}id", "日期规则标识不能重复")
            }
            if (start != null && end != null) {
                if (start.isAfter(end)) {
                    issues += SettingsIssue("${prefix}endDate", "日期规则结束日期不能早于开始")
                } else {
                    dated += DatedRule(index, start, end, rule.name.ifBlank { "$start～$end" })
                }
            }
        }
        // 与计算引擎一致：按开始日期排序后只比较相邻规则。
        dated.sortedBy { it.start }.zipWithNext().forEach { (previous, current) ->
            if (!current.start.isAfter(previous.end)) {
                issues += SettingsIssue(
                    "dateRules[${current.index}].startDate",
                    "日期规则重叠：${previous.name} 与 ${current.name}",
                )
            }
        }
        return issues
    }

    /**
     * 严格解析分钟级 `HH:mm`。
     *
     * Args:
     *     field: 出错时记录的字段路径。
     *     value: 待解析的时间文本。
     *     issues: 收集问题的列表。
     *
     * Returns:
     *     解析结果；格式非法时返回 null 并记录问题。
     */
    private fun clock(field: String, value: String, issues: MutableList<SettingsIssue>): LocalTime? {
        val parsed = try {
            LocalTime.parse(value, CLOCK)
        } catch (error: DateTimeParseException) {
            null
        }
        if (parsed == null || parsed.format(CLOCK) != value) {
            issues += SettingsIssue(field, "作息时间须为 HH:mm")
            return null
        }
        return parsed
    }

    /**
     * 严格解析 ISO 日期。
     *
     * Args:
     *     field: 出错时记录的字段路径。
     *     value: 待解析的日期文本。
     *     issues: 收集问题的列表。
     *
     * Returns:
     *     解析结果；日期不存在或格式非法时返回 null 并记录问题。
     */
    private fun ruleDate(field: String, value: String, issues: MutableList<SettingsIssue>): LocalDate? = try {
        LocalDate.parse(value)
    } catch (error: DateTimeParseException) {
        issues += SettingsIssue(field, "日期规则须包含有效起止日期")
        null
    }

    /** 已通过日期解析的规则，保留原始位置用于定位字段。 */
    private data class DatedRule(
        val index: Int,
        val start: LocalDate,
        val end: LocalDate,
        val name: String,
    )
}
