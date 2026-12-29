package com.attendance.core.engine

import com.attendance.core.engine.model.DayType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate

/** 节假日数据不可用且内置数据也不覆盖该年份。 */
class HolidayDataUnavailableException(message: String) : RuntimeException(message)

@Serializable
private data class BuiltinData(
    val source: String = "",
    val holidays: Map<String, String> = emptyMap(),
    val workdays: Map<String, String> = emptyMap(),
)

/**
 * 内置节假日数据，规则与 chinese-calendar 一致：
 * 工作日 = 调休上班日，或非节假日且周一至周五。
 */
class BuiltinHolidays(
    private val holidays: Map<LocalDate, String>,
    private val workdays: Map<LocalDate, String>,
) {
    private val minYear = holidays.keys.minOf { it.year }
    private val maxYear = holidays.keys.maxOf { it.year }

    fun supportsYear(year: Int): Boolean = year in minYear..maxYear

    fun isWorkday(date: LocalDate): Boolean =
        date in workdays || (date.dayOfWeek.value <= 5 && date !in holidays)

    /** 返回是否为法定节假日及其名称，普通日期名称为空。 */
    fun holidayDetail(date: LocalDate): Pair<Boolean, String?> = when {
        date in holidays -> true to holidays[date]
        date in workdays -> false to workdays[date]
        else -> false to null
    }

    companion object {
        fun load(): BuiltinHolidays {
            val stream = BuiltinHolidays::class.java.getResourceAsStream("/holidays/builtin.json")
                ?: error("缺少内置节假日资源")
            val data = stream.use { Json.decodeFromString(BuiltinData.serializer(), it.readBytes().decodeToString()) }
            return BuiltinHolidays(
                data.holidays.mapKeys { LocalDate.parse(it.key) },
                data.workdays.mapKeys { LocalDate.parse(it.key) },
            )
        }
    }
}

/** 按内置数据判定日期类型，行为与 Python 引擎的 classify_day 一致。 */
fun classifyDay(date: LocalDate, builtin: BuiltinHolidays): DayType {
    require(builtin.supportsYear(date.year)) { "内置节假日数据不支持 ${date.year} 年" }
    if (builtin.isWorkday(date)) {
        return if (date.dayOfWeek.value >= 6) DayType.MAKEUP_WORKDAY else DayType.NORMAL_WORKDAY
    }
    if (date.dayOfWeek.value >= 6) {
        val (holiday, name) = builtin.holidayDetail(date)
        return if (holiday && name != null) DayType.STATUTORY_HOLIDAY else DayType.ORDINARY_WEEKEND
    }
    return DayType.STATUTORY_HOLIDAY
}

/** 单日节假日覆盖。 */
data class HolidayOverride(val name: String, val isOffDay: Boolean)

/** 年度数据来源说明。 */
data class YearSource(val year: Int, val source: String)

/**
 * 工作日历。离线模式下不联网，仅使用内置数据；
 * 与 Python 引擎 allow_online=False 的行为一致。
 */
class HolidayCalendar(
    private val builtin: BuiltinHolidays,
    val overrides: Map<LocalDate, HolidayOverride> = emptyMap(),
    val onlineYears: Set<Int> = emptySet(),
    val yearSources: List<YearSource> = emptyList(),
    val warnings: List<String> = emptyList(),
) {
    fun classifyDay(date: LocalDate): DayType {
        val override = overrides[date]
        if (override != null) {
            return if (override.isOffDay) DayType.STATUTORY_HOLIDAY else DayType.MAKEUP_WORKDAY
        }
        if (date.year in onlineYears) {
            return if (date.dayOfWeek.value >= 6) DayType.ORDINARY_WEEKEND else DayType.NORMAL_WORKDAY
        }
        return classifyDay(date, builtin)
    }

    companion object {
        /** 构建覆盖统计期间的离线日历，内置数据不支持的年份直接报错。 */
        fun forPeriod(start: LocalDate, end: LocalDate, builtin: BuiltinHolidays = BuiltinHolidays.load()): HolidayCalendar {
            val targetYears = (start.year..end.year).toList()
            val sources = mutableListOf<YearSource>()
            val warnings = mutableListOf<String>()
            for (year in targetYears) {
                if (builtin.supportsYear(year)) {
                    sources += YearSource(year, "builtin")
                    warnings += "$year 年在线节假日数据不可用，已使用内置数据"
                } else {
                    throw HolidayDataUnavailableException(
                        "无法获取 $year 年节假日安排，且内置节假日库不支持该年份。请检查网络后重试。")
                }
            }
            return HolidayCalendar(builtin, yearSources = sources, warnings = warnings)
        }
    }
}
