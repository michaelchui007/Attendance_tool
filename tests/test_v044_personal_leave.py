"""v0.4.4 事假规则：优先走月度调休余额，不足部分单列占用事假额度。"""
from __future__ import annotations

from datetime import date, datetime, timedelta
from pathlib import Path

import pytest

from attendance_engine.calculator import calculate_attendance
from attendance_engine.calendar import HolidayCalendar
from attendance_engine.models import AttendanceSource, GeneralLeaveRecord, PunchRecord, PunchType


def _calendar() -> HolidayCalendar:
    """固定年度日历，测试不访问网络。"""
    return HolidayCalendar(online_years={2026})


def _punch(day: date, start: str, end: str) -> list[PunchRecord]:
    """生成一天完整的上下班打卡。"""
    return [
        PunchRecord('测试员工', 'tester', datetime.fromisoformat(f'{day}T{start}'), day, PunchType.CHECK_IN, ''),
        PunchRecord('测试员工', 'tester', datetime.fromisoformat(f'{day}T{end}'), day, PunchType.CHECK_OUT, ''),
    ]


def _source(start: date, end: date, records: list[PunchRecord], leaves: list[GeneralLeaveRecord]) -> AttendanceSource:
    """构造带非调休假勤申请的来源。"""
    source = AttendanceSource(Path('source.xlsx'), '测试员工', 'tester', start, end, records)
    source.leave_records = leaves
    return source


def _personal(day: date, hours: float) -> GeneralLeaveRecord:
    """构造当天的事假申请。"""
    start = datetime.combine(day, datetime.min.time()).replace(hour=9)
    return GeneralLeaveRecord(day, '事假', hours, '小时', f'事假{hours}小时', '打卡详情',
                              start_at=start, end_at=start + timedelta(hours=hours))


SETTINGS = {'lunchStart': None, 'lunchEnd': None}


def test_personal_leave_uses_month_balance_when_sufficient():
    """当月加班余额充足时，事假全部由调休承担，不占用事假额度。"""
    first, second, leave_day = date(2026, 11, 2), date(2026, 11, 3), date(2026, 11, 4)
    records = _punch(first, '08:00', '20:00') + _punch(second, '08:00', '20:00')
    source = _source(first, leave_day, records, [_personal(leave_day, 8)])
    report = calculate_attendance(source, _calendar(), settings=SETTINGS)
    day = report.days[-1]
    assert day.personal_leave_minutes == 480
    assert day.personal_compensatory_minutes == 480
    assert day.personal_regular_minutes == 0
    assert day.net_extra_minutes == -480
    assert report.summary()['personalRegularMinutes'] == 0


def test_personal_leave_lists_quota_only_for_insufficient_balance():
    """调休余额不足时，只把缺口部分单列为占用事假额度。"""
    overtime, leave_day = date(2026, 11, 2), date(2026, 11, 3)
    source = _source(overtime, leave_day, _punch(overtime, '09:00', '22:00'), [_personal(leave_day, 8)])
    report = calculate_attendance(source, _calendar(), settings=SETTINGS)
    day = report.days[-1]
    assert day.personal_compensatory_minutes == 300
    assert day.personal_regular_minutes == 180
    assert day.personal_compensatory_minutes + day.personal_regular_minutes == day.personal_leave_minutes
    assert report.summary()['leaveTypeSummaries'] == [
        {'leaveType': '事假', 'requestedMinutes': 480, 'deductedMinutes': 480,
         'compensatoryMinutes': 300, 'plainMinutes': 180},
    ]


def test_personal_leave_without_balance_is_fully_quota():
    """当月没有任何加班余额时，事假全部占用事假额度。"""
    day = date(2026, 11, 3)
    report = calculate_attendance(_source(day, day, [], [_personal(day, 8)]), _calendar(), settings=SETTINGS)
    result = report.days[0]
    assert result.personal_compensatory_minutes == 0
    assert result.personal_regular_minutes == 480
    assert result.net_extra_minutes == -480


def test_sick_leave_takes_balance_before_personal_leave():
    """病假与事假共用月度余额，病假先占，事假只用剩余。"""
    overtime, sick_day, personal_day = date(2026, 11, 2), date(2026, 11, 3), date(2026, 11, 4)
    records = _punch(overtime, '09:00', '18:00')
    leaves = [
        GeneralLeaveRecord(sick_day, '病假', 8, '小时', '病假8小时', '打卡详情',
                           start_at=datetime(2026, 11, 3, 9), end_at=datetime(2026, 11, 3, 18)),
        _personal(personal_day, 8),
    ]
    report = calculate_attendance(_source(overtime, personal_day, records, leaves), _calendar(), settings=SETTINGS)
    days = {day.work_date: day for day in report.days}
    assert days[sick_day].sick_compensatory_minutes == 60
    assert days[sick_day].sick_regular_minutes == 420
    assert days[personal_day].personal_compensatory_minutes == 0
    assert days[personal_day].personal_regular_minutes == 480


