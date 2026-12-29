package com.attendance.core.data.settings

/**
 * 单条配置问题，供设置页定位到具体输入项。
 *
 * @param field 出错字段路径，例如 `dateRules[1].workdayEnd`。
 * @param message 可直接展示的中文说明，文案与计算引擎一致。
 */
data class SettingsIssue(val field: String, val message: String)
