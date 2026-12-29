package com.attendance.feature.result

import com.attendance.core.designsystem.formatDuration
import com.attendance.core.designsystem.formatMoney as formatCurrency
import kotlin.math.abs

/**
 * 结果页展示格式。
 *
 * 文案口径与桌面端保持一致：未知值必须显示为“未计算”或“待核对”，
 * 不能用 0 代替，避免把尚未核对的调休误读成零扣减。
 * 紧凑时长与金额复用设计系统的格式化函数，避免各模块各写一套。
 */
object ResultFormatter {

    /** 未知分钟数的默认文案。 */
    const val UNKNOWN: String = "未计算"

    /** 需要人工核对时的文案。 */
    const val PENDING_REVIEW: String = "待核对"

    /** 完整中文时长，例如 8 小时 30 分钟。 */
    fun formatMinutes(value: Int?): String {
        if (value == null) return UNKNOWN
        val sign = if (value < 0) "-" else ""
        val absolute = abs(value)
        return sign + (absolute / 60) + "小时" + (absolute % 60).toString().padStart(2, '0') + "分钟"
    }

    /** 表格使用的紧凑时长，例如 8h、8h 30m；未知值显示调用方指定的文案。 */
    fun compactMinutes(value: Int?, unknown: String = UNKNOWN): String =
        if (value == null) unknown else formatDuration(value)

    /** 打卡时间只保留时分，缺卡返回占位文案。 */
    fun formatClock(stamp: String?): String {
        if (stamp.isNullOrBlank()) return "缺卡"
        val index = stamp.indexOf('T')
        if (index < 0 || stamp.length < index + 6) return stamp
        return stamp.substring(index + 1, index + 6)
    }

    /** 判断打卡是否落在考勤日的次日，用于提示跨日下班。 */
    fun isNextDay(stamp: String?, workDate: String): Boolean {
        if (stamp.isNullOrBlank()) return false
        val date = stamp.substringBefore('T')
        return date.isNotEmpty() && date != workDate
    }

    /** 金额展示，餐补以元为单位。 */
    fun formatMoney(amount: Int): String = formatCurrency(amount)
}
