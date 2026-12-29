package com.attendance.core.engine

import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.model.EngineResult

/** 读取单个工作簿并解析为考勤来源，由 Excel 模块实现。 */
interface SourceReader {
    fun read(path: String): AttendanceSource
}

/**
 * 纯 Kotlin 计算引擎。
 *
 * 多文件合并与便携配置在后续切片移植，当前只接受单个报表。
 */
class KotlinCalculationEngine(private val reader: SourceReader) : CalculationEngine {
    override suspend fun calculate(request: CalculationRequest): EngineResult {
        require(request.paths.isNotEmpty()) { "请至少选择一个 Excel 报表" }
        require(request.paths.size == 1) { "多文件合并尚未移植，暂只支持单个报表" }
        val source = reader.read(request.paths.first())
        val settings = Schedules.normalize(request.settings)
        val calendar = HolidayCalendar.forPeriod(source.startDate, source.endDate)
        return calculateAttendance(source, calendar, settings).toEngineResult()
    }
}
