"""v0.4.4 总工时制度：当天净剩只由实际工时与标准工时之差决定。"""
from __future__ import annotations

from datetime import date, datetime
from pathlib import Path

from attendance_engine.calculator import calculate_attendance
from attendance_engine.calendar import HolidayCalendar
from attendance_engine.models import AttendanceSource, CompensatoryLeaveRecord, PunchRecord, PunchType

NO_LUNCH = {'lunchStart': None, 'lunchEnd': None}


def _calendar() -> HolidayCalendar:
    """固定年度日历，测试不访问网络。"""
    return HolidayCalendar(online_years={2026})


def _day_source(day: date, start: str, end: str, leave_minutes: int) -> AttendanceSource:
    """构造单日打卡加调休申请的来源。"""
    records = [
        PunchRecord('测试员工', 'tester', datetime.fromisoformat(f'{day}T{start}'), day, PunchType.CHECK_IN, ''),
        PunchRecord('测试员工', 'tester', datetime.fromisoformat(f'{day}T{end}'), day, PunchType.CHECK_OUT, ''),
    ]
    source = AttendanceSource(Path('source.xlsx'), '测试员工', 'tester', day, day, records)
    source.compensatory_leave_records = [CompensatoryLeaveRecord(day, leave_minutes, '调休申请', '测试')]
    return source


def test_four_hours_worked_with_five_hours_leave_is_minus_four_hours():
    """打卡 4 小时、申请调休 5 小时：缺口 4 小时全部由调休承担，净剩 −4 小时。"""
    day = date(2026, 11, 3)
    result = calculate_attendance(_day_source(day, '08:00', '12:00', 300), _calendar(), settings=NO_LUNCH).days[0]
    assert result.actual_effective_minutes == 240
    assert result.compensatory_leave_minutes == 240
    assert result.shortfall_minutes == 0
    assert result.net_extra_minutes == -240


def test_one_hour_worked_with_five_hours_leave_is_minus_seven_hours():
    """打卡 1 小时、申请调休 5 小时：调休承担 5 小时，余 2 小时计工时不足，净剩 −7 小时。"""
    day = date(2026, 11, 3)
    result = calculate_attendance(_day_source(day, '09:00', '10:00', 300), _calendar(), settings=NO_LUNCH).days[0]
    assert result.actual_effective_minutes == 60
    assert result.compensatory_leave_minutes == 300
    assert result.shortfall_minutes == 120
    assert result.net_extra_minutes == -420


def test_real_shaped_late_arrival_with_leave_deducts_full_gap():
    """崔杰 12-25：09:47–12:00 加调休 5 小时，缺口 5h47m 全额计入，净剩 −5h47m。"""
    day = date(2026, 12, 25)
    result = calculate_attendance(_day_source(day, '09:47', '12:00', 300), _calendar(),
                                  settings={'lunchStart': '12:00', 'lunchEnd': '13:00'}).days[0]
    assert result.actual_effective_minutes == 133
    assert result.compensatory_leave_minutes == 300
    assert result.shortfall_minutes == 47
    assert result.net_extra_minutes == -347


def test_overtime_day_with_leave_keeps_positive_net():
    """实际工时超过标准时净剩为正，调休扣减不超过缺口。"""
    day = date(2026, 11, 3)
    result = calculate_attendance(_day_source(day, '08:00', '19:00', 120), _calendar(), settings=NO_LUNCH).days[0]
    assert result.actual_effective_minutes == 660
    assert result.compensatory_leave_minutes == 0
    assert result.shortfall_minutes == 0
    assert result.net_extra_minutes == 180
