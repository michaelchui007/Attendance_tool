package com.attendance.feature.result

import com.attendance.core.engine.model.CalculationStatus
import com.attendance.core.engine.model.ScheduleInput
import com.attendance.core.model.DayResult
import com.attendance.core.model.EngineResult

/** 每日明细筛选项，口径与桌面端一致。 */
enum class DayFilter(val label: String) {
    ALL("全部"),
    ATTENTION("待处理"),
    LEAVE("有调休"),
    EDITED("已修订"),
    MISSING("未导入"),
    CONFLICT("来源冲突"),
}

/** 结果页意图，界面只负责转发，不直接修改数据。 */
sealed interface ResultIntent {

    /** 切换每日明细筛选。 */
    data class FilterSelected(val filter: DayFilter) : ResultIntent

    /** 选中某个日期。 */
    data class DaySelected(val workDate: String) : ResultIntent

    /** 进入编辑态。 */
    data object EditStarted : ResultIntent

    /** 放弃全部草稿并退出编辑态。 */
    data object EditCancelled : ResultIntent

    /** 更新某个日期的草稿。 */
    data class DraftUpdated(val draft: DayOverrideDraft) : ResultIntent

    /** 校验草稿并提交重算。 */
    data object SaveRequested : ResultIntent

    /** 关闭错误提示。 */
    data object ErrorDismissed : ResultIntent

    /** 关闭提示信息。 */
    data object NoticeDismissed : ResultIntent
}

/**
 * 结果页状态。
 *
 * 结果快照、筛选、选中日期与草稿相互独立，草稿未保存前不会影响已展示的结果。
 */
data class ResultUiState(
    val result: EngineResult? = null,
    val filter: DayFilter = DayFilter.ALL,
    val selectedDate: String? = null,
    val editing: Boolean = false,
    val draft: DayOverrideDraft? = null,
    val dirtyCount: Int = 0,
    val editedDates: Set<String> = emptySet(),
    val recalculating: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    /** 系统默认作息，用于在开启单日作息覆盖时预填输入框。 */
    val defaultSchedule: ScheduleInput? = null,
) {

    /** 本次统计的全部日期。 */
    val days: List<DayResult> get() = result?.days.orEmpty()

    /** 当前筛选下可见的日期。 */
    val visibleDays: List<DayResult> get() = days.filter(::matches)

    /** 当前选中的日期。 */
    val selectedDay: DayResult? get() = days.firstOrNull { it.workDate == selectedDate }

    /** 仍需用户处理的日期数。 */
    val attentionCount: Int get() = days.count { it.needsAttention }

    /** 是否存在未保存的草稿。 */
    val hasDrafts: Boolean get() = dirtyCount > 0

    private fun matches(day: DayResult): Boolean = when (filter) {
        DayFilter.ALL -> true
        DayFilter.ATTENTION -> day.needsAttention
        DayFilter.LEAVE ->
            (day.leaveRequestedMinutes ?: 0) > 0 || (day.compensatoryLeaveMinutes ?: 0) > 0
        DayFilter.EDITED -> day.workDate in editedDates || day.resolutionStatus == RESOLVED
        DayFilter.MISSING -> !day.covered
        DayFilter.CONFLICT -> day.status == CalculationStatus.SOURCE_CONFLICT.label
    }

    companion object {

        /** 引擎标记为已处理的状态值。 */
        internal const val RESOLVED: String = "resolved"

        /**
         * 状态徽标文案。
         *
         * 待处理日期优先展示原始异常事实，已处理的日期不再制造告警，
         * 休息日没有记录时也不提示缺卡。
         */
        fun statusLabel(day: DayResult): String = when {
            !day.covered -> "未导入"
            day.resolutionStatus == RESOLVED -> "已处理"
            day.needsAttention ->
                if (day.status == CalculationStatus.SUCCESS.label) "调休信息待核对" else day.status
            day.requiredStandardMinutes == 0 -> "休息日"
            else -> "正常"
        }
    }
}
