package com.attendance.core.engine

import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.model.EngineResult

/** 读取单个工作簿并解析为考勤来源，由 Excel 模块实现。 */
interface SourceReader {
    fun read(path: String): AttendanceSource

    /**
     * 返回工作簿的稳定内容标识，完整 SHA-256 十六进制或至少前 16 位均可。
     *
     * 默认实现故意失败，避免读取器遗漏内容标识时退化为路径或原始文件哈希，
     * 从而把“写入便携配置后的同一报表”误判成另一份来源。
     */
    fun identity(path: String): String =
        throw UnsupportedOperationException("来源读取器未提供内容标识：$path")
}

/**
 * 纯 Kotlin 计算引擎。
 *
 * 便携配置在后续切片移植；多文件读取、合并和来源冲突选择由 SourceMerger 负责。
 */
class KotlinCalculationEngine(
    reader: SourceReader,
    cache: SourceCache = SourceCache(),
) : CalculationEngine {
    private val merger = SourceMerger(reader, cache)

    override suspend fun calculate(request: CalculationRequest): EngineResult {
        val source = merger.merge(request.paths, request.sourceChoices, request.progress).source
        val settings = Schedules.normalize(request.settings)
        val calendar = HolidayCalendar.forPeriod(source.startDate, source.endDate)
        return calculateAttendance(source, calendar, settings, request.overrides).toEngineResult()
    }
}
