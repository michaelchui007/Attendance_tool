package com.attendance.core.data.override

import kotlinx.serialization.Serializable

/** 单日作息覆盖的持久化结构。 */
@Serializable
data class StoredSchedule(
    val workdayStart: String,
    val workdayEnd: String,
    val lunchStart: String? = null,
    val lunchEnd: String? = null,
)

/**
 * 单日人工修订的持久化结构。
 *
 * 日期时间使用 ISO 文本，避免数据层依赖引擎的 `LocalDateTime` 类型。
 */
@Serializable
data class StoredDayOverride(
    val workDate: String,
    val hasTimes: Boolean = false,
    val firstCheckIn: String? = null,
    val lastCheckOut: String? = null,
    val resetTimes: Boolean = false,
    val compensatoryLeaveMinutes: Int? = null,
    val leaveReason: String? = null,
    val balanceAdjustmentMinutes: Int? = null,
    val balanceAdjustmentReason: String? = null,
    val schedule: StoredSchedule? = null,
)

/** 某位员工的修订读取结果。 */
data class OverrideSnapshot(
    val overrides: List<StoredDayOverride>,
    val loadError: String? = null,
)
