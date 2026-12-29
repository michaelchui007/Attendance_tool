package com.attendance.core.engine

import com.attendance.core.engine.model.DayOverride
import com.attendance.core.model.CalculationSettings
import com.attendance.core.model.EngineResult

/**
 * 一次计算请求：工作簿必须已复制到应用可读目录。
 *
 * @param paths 待统计的工作簿路径，顺序决定导出基准。
 * @param settings 系统配置，缺省为默认作息。
 * @param sourceChoices 按日期选定的来源内容标识。
 * @param overrides 用户已保存的每日修订，日期超出统计期间或未导入时引擎会拒绝。
 * @param progress 合并阶段进度回调。
 */
data class CalculationRequest(
    val paths: List<String>,
    val settings: CalculationSettings = CalculationSettings(),
    val sourceChoices: Map<String, String> = emptyMap(),
    val overrides: List<DayOverride> = emptyList(),
    val progress: MergeProgressListener? = null,
)

/**
 * 计算引擎契约。
 *
 * Kotlin 实现是移植目标；过渡期由应用模块内的 Python 实现通过同一契约提供结果，
 * 界面层只依赖本接口，不感知具体实现。
 */
interface CalculationEngine {
    suspend fun calculate(request: CalculationRequest): EngineResult
}
