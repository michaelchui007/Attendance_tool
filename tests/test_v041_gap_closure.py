"""补齐 v0.4.1 需求文档 7.1 中缺少的用例：年假跨天与病假余额边界。"""
from __future__ import annotations

from datetime import date, datetime
from pathlib import Path

from attendance_engine.calculator import calculate_attendance
from attendance_engine.calendar import HolidayCalendar
from attendance_engine.models import AttendanceSource, GeneralLeaveRecord, PunchRecord, PunchType

SETTINGS = {'lunchStart': None, 'lunchEnd': None}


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


def test_cross_day_annual_leave_is_split_across_covered_workdays():
    """跨天年假按覆盖工作日平均分摊，申请量与扣减量守恒且不进入调休。"""
    first, second = date(2026, 12, 8), date(2026, 12, 9)
    leave = GeneralLeaveRecord(first, '年假', 1.5, '天', '年假1.5天（12/8 上午 - 12/9 下午）', '打卡详情',
                               start_at=datetime(2026, 12, 8, 9), end_at=datetime(2026, 12, 9, 18))
    source = _source(first, second, _punch(second, '08:00', '12:00'), [leave])
    report = calculate_attendance(source, _calendar(), settings=SETTINGS)
    days = {day.work_date: day for day in report.days}
    assert days[first].annual_leave_minutes == 360
    assert days[second].annual_leave_minutes == 360
    assert days[second].annual_non_offset_minutes == 240
    assert days[second].shortfall_minutes == 240
    assert days[second].net_extra_minutes == -(240 + 360 + 240)
    assert all(day.compensatory_leave_minutes == 0 and day.sick_leave_minutes == 0 for day in report.days)
    assert report.summary()['leaveTypeSummaries'] == [
        {'leaveType': '年假', 'requestedMinutes': 720, 'deductedMinutes': 720,
         'compensatoryMinutes': 0, 'plainMinutes': 720},
    ]


def test_cross_weekend_annual_leave_ignores_non_workdays():
    """跨周末的年假只在工作日之间分摊，周末不参与也不产生扣减。"""
    friday, monday = date(2026, 12, 11), date(2026, 12, 14)
    leave = GeneralLeaveRecord(friday, '年假', 1.0, '天', '年假1.0天（12/11 上午 - 12/14 下午）', '打卡详情',
                               start_at=datetime(2026, 12, 11, 9), end_at=datetime(2026, 12, 14, 18))
    report = calculate_attendance(_source(friday, monday, [], [leave]), _calendar(), settings=SETTINGS)
    days = {day.work_date: day for day in report.days}
    assert days[friday].annual_leave_minutes == 240
    assert days[monday].annual_leave_minutes == 240
    assert sum(day.annual_leave_minutes for day in report.days) == 480
    assert all(days[day].annual_leave_minutes == 0 for day in (date(2026, 12, 12), date(2026, 12, 13)))


def test_sick_leave_without_any_balance_is_fully_regular():
    """当月完全没有加班余额时，病假全额普通扣减且净额等于实扣。"""
    day = date(2026, 11, 3)
    leave = GeneralLeaveRecord(day, '病假', 8, '小时', '病假8小时', '打卡详情',
                               start_at=datetime(2026, 11, 3, 9), end_at=datetime(2026, 11, 3, 18))
    report = calculate_attendance(_source(day, day, [], [leave]), _calendar(), settings=SETTINGS)
    result = report.days[0]
    assert result.sick_compensatory_minutes == 0
    assert result.sick_regular_minutes == 480
    assert result.net_extra_minutes == -480
    assert report.summary()['sickCompensatoryMinutes'] == 0
    assert report.summary()['sickRegularMinutes'] == 480


def test_mid_month_import_uses_only_imported_days_for_balance():
    """月中开始导入时余额只按已导入区间计算，月份标记为区间不完整。"""
    overtime, sick_day, last_day = date(2026, 11, 16), date(2026, 11, 18), date(2026, 11, 20)
    leave = GeneralLeaveRecord(sick_day, '病假', 8, '小时', '病假8小时', '打卡详情',
                               start_at=datetime(2026, 11, 18, 9), end_at=datetime(2026, 11, 18, 18))
    report = calculate_attendance(_source(overtime, last_day, _punch(overtime, '08:00', '20:00'), [leave]),
                                  _calendar(), settings=SETTINGS)
    month = report.monthly_summaries()[0]
    assert month['month'] == '2026-11'
    assert month['isPartial'] is True
    assert month['sickCompensatoryMinutes'] == 240
    assert month['sickRegularMinutes'] == 240
