"""v0.4.3 修复回归：全天年假净额口径与团队导出默认目录。"""
from __future__ import annotations

from datetime import date, datetime
from pathlib import Path

from attendance_engine.calculator import calculate_attendance
from attendance_engine.calendar import HolidayCalendar
from attendance_engine.models import AttendanceSource, GeneralLeaveRecord, PunchRecord, PunchType
from attendance_engine.team_exporter import export_team_reports

DAY = date(2026, 12, 7)


def _calendar() -> HolidayCalendar:
    """固定年度日历，测试不访问网络。"""
    return HolidayCalendar(online_years={2026})


def _annual_source(records: list[PunchRecord]) -> AttendanceSource:
    """构造 12-07 全年假 1 天的来源，打卡可选。"""
    source = AttendanceSource(Path('source.xlsx'), '测试员工', 'tester', DAY, DAY, records)
    source.leave_records = [
        GeneralLeaveRecord(DAY, '年假', 1.0, '天', '年假1.0天（12/7 上午 - 12/7 下午）', '打卡详情'),
    ]
    return source


def test_full_day_annual_without_punches_is_neutral():
    """全天年假且无需打卡时净额为 0，年假用量单列覆盖标准。"""
    result = calculate_attendance(_annual_source([]), _calendar()).days[0]
    assert result.net_extra_minutes == 0
    assert result.annual_leave_minutes == 480
    assert result.annual_covered_minutes == 480
    assert result.annual_non_offset_minutes == 0
    assert not result.needs_attention


def test_full_day_annual_with_attendance_keeps_existing_deduction():
    """年假当天仍有出勤时沿用既定扣减口径，不套用全天覆盖。"""
    records = [
        PunchRecord('测试员工', 'tester', datetime(2026, 12, 7, 9, 0), DAY, PunchType.CHECK_IN, ''),
        PunchRecord('测试员工', 'tester', datetime(2026, 12, 7, 12, 0), DAY, PunchType.CHECK_OUT, ''),
    ]
    result = calculate_attendance(_annual_source(records), _calendar()).days[0]
    assert result.annual_covered_minutes == 0
    assert result.annual_non_offset_minutes == 180
    assert result.shortfall_minutes == 300
    assert result.net_extra_minutes == -300 - 480 - 180


def test_team_export_default_directory_follows_first_source(tmp_path, monkeypatch):
    """省略导出目录时使用首个源文件旁目录，而非进程工作目录。"""
    data = tmp_path / 'data'
    data.mkdir()
    cwd = tmp_path / 'cwd'
    cwd.mkdir()
    monkeypatch.chdir(cwd)
    source = _annual_source([])
    source.input_path = data / '报表.xlsx'
    source.files = [{'id': 'f1', 'path': str(data / '报表.xlsx'), 'name': '报表.xlsx', 'duplicateOf': None,
                     'startDate': '2026-12-07', 'endDate': '2026-12-07'}]
    report = calculate_attendance(source, _calendar()).to_dict()
    output = export_team_reports([report])
    assert output.parent == data / 'export_report'
    assert output.is_file()
