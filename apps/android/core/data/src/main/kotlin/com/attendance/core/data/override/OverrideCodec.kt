package com.attendance.core.data.override

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** 人工修订的 JSON 编解码。 */
object OverrideCodec {
    /** 当前存储结构版本。 */
    const val VERSION: Int = 1

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** 把按员工隔离的修订编码为带版本号的 JSON。 */
    fun encode(overrides: Map<String, List<StoredDayOverride>>): String =
        json.encodeToString(Envelope.serializer(), Envelope(VERSION, overrides))

    /**
     * 解码已保存内容。
     *
     * Throws:
     *     IllegalArgumentException: 内容无法解析、版本不支持或员工键为空。
     */
    fun decode(text: String): Map<String, List<StoredDayOverride>> {
        val envelope = json.decodeFromString(Envelope.serializer(), text)
        require(envelope.version == VERSION) { "不支持的人工修订版本：${envelope.version}" }
        require(envelope.employees.keys.all { it.isNotBlank() }) { "人工修订包含空的员工标识" }
        return envelope.employees
    }

    @Serializable
    private data class Envelope(
        val version: Int,
        val employees: Map<String, List<StoredDayOverride>>,
    )
}
