package com.attendance.core.data.settings

import com.attendance.core.model.CalculationSettings
import kotlinx.coroutines.flow.Flow

/**
 * 一次配置读取结果。
 *
 * @param settings 可用的系统配置；已保存内容无法读取时为默认值。
 * @param loadError 已保存内容无法读取时的提示，读取正常时为 null。
 */
data class SettingsSnapshot(
    val settings: CalculationSettings,
    val loadError: String? = null,
)

/** 系统配置仓库。 */
interface SettingsRepository {
    /** 持续输出已保存的配置；首次保存前输出默认值。 */
    val settings: Flow<SettingsSnapshot>

    /**
     * 保存配置。
     *
     * Args:
     *     settings: 已通过校验的系统配置。
     *
     * Throws:
     *     IllegalArgumentException: 配置未通过校验，原有内容保持不变。
     */
    suspend fun update(settings: CalculationSettings)

    /** 清除已保存内容，恢复默认配置。 */
    suspend fun reset()
}
