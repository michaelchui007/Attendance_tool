package com.attendance.core.engine

import com.attendance.core.model.CalculationSettings
import com.attendance.core.model.EngineResult

/** 一次计算请求：工作簿必须已复制到应用可读目录。 */
data class CalculationRequest(
    val paths: List<String>,
    val settings: CalculationSettings = CalculationSettings(),
    val sourceChoices: Map<String, String> = emptyMap(),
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
