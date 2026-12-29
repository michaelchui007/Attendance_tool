package com.attendance.core.designsystem

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.math.abs

private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

/**
 * 把分钟数格式化为紧凑工时文本。
 *
 * Args:
 *     minutes: 工时分钟数，未知时为空。
 *
 * Returns:
 *     例如 `10h 24m`、`-5h 25m`、`0h`；未知值返回“未计算”。
 */
fun formatDuration(minutes: Int?): String {
    if (minutes == null) return "未计算"
    val absolute = abs(minutes)
    val sign = if (minutes < 0) "-" else ""
    val hours = absolute / 60
    val remainder = absolute % 60
    return if (remainder == 0) "$sign${hours}h" else "$sign${hours}h ${remainder}m"
}

/**
 * 把金额格式化为人民币文本。
 *
 * Args:
 *     amount: 金额，单位为元。
 *
 * Returns:
 *     例如 `¥50` 或 `-¥50`。
 */
fun formatMoney(amount: Int): String = if (amount < 0) "-¥${abs(amount)}" else "¥$amount"

/**
 * 把日期时间格式化为分钟级时钟文本。
 *
 * Args:
 *     value: 日期时间，未知时为空。
 *
 * Returns:
 *     `HH:mm`；未知值返回 `--`。
 */
fun formatClock(value: LocalDateTime?): String = value?.format(CLOCK) ?: "--"
