package com.attendance.feature.result

import com.attendance.core.engine.model.DayOverride
import com.attendance.core.engine.model.ScheduleInput
import com.attendance.core.model.DayResult
import com.attendance.core.model.Employee
import com.attendance.core.model.EngineResult
import com.attendance.core.model.Period
import com.attendance.core.model.Summary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** 状态持有者测试：草稿、筛选与重算提交的行为边界。 */
class ResultStateHolderTest {

    private fun day(
        workDate: String,
        status: String = "正常",
        needsAttention: Boolean = false,
        covered: Boolean = true,
        resolutionStatus: String = "normal",
        requiredStandardMinutes: Int = 480,
        leaveRequestedMinutes: Int? = 0,
        compensatoryLeaveMinutes: Int? = 0,
    ): DayResult = DayResult(
        workDate = workDate,
        weekday = "一",
        dayType = "普通工作日",
        status = status,
        requiredStandardMinutes = requiredStandardMinutes,
        actualEffectiveMinutes = 480,
        extraMinutes = 0,
        compensatoryLeaveMinutes = compensatoryLeaveMinutes,
        netExtraMinutes = 0,
        shortfallMinutes = 0,
        sickLeaveMinutes = 0,
        personalLeaveMinutes = 0,
        annualLeaveMinutes = 0,
        annualNonOffsetMinutes = 0,
        annualCoveredMinutes = 0,
        mealAllowance = 0,
        leaveRequestedMinutes = leaveRequestedMinutes,
        firstCheckIn = if (covered) "${workDate}T09:00" else null,
        lastCheckOut = if (covered) "${workDate}T18:30" else null,
        messages = emptyList(),
        needsAttention = needsAttention,
        covered = covered,
        resolutionStatus = resolutionStatus,
    )

    private fun result(days: List<DayResult>, account: String = "zhangsan"): EngineResult = EngineResult(
        employee = Employee("张三", account),
        period = Period(days.first().workDate, days.last().workDate),
        summary = Summary(
            requiredStandardMinutes = days.sumOf { it.requiredStandardMinutes },
            actualEffectiveMinutes = days.sumOf { it.actualEffectiveMinutes ?: 0 },
            extraMinutes = 0,
            compensatoryLeaveMinutes = 0,
            netExtraMinutes = 0,
            shortfallMinutes = 0,
            sickLeaveMinutes = 0,
            personalLeaveMinutes = 0,
            annualLeaveMinutes = 0,
            mealAllowance = 0,
            mealDayCount = 0,
            attentionDayCount = days.count { it.needsAttention },
            leaveTypeSummaries = emptyList(),
        ),
        days = days,
        outputPath = null,
    )

    private class RecordingSubmitter : OverrideSubmitter {
        var submitted: List<DayOverride>? = null
        var submitCount: Int = 0

        override fun submit(overrides: List<DayOverride>) {
            submitCount += 1
            submitted = overrides
        }
    }

    private fun sampleResult(): EngineResult = result(
        listOf(
            day("2026-12-01"),
            day("2026-12-02", status = "缺少下班卡", needsAttention = true),
            day("2026-12-03", status = "未导入", covered = false),
        ),
    )

    @Test
    fun `初始结果默认选中首个待处理日期`() {
        val holder = ResultStateHolder(sampleResult())
        assertEquals("2026-12-02", holder.state.selectedDate)
        assertEquals(1, holder.state.attentionCount)
        assertEquals(3, holder.state.visibleDays.size)
    }

    @Test
    fun `已保存修订载入后再次编辑不会丢失原字段`() {
        val submitter = RecordingSubmitter()
        val result = result(listOf(day("2026-12-01")))
        val saved = DayOverride(
            workDate = LocalDate.parse("2026-12-01"),
            compensatoryLeaveMinutes = 480,
            leaveReason = "公司安排调休",
        )
        val holder = ResultStateHolder(
            result = result,
            submitter = submitter,
            initialOverrides = listOf(saved),
        )

        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        val loaded = requireNotNull(holder.state.draft)
        assertTrue(loaded.manualCompensatoryLeave)
        assertEquals("480", loaded.compensatoryLeaveMinutesText)
        assertEquals("公司安排调休", loaded.reason)
        assertTrue("2026-12-01" in holder.state.editedDates)

        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                loaded.copy(firstCheckInText = "2026/12/01 09:30", timesEdited = true),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)

