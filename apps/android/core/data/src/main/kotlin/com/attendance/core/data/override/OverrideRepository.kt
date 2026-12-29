package com.attendance.core.data.override

import kotlinx.coroutines.flow.Flow

/** 人工修订仓库，按员工键隔离。 */
interface OverrideRepository {
    /** 持续输出指定员工的全部修订。 */
    fun observe(employeeKey: String): Flow<OverrideSnapshot>

    /** 用给定列表替换指定员工的全部修订。 */
    suspend fun replace(employeeKey: String, overrides: List<StoredDayOverride>)

    /** 新增或替换指定日期的修订。 */
    suspend fun upsert(employeeKey: String, override: StoredDayOverride)

    /** 删除指定日期的修订。 */
    suspend fun remove(employeeKey: String, workDate: String)

    /** 清空指定员工的全部修订。 */
    suspend fun clear(employeeKey: String)
}
