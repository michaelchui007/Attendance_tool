package com.attendance.core.model

/** 单日或日期段的作息覆盖，字段与桌面端、Python 引擎保持一致。 */
data class DateRule(
    val id: String,
    val name: String,
    val startDate: String,
    val endDate: String,
    val workdayStart: String,
    val workdayEnd: String,
    val lunchStart: String?,
    val lunchEnd: String?,
)

/**
 * 系统配置。默认值与 Python 引擎的默认作息一致，改动这里必须同步引擎与桌面端。
 */
data class CalculationSettings(
    val standardMinutes: Int = 480,
    val workdayStart: String = "09:00",
    val workdayEnd: String = "18:30",
    val lunchStart: String? = "12:00",
    val lunchEnd: String? = "13:30",
    val dateRules: List<DateRule> = emptyList(),
)
