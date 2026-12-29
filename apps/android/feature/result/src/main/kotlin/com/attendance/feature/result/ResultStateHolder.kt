package com.attendance.feature.result

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.attendance.core.engine.model.DayOverride
import com.attendance.core.engine.model.ScheduleInput
import com.attendance.core.model.EngineResult

/**
 * 修订提交回调。
 *
 * 校验通过后把全部修订交给调用方重新计算，界面层不感知引擎实现。
 */
fun interface OverrideSubmitter {
    fun submit(overrides: List<DayOverride>)
}

/**
 * 结果页状态持有者。
 *
 * 草稿与已生效修订分开保存：校验失败或重算失败时草稿保留，
 * 只有重算成功才把草稿提升为已生效修订。
 */
class ResultStateHolder(
    result: EngineResult? = null,
    private val submitter: OverrideSubmitter? = null,
    defaultSchedule: ScheduleInput? = null,
    initialOverrides: List<DayOverride> = emptyList(),
) {

    /** 当前界面状态，Compose 读取后会在变更时重组。 */
    var state: ResultUiState by mutableStateOf(ResultUiState(defaultSchedule = defaultSchedule))
        private set

    /** 已生效的修订，重算成功后由草稿提升而来。 */
    private var applied: Map<String, DayOverrideDraft> = emptyMap()

    /** 尚未保存的草稿。 */
    private var drafts: Map<String, DayOverrideDraft> = emptyMap()

    /** 已提交给重算回调的草稿快照，回调成功前不得被后续编辑覆盖。 */
    private var pendingSubmission: Map<String, DayOverrideDraft>? = null

    init {
        if (result != null) setResult(result)
        applyInitialOverrides(result, initialOverrides)
    }

    /**
     * 替换结果快照但不提交草稿，用于导入或重新统计后刷新结果。
     *
     * 员工或统计期间变化时清空旧修订；同一结果身份下保留仍在结果中的草稿，
     * 并移除已经不在覆盖日期内的已生效修订。
     */
    fun setResult(result: EngineResult?) {
        val previous = state.result
        val resetSession = result == null || previous == null || !sameIdentity(previous, result)
        // 应用层可能先刷新结果、随后才调用重算成功回调；同一会话内必须保留提交快照。
        val preservePending = state.recalculating && !resetSession
        if (resetSession) {
            applied = emptyMap()
            drafts = emptyMap()
        }
        val dates = result?.days?.mapTo(mutableSetOf()) { it.workDate }.orEmpty()
        val coveredDates = result?.days?.filter { it.covered }?.mapTo(mutableSetOf()) { it.workDate }
            .orEmpty()
        applied = applied.filterKeys { it in coveredDates }
        drafts = drafts.filterKeys { it in dates }
        if (!preservePending) pendingSubmission = null
        val base = if (resetSession) {
            state.copy(
                filter = DayFilter.ALL,
                detailsExpanded = true,
                editing = false,
                dirtyCount = 0,
                editedDates = emptySet(),
                recalculating = false,
                notice = null,
            )
        } else {
            state.copy(
                dirtyCount = drafts.size,
                editedDates = appliedDates(),
                recalculating = preservePending,
            )
        }
        replaceResult(result, base)
    }

    /** 更新系统默认作息，用于预填单日作息覆盖。 */
    fun setDefaultSchedule(schedule: ScheduleInput?) {
        val draft = state.draft
        val refreshed = if (draft?.customSchedule == true) {
            draft.withCustomSchedule(true, schedule)
        } else {
            draft
        }
        if (draft != null && refreshed != null &&
            drafts[draft.workDate] == draft && refreshed != draft
        ) {
            drafts = drafts + (draft.workDate to refreshed)
        }
        state = state.copy(defaultSchedule = schedule, draft = refreshed)
    }

    /** 重算成功后提交草稿并刷新结果。 */
    fun onRecalculated(result: EngineResult) {
        val submitted = pendingSubmission ?: return
        pendingSubmission = null
        val current = state.result
        if (current != null && !sameIdentity(current, result)) {
            state = state.copy(
                recalculating = false,
                error = "重算结果与当前统计对象不一致，已忽略本次结果。",
            )
            return
        }
        val dates = result.days.mapTo(mutableSetOf()) { it.workDate }
        val coveredDates = result.days.filter { it.covered }.mapTo(mutableSetOf()) { it.workDate }
        applied = (applied + submitted).filterValues { it.isEffective }
            .filterKeys { it in coveredDates }
        // 重算期间若仍有编辑，只保留与提交快照不同的草稿，避免把未参与计算的内容标成已保存。
        drafts = drafts.filter { (workDate, draft) -> submitted[workDate] != draft }
            .filterKeys { it in dates }
        state = state.copy(
            editedDates = appliedDates(),
            dirtyCount = drafts.size,
            editing = drafts.isNotEmpty(),
            recalculating = false,
        )
        replaceResult(result, state)
        state = state.copy(
            notice = if (drafts.isEmpty()) {
                "修改已保存，结果已更新。"
            } else {
                "本次修改已保存；重算期间新增的修改仍待保存。"
            },
        )
    }

    /** 重算失败时保留草稿并提示原因。 */
    fun onRecalculationFailed(message: String) {
        if (pendingSubmission == null) return
        pendingSubmission = null
        state = state.copy(recalculating = false, error = message)
    }

    /** 处理界面意图。 */
    fun onIntent(intent: ResultIntent) {
        when (intent) {
            is ResultIntent.FilterSelected -> selectFilter(intent.filter)
            is ResultIntent.DaySelected -> selectDay(intent.workDate)
            is ResultIntent.DayToggled -> toggleDay(intent.workDate)
            ResultIntent.DetailsCollapsed -> collapseDetails()
            ResultIntent.EditStarted -> startEditing()
            ResultIntent.EditCancelled -> if (!state.recalculating) cancelEditing()
            is ResultIntent.DraftUpdated -> updateDraft(intent.draft)
            ResultIntent.SaveRequested -> save()
            ResultIntent.ErrorDismissed -> state = state.copy(error = null)
            ResultIntent.NoticeDismissed -> state = state.copy(notice = null)
        }
    }

    /** 进入编辑态；重算期间禁止改变已提交草稿的生命周期。 */
    private fun startEditing() {
        if (state.recalculating) return
        state = state.copy(editing = true, error = null, notice = null)
    }

    private fun selectFilter(filter: DayFilter) {
        val next = state.copy(filter = filter)
        val selectedVisible = next.selectedDay?.let { selected ->
            next.visibleDays.any { it.workDate == selected.workDate }
        } == true
        if (!selectedVisible) {
            val firstVisible = next.visibleDays.firstOrNull()
            state = next.copy(
                selectedDate = firstVisible?.workDate,
                draft = draftFor(next.result, firstVisible?.workDate),
                detailsExpanded = true,
            )
            return
        }
        state = next
    }

    private fun selectDay(workDate: String) {
        if (state.days.none { it.workDate == workDate }) return
        state = state.copy(
            selectedDate = workDate,
            draft = draftFor(state.result, workDate),
            detailsExpanded = true,
            error = null,
        )
    }

    /** 同一日期再次点击时只切换详情显隐，避免丢失草稿。 */
    private fun toggleDay(workDate: String) {
        if (state.days.none { it.workDate == workDate }) return
        if (state.selectedDate != workDate) {
            selectDay(workDate)
            return
        }
        state = state.copy(
            detailsExpanded = !state.detailsExpanded,
            error = null,
        )
    }

    /** 收起详情但保留当前日期与草稿，供进入指标详情页时使用。 */
    private fun collapseDetails() {
        state = state.copy(detailsExpanded = false, error = null)
    }

    private fun updateDraft(draft: DayOverrideDraft) {
        if (state.days.none { it.workDate == draft.workDate }) return
        // 无修订且没有旧值可清除时，草稿不应继续计入待保存数量。
        drafts = if (!draft.isEffective && !applied.containsKey(draft.workDate)) {
            drafts - draft.workDate
        } else {
            drafts + (draft.workDate to draft)
        }
        val filter = if (state.visibleDays.any { it.workDate == draft.workDate }) {
            state.filter
        } else {
            DayFilter.ALL
        }
        state = state.copy(
            filter = filter,
            selectedDate = draft.workDate,
            draft = draft,
            detailsExpanded = true,
            dirtyCount = drafts.size,
            error = null,
            notice = null,
        )
    }

    private fun cancelEditing() {
        drafts = emptyMap()
        state = state.copy(
            editing = false,
            dirtyCount = 0,
            error = null,
            draft = draftFor(state.result, state.selectedDate),
        )
    }

    private fun save() {
        if (state.recalculating) return
        if (drafts.isEmpty()) {
            state = state.copy(notice = "没有需要保存的修订。")
            return
        }
        val days = state.days
        for (workDate in drafts.keys.sorted()) {
            val day = days.firstOrNull { it.workDate == workDate }
                ?: return fail(workDate, "该日期不在本次统计期间内。")
            if (!day.covered) return fail(workDate, "该日期尚未导入报表，不能应用修订。")
            val problem = drafts.getValue(workDate).validate()
            if (problem != null) return fail(workDate, problem)
        }
        val submit = submitter
        if (submit == null) {
            state = state.copy(error = "当前页面未接入重新计算，无法保存修订。")
            return
        }
        val overrides = (applied + drafts).values
            .mapNotNull { it.toOverride() }
            .sortedBy { it.workDate }
        val submitted = drafts.toMap()
        pendingSubmission = submitted
        state = state.copy(recalculating = true, error = null, notice = null)
        try {
            submit.submit(overrides)
        } catch (error: RuntimeException) {
            pendingSubmission = null
            state = state.copy(
                recalculating = false,
                error = error.message ?: "重新计算未能启动，请稍后重试。",
            )
        }
    }

    /** 定位到出错日期并保留全部草稿。 */
    private fun fail(workDate: String, problem: String) {
        val filter = if (state.visibleDays.any { it.workDate == workDate }) {
            state.filter
        } else {
            DayFilter.ALL
        }
        state = state.copy(
            filter = filter,
            selectedDate = workDate,
            draft = drafts[workDate] ?: draftFor(state.result, workDate),
            detailsExpanded = true,
            error = "$workDate：$problem",
        )
    }

    /** 使用当前会话状态替换结果，并保证选中日期在当前筛选下可见。 */
    private fun replaceResult(result: EngineResult?, base: ResultUiState) {
        val updated = base.copy(result = result, editedDates = appliedDates())
        val selected = updated.visibleDays.firstOrNull { it.workDate == updated.selectedDate }
            ?: if (updated.filter == DayFilter.ALL) {
                updated.days.firstOrNull { it.needsAttention }
            } else {
                null
            }
            ?: updated.visibleDays.firstOrNull()
        val selectionChanged = selected?.workDate != updated.selectedDate
        state = updated.copy(
            selectedDate = selected?.workDate,
            draft = draftFor(result, selected?.workDate),
            detailsExpanded = if (selectionChanged) true else updated.detailsExpanded,
            error = null,
        )
    }

    /** 只把仍会产生引擎修订的日期标记为已修订。 */
    private fun appliedDates(): Set<String> = applied.filterValues { it.isEffective }.keys

    /** 员工账号和统计期间共同标识一个修订会话。 */
    private fun sameIdentity(left: EngineResult, right: EngineResult): Boolean =
        left.employee.account == right.employee.account &&
            left.period.startDate == right.period.startDate &&
            left.period.endDate == right.period.endDate

    /** 把应用层已持久化的修订载入当前会话，避免再次编辑时覆盖原值。 */
    private fun applyInitialOverrides(result: EngineResult?, overrides: List<DayOverride>) {
        if (result == null || overrides.isEmpty()) return
        val days = result.days.associateBy { it.workDate }
        applied = overrides.mapNotNull { override ->
            val day = days[override.workDate.toString()] ?: return@mapNotNull null
            if (!day.covered) return@mapNotNull null
            DayOverrideDraft.fromOverride(day, override)
        }.associateBy { it.workDate }
        state = state.copy(
            editedDates = appliedDates(),
            draft = draftFor(result, state.selectedDate),
        )
    }

    private fun draftFor(result: EngineResult?, workDate: String?): DayOverrideDraft? {
        val day = result?.days?.firstOrNull { it.workDate == workDate } ?: return null
        return drafts[day.workDate] ?: applied[day.workDate] ?: DayOverrideDraft.of(day)
    }
}
