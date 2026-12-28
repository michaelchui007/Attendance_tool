"""导出一致性：工作簿内容必须与计算结果逐项一致，未知值不写成 0。"""
from __future__ import annotations

from datetime import date, datetime, timedelta
from pathlib import Path

from openpyxl import load_workbook

from attendance_engine.calculator import calculate_attendance
from attendance_engine.calendar import HolidayCalendar
from attendance_engine.exporter import _format_minutes, export_report
from attendance_engine.models import AttendanceSource, GeneralLeaveRecord, PunchRecord, PunchType
from attendance_engine.team_exporter import export_team_reports

SETTINGS = {'lunchStart': None, 'lunchEnd': None}


def _calendar() -> HolidayCalendar:
    """固定年度日历，测试不访问网络。"""
    return HolidayCalendar(online_years={2026})


def _punch(day: date, start: str, end: str, account: str = 'tester') -> list[PunchRecord]:
    """生成一天完整的上下班打卡。"""
    return [
        PunchRecord('测试员工', account, datetime.fromisoformat(f'{day}T{start}'), day, PunchType.CHECK_IN, ''),
        PunchRecord('测试员工', account, datetime.fromisoformat(f'{day}T{end}'), day, PunchType.CHECK_OUT, ''),
    ]


def _leave(day: date, leave_type: str, hours: float, account: str = 'tester') -> GeneralLeaveRecord:
    """构造当天的小时制申请。"""
    start = datetime.combine(day, datetime.min.time()).replace(hour=9)
    return GeneralLeaveRecord(day, leave_type, hours, '小时', f'{leave_type}{hours}小时', '打卡详情',
                              start_at=start, end_at=start + timedelta(hours=hours))


def _column(sheet, name: str) -> int:
    """按表头名定位列号，避免硬编码列序。"""
    headers = [cell.value for cell in sheet[1]]
    return headers.index(name) + 1


def _rows(sheet) -> list[dict]:
    """把工作表读成以表头为键的行列表。"""
    headers = [cell.value for cell in sheet[1]]
    return [dict(zip(headers, [cell.value for cell in row])) for row in sheet.iter_rows(min_row=2)]


def _as_date(value):
    """openpyxl 读回的日期可能是 datetime，统一成 date。"""
    return value.date() if isinstance(value, datetime) else value


def _single_report(account: str = 'tester'):
    """构造覆盖餐补、病假、事假、年假与人工调整的单人结果。"""
    first, sick, personal, annual, adjusted = (date(2026, 11, 2), date(2026, 11, 3), date(2026, 11, 4),
                                              date(2026, 11, 5), date(2026, 11, 6))
    records = (_punch(first, '08:00', '20:00', account) + _punch(personal, '09:00', '15:00', account)
               + _punch(annual, '08:00', '12:00', account) + _punch(adjusted, '09:00', '18:00', account))
    source = AttendanceSource(Path('source.xlsx'), '测试员工', account, first, adjusted, records)
    source.leave_records = [_leave(sick, '病假', 8, account), _leave(personal, '事假', 2, account),
                            GeneralLeaveRecord(annual, '年假', 0.5, '天', '年假0.5天（下午）', '打卡详情',
                                               day_segment='下午')]
    return calculate_attendance(source, _calendar(), settings=SETTINGS,
                                overrides=[{'workDate': str(adjusted), 'balanceAdjustmentMinutes': 300}])


def test_single_export_matches_calculation_for_every_day(tmp_path):
    """每日明细的净额、餐补与各假种扣减必须与计算结果逐日一致。"""
    report = _single_report()
    workbook = load_workbook(export_report(report, tmp_path), data_only=True)
    details = workbook['每日明细']
    rows = {_as_date(row['日期']): row for row in _rows(details)}
    assert len(rows) == len(report.days)
    for day in report.days:
        row = rows[day.work_date]
        assert row['净剩加班时长'] == (None if day.net_extra_minutes is None else day.net_extra_minutes / 60)
        assert row['餐补金额（元）'] == day.meal_allowance
        assert row['病假实扣'] == day.sick_leave_minutes / 60
        assert row['事假实扣'] == day.personal_leave_minutes / 60
        assert row['年假独立扣减'] == day.annual_leave_minutes / 60
        assert row['工时不足扣减'] == day.shortfall_minutes / 60
        assert row['人工最终净额调整'] == day.balance_adjustment_minutes
    workbook.close()


