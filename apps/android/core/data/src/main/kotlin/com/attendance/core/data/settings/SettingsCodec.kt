package com.attendance.core.data.settings

import com.attendance.core.model.CalculationSettings
import com.attendance.core.model.DateRule
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 系统配置的 JSON 编解码。
 *
 * 存储结构带版本号，字段名与桌面端一致，便于两端互相核对；同版本内追加的未知字段会被忽略。
 */
object SettingsCodec {
    /** 当前存储结构版本。 */
    const val VERSION: Int = 1

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /**
     * 把配置编码为带版本号的 JSON 文本。
     *
     * Args:
     *     settings: 已通过校验的系统配置。
     *
     * Returns:
     *     可直接持久化的 JSON 文本。
     */
    fun encode(settings: CalculationSettings): String =
        json.encodeToString(Envelope.serializer(), Envelope(VERSION, settings.toStored()))

    /**
     * 把 JSON 文本解码为系统配置。
     *
     * Args:
     *     text: 带版本号的配置 JSON。
     *
     * Returns:
     *     解码后的系统配置，内容是否有效由调用方校验。
     *
     * Throws:
     *     IllegalArgumentException: 文本无法解析、字段类型不符或版本不受支持。
     */
    fun decode(text: String): CalculationSettings {
        val envelope = json.decodeFromString(Envelope.serializer(), text)
        require(envelope.version == VERSION) { "不支持的系统配置版本：${envelope.version}" }
        return envelope.calculation.toModel()
    }

    /** 存储外壳，版本号用于后续迁移。 */
    @Serializable
    private data class Envelope(val version: Int, val calculation: StoredCalculation)

    /** 存储用的计算配置。 */
    @Serializable
    private data class StoredCalculation(
        val standardMinutes: Int,
        val workdayStart: String,
        val workdayEnd: String,
        val lunchStart: String? = null,
        val lunchEnd: String? = null,
        val dateRules: List<StoredDateRule> = emptyList(),
    )

    /** 存储用的日期规则。 */
    @Serializable
    private data class StoredDateRule(
        val id: String,
        val name: String,
        val startDate: String,
        val endDate: String,
        val workdayStart: String,
        val workdayEnd: String,
        val lunchStart: String? = null,
        val lunchEnd: String? = null,
    )

    private fun CalculationSettings.toStored(): StoredCalculation = StoredCalculation(
        standardMinutes = standardMinutes,
        workdayStart = workdayStart,
        workdayEnd = workdayEnd,
        lunchStart = lunchStart,
        lunchEnd = lunchEnd,
        dateRules = dateRules.map { it.toStored() },
    )

    private fun DateRule.toStored(): StoredDateRule = StoredDateRule(
        id = id,
        name = name,
        startDate = startDate,
        endDate = endDate,
        workdayStart = workdayStart,
        workdayEnd = workdayEnd,
        lunchStart = lunchStart,
        lunchEnd = lunchEnd,
    )

    private fun StoredCalculation.toModel(): CalculationSettings = CalculationSettings(
        standardMinutes = standardMinutes,
        workdayStart = workdayStart,
        workdayEnd = workdayEnd,
        lunchStart = lunchStart,
        lunchEnd = lunchEnd,
        dateRules = dateRules.map { it.toModel() },
    )

    private fun StoredDateRule.toModel(): DateRule = DateRule(
        id = id,
        name = name,
        startDate = startDate,
        endDate = endDate,
        workdayStart = workdayStart,
        workdayEnd = workdayEnd,
        lunchStart = lunchStart,
        lunchEnd = lunchEnd,
    )
}