        val submitted = requireNotNull(submitter.submitted).single()
        assertEquals(480, submitted.compensatoryLeaveMinutes)
        assertEquals("公司安排调休", submitted.leaveReason)
        assertTrue(submitted.hasTimes)
    }

    @Test
    fun `筛选只保留符合条件的日期`() {
        val holder = ResultStateHolder(sampleResult())
        holder.onIntent(ResultIntent.FilterSelected(DayFilter.ATTENTION))
        assertEquals(listOf("2026-12-02"), holder.state.visibleDays.map { it.workDate })
        holder.onIntent(ResultIntent.FilterSelected(DayFilter.MISSING))
        assertEquals(listOf("2026-12-03"), holder.state.visibleDays.map { it.workDate })
        holder.onIntent(ResultIntent.FilterSelected(DayFilter.ALL))
        assertEquals(3, holder.state.visibleDays.size)
    }

    @Test
    fun `有调休与来源冲突筛选`() {
        val holder = ResultStateHolder(
            result(
                listOf(
                    day("2026-12-01", leaveRequestedMinutes = 120),
                    day("2026-12-02", status = "来源冲突"),
                ),
            ),
        )
        holder.onIntent(ResultIntent.FilterSelected(DayFilter.LEAVE))
        assertEquals(listOf("2026-12-01"), holder.state.visibleDays.map { it.workDate })
        holder.onIntent(ResultIntent.FilterSelected(DayFilter.CONFLICT))
        assertEquals(listOf("2026-12-02"), holder.state.visibleDays.map { it.workDate })
    }

    @Test
    fun `切换到待处理筛选时自动选中待处理日期`() {
        val holder = ResultStateHolder(
            result(
                listOf(
                    day("2026-12-01", status = "缺少上班卡", needsAttention = true),
                    day("2026-12-02"),
                ),
            ),
        )
        holder.onIntent(ResultIntent.DaySelected("2026-12-02"))
        holder.onIntent(ResultIntent.FilterSelected(DayFilter.ATTENTION))
        assertEquals("2026-12-01", holder.state.selectedDate)
    }

    @Test
    fun `同一日期再次点击只收起详情并保留草稿`() {
        val holder = ResultStateHolder(sampleResult())
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        val draft = requireNotNull(holder.state.draft).copy(
            firstCheckInText = "2026/12/01 09:30",
            timesEdited = true,
        )
        holder.onIntent(ResultIntent.DraftUpdated(draft))

        holder.onIntent(ResultIntent.DayToggled("2026-12-01"))

        assertEquals("2026-12-01", holder.state.selectedDate)
        assertFalse(holder.state.detailsExpanded)
        assertEquals(1, holder.state.dirtyCount)
        assertEquals(draft, holder.state.draft)

        holder.onIntent(ResultIntent.DayToggled("2026-12-01"))

        assertTrue(holder.state.detailsExpanded)
        assertEquals(draft, holder.state.draft)
    }

    @Test
    fun `切换其他日期时新日期自动展开`() {
        val holder = ResultStateHolder(sampleResult())
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.DayToggled("2026-12-01"))
        assertFalse(holder.state.detailsExpanded)

        holder.onIntent(ResultIntent.DayToggled("2026-12-02"))

        assertEquals("2026-12-02", holder.state.selectedDate)
        assertTrue(holder.state.detailsExpanded)
    }

    @Test
    fun `进入指标详情前收起详情但保留选中日期`() {
        val holder = ResultStateHolder(sampleResult())
        holder.onIntent(ResultIntent.DaySelected("2026-12-02"))

        holder.onIntent(ResultIntent.DetailsCollapsed)

        assertEquals("2026-12-02", holder.state.selectedDate)
        assertFalse(holder.state.detailsExpanded)
        assertNotNull(holder.state.draft)
    }

    @Test
    fun `更新草稿后计入待保存数量`() {
        val holder = ResultStateHolder(sampleResult())
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        assertTrue(holder.state.editing)
        val draft = requireNotNull(holder.state.draft).copy(
            firstCheckInText = "2026/12/01 09:30",
            timesEdited = true,
        )
        holder.onIntent(ResultIntent.DraftUpdated(draft))
        assertEquals(1, holder.state.dirtyCount)
        assertTrue(holder.state.hasDrafts)
        assertEquals(draft, holder.state.draft)
    }

    @Test
    fun `校验失败时不提交并定位到出错日期`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-02"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).copy(
                    firstCheckInText = "2026-12-02 03:00",
                    timesEdited = true,
                ),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        assertNull(submitter.submitted)
        assertFalse(holder.state.recalculating)
        assertEquals("2026-12-02", holder.state.selectedDate)
        assertEquals(
            "2026-12-02：时间须在当天 04:00 至次日 04:00 前；请到对应日期修订。",
            holder.state.error,
        )
        assertEquals(1, holder.state.dirtyCount)
    }

    @Test
    fun `未导入日期不能提交修订`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-03"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).copy(manualNetExtra = true, netExtraHoursText = "0"),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        assertNull(submitter.submitted)
        assertEquals("2026-12-03：该日期尚未导入报表，不能应用修订。", holder.state.error)
    }

    @Test
    fun `校验通过后提交全部修订并进入重算`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).copy(
                    firstCheckInText = "2026/12/01 09:30",
                    timesEdited = true,
                ),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        val submitted = submitter.submitted
        assertNotNull(submitted)
        assertEquals(1, submitted!!.size)
        assertTrue(submitted.first().hasTimes)
        assertTrue(holder.state.recalculating)
        assertNull(holder.state.error)
    }

    @Test
    fun `重算成功后草稿提升为已生效修订`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).copy(
                    manualNetExtra = true,
                    netExtraHoursText = "1",
                ),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        holder.onRecalculated(
            result(
                listOf(
                    day("2026-12-01", resolutionStatus = "resolved"),
                    day("2026-12-02"),
                    day("2026-12-03", status = "未导入", covered = false),
                ),
            ),
        )
        assertEquals(0, holder.state.dirtyCount)
        assertFalse(holder.state.editing)
        assertFalse(holder.state.recalculating)
        assertTrue("2026-12-01" in holder.state.editedDates)
        assertEquals("修改已保存，结果已更新。", holder.state.notice)
        assertTrue(requireNotNull(holder.state.draft).manualNetExtra)
    }

    @Test
    fun `已生效修订会随下次保存一起提交`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).copy(
                    manualNetExtra = true,
                    netExtraHoursText = "1",
                ),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        holder.onRecalculated(sampleResult())
        holder.onIntent(ResultIntent.DaySelected("2026-12-02"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).copy(
                    manualNetExtra = true,
                    netExtraHoursText = "-1",
                ),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        val submitted = submitter.submitted
        assertNotNull(submitted)
        assertEquals(2, submitted!!.size)
        assertEquals(60, submitted.first().balanceAdjustmentMinutes)
        assertEquals(-60, submitted.last().balanceAdjustmentMinutes)
    }

    @Test
    fun `重算失败时保留草稿`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).copy(
                    manualNetExtra = true,
                    netExtraHoursText = "1",
                ),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        holder.onRecalculationFailed("计算未完成，请检查报表。")
        assertEquals("计算未完成，请检查报表。", holder.state.error)
        assertFalse(holder.state.recalculating)
        assertEquals(1, holder.state.dirtyCount)
    }

    @Test
    fun `取消编辑清空草稿`() {
        val holder = ResultStateHolder(sampleResult())
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).copy(
                    manualNetExtra = true,
                    netExtraHoursText = "1",
                ),
            ),
        )
        holder.onIntent(ResultIntent.EditCancelled)
        assertEquals(0, holder.state.dirtyCount)
        assertFalse(holder.state.editing)
        assertNull(holder.state.error)
        assertFalse(requireNotNull(holder.state.draft).isEffective)
    }

    @Test
    fun `没有草稿时保存只给出提示`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.SaveRequested)
        assertNull(submitter.submitted)
        assertEquals("没有需要保存的修订。", holder.state.notice)
    }

    @Test
    fun `未接入重算回调时给出错误`() {
        val holder = ResultStateHolder(sampleResult())
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).copy(
                    manualNetExtra = true,
                    netExtraHoursText = "1",
                ),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        assertEquals("当前页面未接入重新计算，无法保存修订。", holder.state.error)
        assertFalse(holder.state.recalculating)
    }

    @Test
    fun `状态文案区分未导入已处理与待核对`() {
        assertEquals("未导入", ResultUiState.statusLabel(day("2026-12-01", covered = false)))
        assertEquals(
            "已处理",
            ResultUiState.statusLabel(day("2026-12-01", resolutionStatus = "resolved")),
        )
        assertEquals(
            "缺少下班卡",
            ResultUiState.statusLabel(day("2026-12-01", status = "缺少下班卡", needsAttention = true)),
        )
        assertEquals(
            "调休信息待核对",
            ResultUiState.statusLabel(day("2026-12-01", needsAttention = true)),
        )
        assertEquals(
            "休息日",
            ResultUiState.statusLabel(day("2026-12-01", requiredStandardMinutes = 0)),
        )
        assertEquals("正常", ResultUiState.statusLabel(day("2026-12-01")))
    }

    @Test
    fun `重算期间新增的修改不会被成功回调覆盖`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).withManualNetExtra(true).copy(netExtraHoursText = "1"),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)

        holder.onIntent(ResultIntent.DaySelected("2026-12-02"))
        val laterDraft = requireNotNull(holder.state.draft)
            .withManualNetExtra(true)
            .copy(netExtraHoursText = "-1")
        holder.onIntent(ResultIntent.DraftUpdated(laterDraft))
        holder.onRecalculated(sampleResult())

        assertFalse(holder.state.recalculating)
        assertTrue(holder.state.editing)
        assertEquals(1, holder.state.dirtyCount)
        assertEquals("2026-12-02", holder.state.selectedDate)
        assertEquals(laterDraft, holder.state.draft)
        assertTrue("2026-12-01" in holder.state.editedDates)
        assertFalse("2026-12-02" in holder.state.editedDates)
        assertEquals("本次修改已保存；重算期间新增的修改仍待保存。", holder.state.notice)
    }

    @Test
    fun `重算期间同一日期的新修改仍保留为草稿`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).withManualNetExtra(true).copy(netExtraHoursText = "1"),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)

        val laterDraft = requireNotNull(holder.state.draft).copy(netExtraHoursText = "2")
        holder.onIntent(ResultIntent.DraftUpdated(laterDraft))
        holder.onRecalculated(sampleResult())

        assertEquals(1, holder.state.dirtyCount)
        assertEquals(laterDraft, holder.state.draft)
        holder.onIntent(ResultIntent.SaveRequested)
        assertEquals(120, submitter.submitted?.single()?.balanceAdjustmentMinutes)
    }

    @Test
    fun `重算期间忽略重复保存`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).withManualNetExtra(true),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        holder.onIntent(ResultIntent.SaveRequested)

        assertEquals(1, submitter.submitCount)
        assertTrue(holder.state.recalculating)
    }

    @Test
    fun `开启后关闭人工调整不留下待保存草稿`() {
        val holder = ResultStateHolder(sampleResult())
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        val enabled = requireNotNull(holder.state.draft).withManualNetExtra(true)
        holder.onIntent(ResultIntent.DraftUpdated(enabled))
        assertEquals(1, holder.state.dirtyCount)

        holder.onIntent(ResultIntent.DraftUpdated(enabled.withManualNetExtra(false)))
        assertEquals(0, holder.state.dirtyCount)
        assertFalse(holder.state.hasDrafts)
    }

    @Test
    fun `清除已生效修订后不再标记为已修订`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).withManualNetExtra(true).copy(netExtraHoursText = "1"),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        holder.onRecalculated(sampleResult())
        assertTrue("2026-12-01" in holder.state.editedDates)

        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(requireNotNull(holder.state.draft).withManualNetExtra(false)),
        )
        assertEquals(1, holder.state.dirtyCount)
        holder.onIntent(ResultIntent.SaveRequested)
        assertEquals(emptyList<DayOverride>(), submitter.submitted)
        holder.onRecalculated(sampleResult())

        assertFalse("2026-12-01" in holder.state.editedDates)
        assertEquals(0, holder.state.dirtyCount)
        assertFalse(requireNotNull(holder.state.draft).isEffective)
    }

    @Test
    fun `切换员工结果会清空旧修订会话`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).withManualNetExtra(true).copy(netExtraHoursText = "1"),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        holder.onRecalculated(sampleResult())

        holder.setResult(result(listOf(day("2026-12-01"), day("2026-12-02")), account = "lisi"))

        assertEquals(DayFilter.ALL, holder.state.filter)
        assertFalse(holder.state.editing)
        assertEquals(0, holder.state.dirtyCount)
        assertTrue(holder.state.editedDates.isEmpty())
        assertFalse(requireNotNull(holder.state.draft).isEffective)
    }

    @Test
    fun `切换筛选后选中首个可见日期`() {
        val holder = ResultStateHolder(sampleResult())
        holder.onIntent(ResultIntent.FilterSelected(DayFilter.MISSING))

        assertEquals("2026-12-03", holder.state.selectedDate)
        assertEquals(listOf("2026-12-03"), holder.state.visibleDays.map { it.workDate })
    }

    @Test
    fun `校验失败日期被筛选隐藏时回到全部日期`() {
        val holder = ResultStateHolder(
            result(
                listOf(
                    day("2026-12-01", leaveRequestedMinutes = 120),
                    day("2026-12-02"),
                ),
            ),
        )
        holder.onIntent(ResultIntent.DaySelected("2026-12-02"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).copy(
                    firstCheckInText = "2026-12-02 03:00",
                    timesEdited = true,
                ),
            ),
        )
        holder.onIntent(ResultIntent.FilterSelected(DayFilter.LEAVE))
        holder.onIntent(ResultIntent.SaveRequested)

        assertEquals(DayFilter.ALL, holder.state.filter)
        assertEquals("2026-12-02", holder.state.selectedDate)
        assertEquals(1, holder.state.dirtyCount)
    }

    @Test
    fun `提交回调异常时退出重算状态并保留草稿`() {
        val holder = ResultStateHolder(
            sampleResult(),
            OverrideSubmitter { throw IllegalStateException("计算服务未启动") },
        )
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).withManualNetExtra(true),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)

        assertFalse(holder.state.recalculating)
        assertEquals("计算服务未启动", holder.state.error)
        assertEquals(1, holder.state.dirtyCount)
    }

    @Test
    fun `重算结果身份不一致时忽略回调`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).withManualNetExtra(true).copy(netExtraHoursText = "1"),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)
        holder.onRecalculated(result(listOf(day("2026-12-01")), account = "lisi"))

        assertEquals("zhangsan", holder.state.result?.employee?.account)
        assertFalse(holder.state.recalculating)
        assertEquals("重算结果与当前统计对象不一致，已忽略本次结果。", holder.state.error)
        assertEquals(1, holder.state.dirtyCount)
        assertTrue(holder.state.editedDates.isEmpty())
    }

    @Test
    fun `结果先于成功回调刷新时仍保留提交快照`() {
        val submitter = RecordingSubmitter()
        val holder = ResultStateHolder(sampleResult(), submitter)
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).withManualNetExtra(true).copy(netExtraHoursText = "1"),
            ),
        )
        holder.onIntent(ResultIntent.SaveRequested)

        holder.setResult(sampleResult())
        assertTrue(holder.state.recalculating)
        holder.onRecalculated(sampleResult())

        assertFalse(holder.state.recalculating)
        assertEquals(0, holder.state.dirtyCount)
        assertTrue("2026-12-01" in holder.state.editedDates)
        assertEquals("修改已保存，结果已更新。", holder.state.notice)
    }

    @Test
    fun `默认作息晚到时刷新当前单日作息草稿`() {
        val holder = ResultStateHolder(sampleResult())
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))
        holder.onIntent(ResultIntent.EditStarted)
        holder.onIntent(
            ResultIntent.DraftUpdated(
                requireNotNull(holder.state.draft).withCustomSchedule(true, null),
            ),
        )
        assertNotNull(requireNotNull(holder.state.draft).validate())

        holder.setDefaultSchedule(ScheduleInput("09:00", "18:30", "12:00", "13:30"))
        holder.onIntent(ResultIntent.DaySelected("2026-12-02"))
        holder.onIntent(ResultIntent.DaySelected("2026-12-01"))

        val draft = requireNotNull(holder.state.draft)
        assertEquals("09:00", draft.workdayStart)
        assertEquals("18:30", draft.workdayEnd)
        assertEquals("12:00", draft.lunchStart)
        assertEquals("13:30", draft.lunchEnd)
        assertNull(draft.validate())
        assertEquals(1, holder.state.dirtyCount)
    }
}
