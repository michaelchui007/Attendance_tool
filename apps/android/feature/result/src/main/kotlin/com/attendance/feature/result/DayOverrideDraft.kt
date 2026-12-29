package com.attendance.feature.result

import com.attendance.core.engine.Schedules
import com.attendance.core.engine.model.DayOverride
import com.attendance.core.engine.model.ScheduleInput
import com.attendance.core.engine.resolveWorkDate
import com.attendance.core.model.DayResult
import java.time.DateTimeException
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 单日修订草稿。
 *
 * 草稿保留用户输入的原始文本，只有通过校验后才转换为引擎修订，
 * 因此非法输入不会覆盖已生效的结果。
 */
data class DayOverrideDraft(
    val workDate: String,
    val firstCheckInText: String = "",
    val lastCheckOutText: String = "",
    val timesEdited: Boolean = false,
    val resetTimes: Boolean = false,
    val manualCompensatoryLeave: Boolean = false,
    val compensatoryLeaveMinutesText: String = "",
    val manualNetExtra: Boolean = false,
    val netExtraHoursText: String = "",
    val reason: String = "",
    val customSchedule: Boolean = false,
    val workdayStart: String = "",
    val workdayEnd: String = "",
    val lunchStart: String = "",
    val lunchEnd: String = "",
) {

    /** 是否产生实际修订；未改动的日期不应提交给引擎。 */
    val isEffective: Boolean
        get() = timesEdited || resetTimes || manualCompensatoryLeave || manualNetExtra || customSchedule

    /** 上班时间字段的独立错误，供输入框就地展示。 */
    val firstCheckInProblem: String?
        get() = if (timesEdited && !resetTimes) timeProblem(firstCheckInText, "上班") else null

    /** 下班时间字段的独立错误，供输入框就地展示。 */
    val lastCheckOutProblem: String?
        get() = if (timesEdited && !resetTimes) timeProblem(lastCheckOutText, "下班") else null

    /** 返回校验错误文案，通过校验时返回 null。 */
    fun validate(): String? {
        val date = parseDate(workDate) ?: return "修订日期无效。"
        if (timesEdited && !resetTimes) {
            val first = parseDateTimeText(firstCheckInText)
            val last = parseDateTimeText(lastCheckOutText)
            firstCheckInProblem?.let { return it }
            lastCheckOutProblem?.let { return it }
            if (first != null && last != null && !last.isAfter(first)) {
                return "下班时间必须晚于上班时间。"
            }
        }
        if (manualCompensatoryLeave && parseManualMinutes(compensatoryLeaveMinutesText) == null) {
            return "手动调休扣减须为 0～1440 的整数分钟。"
        }
        if (manualNetExtra && signedHoursToMinutes(netExtraHoursText) == null) {
            return "人工最终净剩须为 -24～24 小时，并精确到分钟。"
        }
        if (customSchedule) {
            return try {
                Schedules.validateSchedule(scheduleInput())
                null
            } catch (error: IllegalArgumentException) {
                error.message ?: "当日作息无效。"
            }
        }
        return null
    }

    /** 转换为引擎修订；未产生实际修订或日期非法时返回 null。 */
    fun toOverride(): DayOverride? {
        if (!isEffective) return null
        val date = parseDate(workDate) ?: return null
        val timesActive = timesEdited && !resetTimes
        val reasonText = reason.trim().ifEmpty { null }
        return DayOverride(
            workDate = date,
            hasTimes = timesActive,
            firstCheckIn = if (timesActive) parseDateTimeText(firstCheckInText) else null,
            lastCheckOut = if (timesActive) parseDateTimeText(lastCheckOutText) else null,
            resetTimes = resetTimes,
            compensatoryLeaveMinutes = if (manualCompensatoryLeave) {
                parseManualMinutes(compensatoryLeaveMinutesText)
            } else {
                null
            },
            leaveReason = reasonText,
            balanceAdjustmentMinutes = if (manualNetExtra) signedHoursToMinutes(netExtraHoursText) else null,
            balanceAdjustmentReason = if (manualNetExtra) reasonText else null,
            schedule = if (customSchedule) scheduleInput() else null,
        )
    }

    /** 当日作息输入，午休留空表示无午休。 */
    private fun scheduleInput(): ScheduleInput = ScheduleInput(
        workdayStart = workdayStart.trim(),
        workdayEnd = workdayEnd.trim(),
        lunchStart = lunchStart.trim().ifEmpty { null },
        lunchEnd = lunchEnd.trim().ifEmpty { null },
    )

    /** 校验单个时间字段；留空表示明确保留缺卡。 */
    private fun timeProblem(text: String, label: String): String? {
        if (text.isBlank()) return null
        val stamp = parseDateTimeText(text)
            ?: return "请输入有效的${label}日期时间，例如 2026/12/08 9:00。"
        val date = parseDate(workDate) ?: return "修订日期无效。"
        if (resolveWorkDate(stamp) != date) {
            return "时间须在当天 04:00 至次日 04:00 前；请到对应日期修订。"
        }
        return null
    }

    /**
     * 开启或关闭人工最终净剩。
     *
     * 首次开启时默认填入 0，避免用户仅切换模式就立即得到空值校验错误。
     */
    fun withManualNetExtra(enabled: Boolean): DayOverrideDraft = if (enabled) {
        copy(
            manualNetExtra = true,
            netExtraHoursText = netExtraHoursText.ifBlank { "0" },
        )
    } else {
        copy(manualNetExtra = false)
    }

    /**
     * 开启或关闭手动调休扣减。
     *
     * 首次开启时保留草稿里预填的自动扣减；没有预填值时使用 0。
     */
    fun withManualCompensatoryLeave(enabled: Boolean): DayOverrideDraft = if (enabled) {
        copy(
            manualCompensatoryLeave = true,
            compensatoryLeaveMinutesText = compensatoryLeaveMinutesText.ifBlank { "0" },
        )
    } else {
        copy(manualCompensatoryLeave = false)
    }

    /**
     * 开启或关闭单日作息覆盖。
     *
     * 开启时用系统默认作息预填空白字段，避免从空输入开始填写。
     */
    fun withCustomSchedule(enabled: Boolean, base: ScheduleInput?): DayOverrideDraft {
        if (!enabled) return copy(customSchedule = false)
        val filled = if (workdayStart.isBlank() && base != null) {
            copy(
                workdayStart = base.workdayStart,
                workdayEnd = base.workdayEnd,
                lunchStart = base.lunchStart.orEmpty(),
                lunchEnd = base.lunchEnd.orEmpty(),
            )
        } else {
            this
        }
        return filled.copy(customSchedule = true)
    }

    companion object {

        private val DATE_TIME_PATTERN =
            Regex("""^(\d{4})([-/])(\d{1,2})\2(\d{1,2})[T\s]+(\d{1,2}):(\d{2})$""")

        private val SIGNED_HOURS_PATTERN = Regex("""^([+-]?)(\d+(?:\.\d*)?|\.\d+)$""")

        private val DISPLAY_DATE_TIME: DateTimeFormatter =
            DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm")

        /** 按当天结果生成初始草稿，时间文本直接来自结果快照。 */
        fun of(day: DayResult): DayOverrideDraft = DayOverrideDraft(
            workDate = day.workDate,
            firstCheckInText = displayDateTime(day.firstCheckIn),
            lastCheckOutText = displayDateTime(day.lastCheckOut),
            compensatoryLeaveMinutesText = day.compensatoryLeaveMinutes?.toString().orEmpty(),
        )

        /**
         * 按已保存修订生成草稿，避免再次编辑时丢失原有手动扣减、净剩或作息。
         *
         * Args:
         *     day: 当前结果中的当天数据。
         *     override: 已持久化并参与当前结果的修订。
         *
         * Returns:
         *     可继续编辑且保留全部已生效字段的草稿。
         */
        fun fromOverride(day: DayResult, override: DayOverride): DayOverrideDraft = DayOverrideDraft(
            workDate = override.workDate.toString(),
            firstCheckInText = if (override.hasTimes) {
                displayDateTime(override.firstCheckIn?.toString())
            } else {
                displayDateTime(day.firstCheckIn)
            },
            lastCheckOutText = if (override.hasTimes) {
                displayDateTime(override.lastCheckOut?.toString())
            } else {
                displayDateTime(day.lastCheckOut)
            },
            timesEdited = override.hasTimes,
            resetTimes = override.resetTimes,
            manualCompensatoryLeave = override.compensatoryLeaveMinutes != null,
            compensatoryLeaveMinutesText = override.compensatoryLeaveMinutes?.toString().orEmpty(),
            manualNetExtra = override.balanceAdjustmentMinutes != null,
            netExtraHoursText = override.balanceAdjustmentMinutes?.let(::minutesToHoursText).orEmpty(),
            reason = sequenceOf(override.leaveReason, override.balanceAdjustmentReason)
                .filterNotNull().firstOrNull { it.isNotBlank() }.orEmpty(),
            customSchedule = override.schedule != null,
            workdayStart = override.schedule?.workdayStart.orEmpty(),
            workdayEnd = override.schedule?.workdayEnd.orEmpty(),
            lunchStart = override.schedule?.lunchStart.orEmpty(),
            lunchEnd = override.schedule?.lunchEnd.orEmpty(),
        )

        /** 输入框使用的易读格式，存储仍保持 ISO 文本。 */
        fun displayDateTime(stamp: String?): String {
            if (stamp.isNullOrBlank()) return ""
            return stamp.take(16).replace('T', ' ').replace('-', '/')
        }

        /** 解析用户输入的日期时间，非法输入返回 null。 */
        fun parseDateTimeText(text: String): LocalDateTime? {
            val match = DATE_TIME_PATTERN.matchEntire(text.trim()) ?: return null
            return try {
                LocalDateTime.of(
                    match.groupValues[1].toInt(),
                    match.groupValues[3].toInt(),
                    match.groupValues[4].toInt(),
                    match.groupValues[5].toInt(),
                    match.groupValues[6].toInt(),
                )
            } catch (error: DateTimeException) {
                null
            }
        }

        /** 把合法输入转换为统一展示格式，非法输入返回 null。 */
        fun normalizeDateTimeText(text: String): String? =
            parseDateTimeText(text)?.format(DISPLAY_DATE_TIME)

        /** 把整数分钟转换为可再次解析的小时文本。 */
        private fun minutesToHoursText(minutes: Int): String {
            val value = minutes / 60.0
            return if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()
        }

        /**
         * 把带符号的小时文本转换为整数分钟。
         *
         * 超过分钟精度或超出 24 小时范围时返回 null，不静默截断。
         */
        fun signedHoursToMinutes(text: String): Int? {
            val trimmed = text.trim().replace('−', '-')
            val match = SIGNED_HOURS_PATTERN.matchEntire(trimmed) ?: return null
            val negative = match.groupValues[1] == "-"
            val hours = match.groupValues[2].toDoubleOrNull() ?: return null
            if (!hours.isFinite()) return null
            val minutes = abs(hours) * 60
            val rounded = minutes.roundToInt()
            if (abs(minutes - rounded) > 1e-7) return null
            if (rounded > 1440) return null
            return if (negative) -rounded else rounded
        }

        /** 严格解析手动调休扣减，只接受 0～1440 的整数分钟。 */
        fun parseManualMinutes(text: String): Int? {
            val trimmed = text.trim()
            if (!trimmed.all(Char::isDigit) || trimmed.isEmpty()) return null
            val minutes = trimmed.toIntOrNull() ?: return null
            return minutes.takeIf { it in 0..1440 }
        }

        private fun parseDate(value: String): LocalDate? = try {
            LocalDate.parse(value)
        } catch (error: DateTimeException) {
            null
        }
    }
}