def test_personal_leave_deduction_never_exceeds_daily_gap():
    """事假实扣不超过当日工时缺口，满工时当天不扣。"""
    day = date(2026, 11, 3)
    source = _source(day, day, _punch(day, '09:00', '18:00'), [_personal(day, 2)])
    report = calculate_attendance(source, _calendar(), settings=SETTINGS)
    assert report.days[0].personal_leave_minutes == 0
    assert report.days[0].net_extra_minutes == 60


def test_personal_leave_replaces_shortfall_instead_of_double_counting():
    """事假覆盖工时不足时不再重复扣减，缺口只计一次。"""
    day = date(2026, 11, 3)
    source = _source(day, day, _punch(day, '09:00', '15:00'), [_personal(day, 2)])
    report = calculate_attendance(source, _calendar(), settings=SETTINGS)
    result = report.days[0]
    assert result.personal_leave_minutes == 120
    assert result.shortfall_minutes == 0
    assert result.net_extra_minutes == -120


def test_personal_leave_only_covers_its_own_amount_of_the_gap():
    """事假只覆盖自身时长，未覆盖的缺口余量继续计为工时不足（12-25 回归）。"""
    day = date(2026, 12, 25)
    source = _source(day, day, _punch(day, '09:25', '12:18'), [_personal(day, 5)])
    report = calculate_attendance(source, _calendar(),
                                  settings={'lunchStart': '12:00', 'lunchEnd': '13:30'})
    result = report.days[0]
    assert result.actual_effective_minutes == 155
    assert result.personal_leave_minutes == 300
    assert result.shortfall_minutes == 25
    assert result.net_extra_minutes == -325
    assert any('假勤覆盖后仍有 25 分钟工时缺口' in message for message in result.messages)


def test_sick_leave_only_covers_its_own_amount_of_the_gap():
    """病假与事假同一口径：未覆盖的缺口余量计入工时不足。"""
    day = date(2026, 11, 3)
    leave = GeneralLeaveRecord(day, '病假', 2, '小时', '病假2小时', '打卡详情',
                               start_at=datetime(2026, 11, 3, 9), end_at=datetime(2026, 11, 3, 11))
    report = calculate_attendance(_source(day, day, _punch(day, '09:00', '14:00'), [leave]),
                                  _calendar(), settings=SETTINGS)
    result = report.days[0]
    assert result.sick_leave_minutes == 120
    assert result.shortfall_minutes == 60
    assert result.net_extra_minutes == -180


def test_sick_and_personal_leave_on_same_day_do_not_double_count_gap():
    """同日病假与事假共享同一段缺口，不重复扣减。"""
    day = date(2026, 11, 3)
    leaves = [
        GeneralLeaveRecord(day, '病假', 8, '小时', '病假8小时', '打卡详情',
                           start_at=datetime(2026, 11, 3, 9), end_at=datetime(2026, 11, 3, 18)),
        _personal(day, 2),
    ]
    report = calculate_attendance(_source(day, day, [], leaves), _calendar(), settings=SETTINGS)
    result = report.days[0]
    assert result.sick_leave_minutes == 480
    assert result.personal_leave_minutes == 0
    assert result.net_extra_minutes == -480


def test_personal_leave_balance_does_not_cross_month():
    """事假只能使用同月余额，跨月加班不能回补。"""
    overtime, leave_day = date(2026, 11, 30), date(2026, 12, 1)
    source = _source(overtime, leave_day, _punch(overtime, '08:00', '20:00'), [_personal(leave_day, 8)])
    report = calculate_attendance(source, _calendar(), settings=SETTINGS)
    months = {item['month']: item for item in report.monthly_summaries()}
    assert months['2026-12']['personalCompensatoryMinutes'] == 0
    assert months['2026-12']['personalRegularMinutes'] == 480


def test_unknown_leave_type_stays_display_only():
    """未配置扣减规则的其他假种仍只汇总申请量。"""
    day = date(2026, 11, 3)
    leave = GeneralLeaveRecord(day, '婚假', 8, '小时', '婚假8小时', '打卡详情',
                               start_at=datetime(2026, 11, 3, 9), end_at=datetime(2026, 11, 3, 18))
    report = calculate_attendance(_source(day, day, [], [leave]), _calendar(), settings=SETTINGS)
    result = report.days[0]
    assert result.general_leave_deducted_by_type == {}
    assert result.personal_leave_minutes == 0
    assert result.net_extra_minutes == 0


@pytest.mark.parametrize(('hours', 'expected'), [(8, 480), (12, 480)])
def test_full_day_personal_leave_without_punches_is_explained(hours, expected):
    """全天事假覆盖标准工时且无需打卡时按缺口实扣，不再要求补卡。"""
    day = date(2026, 11, 3)
    report = calculate_attendance(_source(day, day, [], [_personal(day, hours)]), _calendar(), settings=SETTINGS)
    result = report.days[0]
    assert result.personal_leave_minutes == expected
    assert not result.needs_attention


def test_partial_personal_leave_cannot_explain_missing_punches():
    """事假不足以覆盖标准工时又全天缺卡时保持待核对，不猜测实扣。"""
    day = date(2026, 11, 3)
    report = calculate_attendance(_source(day, day, [], [_personal(day, 2)]), _calendar(), settings=SETTINGS)
    result = report.days[0]
    assert result.net_extra_minutes is None
    assert result.needs_attention
