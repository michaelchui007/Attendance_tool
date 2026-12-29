package com.attendance.core.excel

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** 工作表单元格取值，类型与 openpyxl 读取结果对应。 */
sealed class CellValue {
    data class Text(val value: String) : CellValue()
    data class Number(val value: Double) : CellValue()
    data class Bool(val value: Boolean) : CellValue()
    data class DateTime(val value: LocalDateTime) : CellValue()
    data class Date(val value: LocalDate) : CellValue()
    data class Time(val value: LocalTime) : CellValue()
}

private val DATETIME_TEXT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val TIME_TEXT: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")

/** 等价于 Python 的 str(value or "")，空值、零和假值返回空串。 */
internal fun cellText(value: CellValue?): String = when (value) {
    null -> ""
    is CellValue.Text -> value.value
    is CellValue.Number -> if (value.value == 0.0) "" else numberText(value.value)
    is CellValue.Bool -> if (value.value) "True" else ""
    is CellValue.DateTime -> value.value.format(DATETIME_TEXT)
    is CellValue.Date -> value.value.toString()
    is CellValue.Time -> value.value.format(TIME_TEXT)
}

/** 等价于 Python 的 bool(value)，用于判断单元格是否有内容。 */
internal fun isTruthy(value: CellValue?): Boolean = when (value) {
    null -> false
    is CellValue.Text -> value.value.isNotEmpty()
    is CellValue.Number -> value.value != 0.0
    is CellValue.Bool -> value.value
    is CellValue.DateTime, is CellValue.Date, is CellValue.Time -> true
}

private fun numberText(value: Double): String =
    if (value % 1.0 == 0.0 && kotlin.math.abs(value) < 1e15) "${value.toLong()}.0" else value.toString()