def test_single_export_leave_and_meal_sheets_match_summary(tmp_path):
    """假勤汇总与餐补明细必须与报告汇总一致。"""
    report = _single_report()
    workbook = load_workbook(export_report(report, tmp_path), data_only=True)
    sheet = workbook['假勤餐补汇总']
    header = [cell.value for cell in sheet[1]]
    assert header == ['假种', '申请时长', '实际扣减', '调休来源', '普通或独立扣减']
    rows = {row[0]: row for row in sheet.iter_rows(min_row=2, values_only=True) if row[0]}
    for item in report.leave_type_summaries:
        row = rows[item['leaveType']]
        assert row[1] == _format_minutes(item['requestedMinutes'])
        assert row[2] == _format_minutes(item['deductedMinutes'])
        if item['leaveType'] in {'病假', '事假'}:
            assert row[3] == _format_minutes(item['compensatoryMinutes'])
            assert row[4] == _format_minutes(item['plainMinutes'])
    meal_days = [day for day in report.days if day.meal_allowance]
    meal_rows = [row for row in sheet.iter_rows(values_only=True)
                 if isinstance(row[0], date) and row[4]]
    assert len(meal_rows) == len(meal_days)
    assert {row[4] for row in meal_rows} == {day.meal_allowance for day in meal_days}
    assert report.meal_allowance == sum(day.meal_allowance for day in report.days)
    workbook.close()


def test_single_export_monthly_sheet_keeps_partial_and_unknown_marks(tmp_path):
    """月度汇总保留区间不完整与待核对标记，不把未知写成 0。"""
    report = _single_report()
    workbook = load_workbook(export_report(report, tmp_path), data_only=True)
    summary = workbook['月度汇总']
    assert summary['A1'].value.startswith('考勤统计汇总')
    assert ('仅已导入期间' in summary['A1'].value) is report.summary()['isPartial']
    assert summary['I4'].value == '净剩加班时长'
    assert summary['J4'].value == _format_minutes(report.net_extra_minutes)
    assert summary['C4'].value == '实际有效工时'
    assert summary['D4'].value == _format_minutes(report.actual_effective_minutes)
    assert summary['L4'].value == report.attention_day_count
    workbook.close()


def test_team_export_totals_equal_employee_sum_and_keep_unknown(tmp_path):
    """团队汇总等于员工之和，任一员工未知时合计保持空白而不是 0。"""
    known = _single_report('known').to_dict()
    day = date(2026, 11, 3)
    unknown_source = AttendanceSource(Path('unknown.xlsx'), '未知员工', 'unknown', day, day, [])
    unknown_source.leave_records = [_leave(day, '病假', 2, 'unknown')]
    unknown = calculate_attendance(unknown_source, _calendar(), settings=SETTINGS).to_dict()
    assert unknown['days'][0]['netExtraMinutes'] is None

    workbook = load_workbook(export_team_reports([known, unknown], tmp_path), data_only=True)
    summary = workbook['团队汇总']
    totals = {row[0]: row for row in summary.iter_rows(min_row=2, values_only=True) if row[0]}
    net_row = totals['净剩（分钟）']
    assert net_row[1] == known['summary']['netExtraMinutes']
    assert net_row[2] is None
    assert net_row[3] is None
    extra_row = totals['加班（分钟）']
    assert extra_row[3] == extra_row[1] + extra_row[2]

    daily = workbook['每日汇总']
    headers = [cell.value for cell in daily[1]]
    net_column = headers.index('净剩（分钟）') + 1
    values = [row[net_column - 1] for row in daily.iter_rows(min_row=2, values_only=True)]
    assert len(values) == len(known['days']) + len(unknown['days'])
    assert None in values and 0 not in [value for value in values if value is None]

    sheet = workbook['测试员工_known']
    employee_headers = [cell.value for cell in sheet[1]]
    employee_rows = {_as_date(row[0]): row for row in sheet.iter_rows(min_row=2, values_only=True)}
    for column, field in (('年假扣减', 'annualLeaveMinutes'), ('事假实扣', 'personalLeaveMinutes'),
                          ('事假占用额度', 'personalRegularMinutes'), ('病假实扣', 'sickLeaveMinutes')):
        index = employee_headers.index(column)
        for day in known['days']:
            assert employee_rows[_as_date(day['workDate'])][index] == day[field]
    workbook.close()
