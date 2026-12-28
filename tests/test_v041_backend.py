"""v0.4.1 后端关键业务链路的低冗余回归测试。"""
from __future__ import annotations

import argparse
import json
from datetime import date, datetime
from pathlib import Path

import pytest
from openpyxl import Workbook
from openpyxl import load_workbook

from attendance_engine import cli
from attendance_engine.calculator import calculate_attendance
from attendance_engine.exporter import export_report
from attendance_engine.calendar import HolidayCalendar
from attendance_engine.importer import merge_workbooks
from attendance_engine.models import AttendanceSource, GeneralLeaveRecord, PunchRecord, PunchType
from attendance_engine.parser import parse_attendance_workbook
from attendance_engine.portable import inspect_workbook_state, save_workbook_state


def _calendar() -> HolidayCalendar:
    """提供固定年度日历，测试不访问网络。"""
    return HolidayCalendar(online_years={2026})


def _book(path: Path, employee: str, account: str, rows: list[tuple], *, generated: str = '2026-12-23 17:09') -> Path:
    """生成最小企业微信结构，不写入任何真实员工资料。"""
    wb = Workbook()
    summary = wb.active
    summary.title = '概况统计与打卡明细'
    detail = wb.create_sheet('打卡详情')
    detail['A2'] = f'统计时间:12-08 ～ 12-11 制表时间:{generated}(UTC+8)'
    summary['A2'] = detail['A2'].value
    for number, values in enumerate(rows, 5):
        work_date, kind, stamp, leave = values
        for column, value in enumerate([work_date, employee, account, None, None, None, kind, None, stamp, '正常', '测试地点', None, None, None, leave], 1):
            detail.cell(number, column, value)
    for number, work_date in enumerate(sorted({row[0] for row in rows}), 5):
        for column, value in [(1, work_date), (2, employee), (3, account)]:
            summary.cell(number, column, value)
        summary.cell(number, 14, next(row[3] for row in reversed(rows) if row[0] == work_date))
    wb.save(path)
    wb.close()
    return path


def _source(day: date, start: str, end: str) -> AttendanceSource:
    """创建完整上下班来源，便于聚焦净额和餐补边界。"""
    records = [PunchRecord('测试员工', 'tester', datetime.fromisoformat(f'{day}T{start}'), day, PunchType.CHECK_IN, ''),
               PunchRecord('测试员工', 'tester', datetime.fromisoformat(f'{day}T{end}'), day, PunchType.CHECK_OUT, '')]
    return AttendanceSource(Path('source.xlsx'), '测试员工', 'tester', day, day, records)


def test_sick_and_cross_day_allocation_cover_full_and_partial_days():
    """16 小时跨两天病假只扣实际不足，全天病假不再要求补卡。"""
    source = AttendanceSource(Path('source.xlsx'), '测试员工', 'tester', date(2026, 12, 8), date(2026, 12, 9), [
        PunchRecord('测试员工', 'tester', datetime(2026, 12, 9, 14, 25), date(2026, 12, 9), PunchType.CHECK_IN, ''),
        PunchRecord('测试员工', 'tester', datetime(2026, 12, 9, 19, 37), date(2026, 12, 9), PunchType.CHECK_OUT, ''),
    ], leave_records=[GeneralLeaveRecord(date(2026, 12, 8), '病假', 16, '小时', '病假16小时', '打卡详情',
                                        start_at=datetime(2026, 12, 8, 9), end_at=datetime(2026, 12, 9, 18))])
    report = calculate_attendance(source, _calendar(), settings={'lunchStart': '12:00', 'lunchEnd': '13:00'})
    assert [(day.sick_leave_minutes, day.net_extra_minutes) for day in report.days] == [(480, -480), (168, -168)]
    assert not any(day.needs_attention for day in report.days)
    assert report.summary()['leaveTypeSummaries'] == [{'leaveType': '病假', 'requestedMinutes': 960, 'deductedMinutes': 648, 'compensatoryMinutes': 0, 'plainMinutes': 648}]


@pytest.mark.parametrize(('standard', 'annual', 'shortfall'), [(480, 240, 252), (420, 210, 192)])
def test_annual_half_day_is_separate_from_compensatory_leave(tmp_path, standard, annual, shortfall):
    """0.5 天年假按标准半天登记，不与调休或病假混算。"""
    day = date(2026, 12, 11)
    source = _source(day, '08:12', '12:00')
    source.leave_records = [GeneralLeaveRecord(day, '年假', 0.5, '天', '年假0.5天（下午）', '打卡详情', day_segment='下午')]
    result = calculate_attendance(source, _calendar(), settings={
        'standardMinutes': standard, 'lunchStart': '12:00', 'lunchEnd': '13:00',
    }).days[0]
    assert result.actual_effective_minutes == 228
    assert result.annual_leave_minutes == annual and result.compensatory_leave_minutes == 0
    assert result.shortfall_minutes == shortfall
    assert result.annual_non_offset_minutes == 228
    assert result.net_extra_minutes == -shortfall - annual - 228
    report = calculate_attendance(source, _calendar(), settings={
        'standardMinutes': standard, 'lunchStart': '12:00', 'lunchEnd': '13:00',
    })
    destination = export_report(report, tmp_path)
    from openpyxl import load_workbook
    workbook = load_workbook(destination, read_only=True)
    details = workbook['每日明细']
    annual_column = [cell.value for cell in details[1]].index('年假独立扣减') + 1
    assert details.cell(2, annual_column).value == annual / 60
    assert workbook['假勤餐补汇总']['B2'].value == f'{annual // 60}小时{annual % 60:02d}分钟'
    workbook.close()


def test_signed_manual_adjustment_and_meal_thresholds():
    """负调整增加净额；餐补严格超过阈值且每天最多 25 元。"""
    workday = date(2026, 12, 7)
    adjusted = calculate_attendance(_source(workday, '09:00', '18:00'), _calendar(),
                                    settings={'lunchStart': None, 'lunchEnd': None},
                                    overrides=[{'workDate': str(workday), 'balanceAdjustmentMinutes': 120}])
    assert adjusted.days[0].net_extra_minutes == 120
    boundary_source = AttendanceSource(Path('source.xlsx'), '测试员工', 'tester', date(2026, 12, 5), workday, [
        *_source(date(2026, 12, 5), '08:00', '18:00').records,
        *_source(workday, '08:00', '18:00').records,
    ])
    report = calculate_attendance(boundary_source, _calendar(), settings={'lunchStart': None, 'lunchEnd': None})
    assert [report.days[0].extra_minutes, report.days[-1].extra_minutes] == [600, 120]
    assert report.meal_allowance == 0
    boundary_source.records[-1].timestamp = boundary_source.records[-1].timestamp.replace(minute=1)
    boundary_source.records[-1].work_date = workday
    report = calculate_attendance(boundary_source, _calendar(), settings={'lunchStart': None, 'lunchEnd': None})
    assert report.days[-1].net_extra_minutes == 121 and report.days[-1].meal_allowance == 25


def test_multi_employee_results_isolate_same_date_overrides(tmp_path, monkeypatch):
    """多员工保留各自结果，同日人工调整只作用于指定账号。"""
    first = _book(tmp_path / '甲.xlsx', '员工甲', 'a', [('2026/12/08', '上班', '09:00', '--'), ('2026/12/08', '下班', '18:00', '--')])
    second = _book(tmp_path / '乙.xlsx', '员工甲', 'b', [('2026/12/08', '上班', '09:00', '--'), ('2026/12/08', '下班', '18:00', '--')])
    monkeypatch.setattr(cli, '_SOURCE_CACHE', cli.SourceCache())
    args = argparse.Namespace(input_paths=[str(first), str(second)], overrides=[{
        'workDate': '2026-12-08', 'employeeAccount': 'a', 'balanceAdjustmentMinutes': -60,
    }], export_root=str(tmp_path / '导出'), settings={'lunchStart': None, 'lunchEnd': None},
        source_choices=None, source_choices_by_employee=None, progress=None, expected_employee=None,
        lunch_start=None, lunch_end=None, json_output=str(tmp_path / '团队结果.json'))
    result = cli.run_calculate(args)
    assert result['multiEmployee'] and result['employeeCount'] == 2
    by_account = {item['employee']['account']: item for item in result['employees']}
    assert by_account['a']['days'][0]['netExtraMinutes'] == -60
    assert by_account['b']['days'][0]['netExtraMinutes'] == 60
    assert result['summary']['netExtraMinutes'] == 0 and len(result['outputPaths']) == 3
    saved = json.loads((tmp_path / '团队结果.json').read_text(encoding='utf-8'))
    assert saved['multiEmployee'] is True and saved['employeeCount'] == 2
    from openpyxl import load_workbook
    workbook = load_workbook(result['outputPath'], read_only=True)
    assert {'团队汇总', '每日汇总', '餐补明细', '来源清单'} <= set(workbook.sheetnames)
    workbook.close()


def test_older_export_wins_overlap_and_manual_choice_still_works(tmp_path):
    """重叠记录默认采用较早制表时间，仍允许用户显式改用新版本。"""
    old = _book(tmp_path / '旧.xlsx', '测试员工', 'tester', [('2026/12/08', '上班', '08:00', '--'), ('2026/12/08', '下班', '17:00', '--')], generated='2026-12-20 10:00')
    new = _book(tmp_path / '新.xlsx', '测试员工', 'tester', [('2026/12/08', '上班', '09:00', '--'), ('2026/12/08', '下班', '18:00', '--')], generated='2026-12-23 10:00')
    for paths in ([str(new), str(old)], [str(old), str(new)]):
        source, _ = merge_workbooks(paths)
        conflict = source.conflicts[0]
        assert conflict['resolved'] and conflict['automatic']
        selected = source.files[[item['id'] for item in source.files].index(conflict['selectedSourceId'])]
        assert selected['name'] == '旧.xlsx'
        report = calculate_attendance(source, _calendar(), settings={'lunchStart': None, 'lunchEnd': None})
        assert report.days[0].first_check_in.hour == 8
        assert report.days[0].last_check_out.hour == 17
    chosen_new = next(item['id'] for item in source.files if item['name'] == '新.xlsx')
    source, _ = merge_workbooks([str(new), str(old)], source_choices={'2026-12-08': chosen_new})
    report = calculate_attendance(source, _calendar(), settings={'lunchStart': None, 'lunchEnd': None})
    assert report.days[0].first_check_in.hour == 9
    assert report.days[0].last_check_out.hour == 18


def test_parser_preserves_leave_types_and_deduplicates_sheets(tmp_path):
    """概况和明细的同一病假、年假申请只保留一份原始记录。"""
    path = _book(tmp_path / '假勤.xlsx', '测试员工', 'tester', [
        ('2026/12/08', '上班', '--', '病假16.0小时（12/8 09:00 - 12/9 18:00）'),
        ('2026/12/09', '上班', '14:25', '病假16.0小时（12/8 09:00 - 12/9 18:00）'),
        ('2026/12/11', '上班', '08:12', '补卡申请（12-11 12:00）、年假0.5天（12/11 下午 - 12/11 下午）'),
    ])
    # 本用例只使用详情表，避免把不同日期误当作相同源行。
    source = parse_attendance_workbook(path)
    assert [(item.leave_type, item.quantity, item.unit) for item in source.leave_records] == [
        ('病假', 16, '小时'), ('病假', 16, '小时'), ('年假', 0.5, '天'),
    ]
    assert source.leave_records[-1].day_segment == '下午' and not source.leave_records[-1].parse_warning


def test_sick_compensation_source_uses_month_balance_without_double_deduction():
    """后续加班可回补前面病假，来源拆分不再次影响净额。"""
    first, second = date(2026, 11, 5), date(2026, 11, 6)
    source = AttendanceSource(Path('source.xlsx'), '测试员工', 'tester', first, second, [
        PunchRecord('测试员工', 'tester', datetime(2026, 12, 9, 8), second, PunchType.CHECK_IN, ''),
        PunchRecord('测试员工', 'tester', datetime(2026, 12, 10, 0), second, PunchType.CHECK_OUT, ''),
    ], leave_records=[GeneralLeaveRecord(first, '病假', 8, '小时', '病假8小时', '打卡详情',
                                       start_at=datetime(2026, 11, 5, 9), end_at=datetime(2026, 11, 5, 18))])
    report = calculate_attendance(source, _calendar(), settings={'lunchStart': None, 'lunchEnd': None})
    assert report.days[0].sick_compensatory_minutes == 480 and report.days[0].sick_regular_minutes == 0
    assert report.net_extra_minutes == 0
    assert report.summary()['sickCompensatoryMinutes'] == 480
    source.records[-1] = PunchRecord('测试员工', 'tester', datetime(2026, 12, 9, 20), second, PunchType.CHECK_OUT, '')
    report = calculate_attendance(source, _calendar(), settings={'lunchStart': None, 'lunchEnd': None})
    assert report.days[0].sick_compensatory_minutes == 240 and report.days[0].sick_regular_minutes == 240
    assert report.net_extra_minutes == -240
    # 次月余额不能跨月回补本次病假，月度来源拆分保持独立。
    next_month = date(2026, 12, 7)
    source.end_date = next_month
    source.records.extend(_source(next_month, '08:00', '20:00').records)
    report = calculate_attendance(source, _calendar(), settings={'lunchStart': None, 'lunchEnd': None})
    months = {item['month']: item for item in report.monthly_summaries()}
    assert months['2026-11']['sickCompensatoryMinutes'] == 240
    assert months['2026-11']['sickRegularMinutes'] == 240
    assert months['2026-12']['sickCompensatoryMinutes'] == 0


def test_final_balance_adjustment_portable_roundtrip(tmp_path):
    """schema 2 可恢复正、负和零最终调整，旧字段不承载新语义。"""
    path = _book(tmp_path / '配置.xlsx', '测试员工', 'tester', [('2026/12/08', '上班', '09:00', '--'), ('2026/12/08', '下班', '18:00', '--')])
    source, _ = merge_workbooks([str(path)])
    for value in (120, -120, 0):
        overrides = [{'workDate': '2026-12-08', 'balanceAdjustmentMinutes': value}]
        saved = save_workbook_state([str(path)], {'lunchStart': None, 'lunchEnd': None}, overrides,
                                    {'name': '测试员工', 'account': 'tester'}, source.files)
        assert saved['allSaved']
        inspected = inspect_workbook_state([str(path)])
        state = inspected['files'][0]['state']
        assert state['schemaVersion'] == 2 and state['overrides'] == [{**overrides[0], 'balanceAdjustmentReason': '手动调整', 'leaveReason': '手动调整'}]
        report = calculate_attendance(parse_attendance_workbook(path), _calendar(), overrides=state['overrides'],
                                      settings={'lunchStart': None, 'lunchEnd': None})
        assert report.days[0].net_extra_minutes == value and report.days[0].auto_net_extra_minutes == 60


def test_real_shaped_december_leave_chain_and_export(tmp_path):
    """匿名重建三日反馈，验证解析、日/月结果和导出使用同一口径。"""
    path = _book(tmp_path / '十二月匿名.xlsx', '测试员工', 'tester', [
        ('2026/12/08', '上班', '--', '病假16.0小时（12/8 09:00 - 12/9 18:00）'),
        ('2026/12/08', '下班', '--', '病假16.0小时（12/8 09:00 - 12/9 18:00）'),
        ('2026/12/09', '上班', '14:25', '病假16.0小时（12/8 09:00 - 12/9 18:00）'),
        ('2026/12/09', '下班', '19:37', '病假16.0小时（12/8 09:00 - 12/9 18:00）'),
        ('2026/12/11', '上班', '08:12', '补卡申请（12-11 12:00）、年假0.5天（12/11 下午 - 12/11 下午）'),
        ('2026/12/11', '下班', '12:00', '补卡申请（12-11 12:00）、年假0.5天（12/11 下午 - 12/11 下午）'),
    ])
    original = path.read_bytes()
    report = calculate_attendance(parse_attendance_workbook(path), _calendar(),
                                  settings={'lunchStart': '12:00', 'lunchEnd': '13:00'})
    days = {day.work_date.day: day for day in report.days}
    assert [(days[day].actual_effective_minutes, days[day].net_extra_minutes) for day in (8, 9, 11)] == [
        (None, -480), (312, -168), (228, -720),
    ]
    assert days[11].shortfall_minutes == 252 and days[11].annual_leave_minutes == 240
    assert days[11].annual_non_offset_minutes == 228
    assert report.summary()['leaveTypeSummaries'] == [
        {'leaveType': '年假', 'requestedMinutes': 240, 'deductedMinutes': 240, 'compensatoryMinutes': 0, 'plainMinutes': 240},
        {'leaveType': '病假', 'requestedMinutes': 960, 'deductedMinutes': 648, 'compensatoryMinutes': 0, 'plainMinutes': 648},
    ]
    assert report.net_extra_minutes == sum(day.net_extra_minutes or 0 for day in report.days)
    output = export_report(report, tmp_path / '导出')
    workbook = load_workbook(output, read_only=True, data_only=True)
    assert '假勤餐补汇总' in workbook.sheetnames
    rows = list(workbook['假勤餐补汇总'].iter_rows(values_only=True))
    assert rows[1][:3] == ('年假', '4小时00分钟', '4小时00分钟')
    assert rows[2][:3] == ('病假', '16小时00分钟', '10小时48分钟')
    workbook.close()
    assert path.read_bytes() == original


@pytest.mark.parametrize(('clock', 'expected'), [('18:00', 0), ('18:01', 25)])
def test_weekend_meal_uses_actual_work_over_ten_hours(clock, expected):
    """休息日 600 分钟不发放、601 分钟发放，每天只计一次。"""
    day = date(2026, 12, 6)
    report = calculate_attendance(_source(day, '08:00', clock), _calendar(),
                                  settings={'lunchStart': '12:00', 'lunchEnd': '13:00'})
    assert report.days[0].actual_effective_minutes == (600 if expected == 0 else 601)
    assert report.days[0].meal_allowance == expected
    assert report.meal_day_count == int(expected == 25)


def test_weekend_meal_does_not_follow_manual_balance_or_unknown_work():
    """人工净额不伪造周末出勤，实际工时未知时不能据此发餐补。"""
    day = date(2026, 12, 6)
    source = _source(day, '08:00', '18:01')
    adjusted = calculate_attendance(source, _calendar(), overrides=[{
        'workDate': str(day), 'balanceAdjustmentMinutes': 0,
    }])
    assert adjusted.days[0].actual_effective_minutes == 601
    assert adjusted.days[0].net_extra_minutes == 0
    assert adjusted.days[0].meal_allowance == 25
    source.records = []
    unknown = calculate_attendance(source, _calendar())
    assert unknown.days[0].actual_effective_minutes is None
    assert unknown.days[0].meal_allowance == 0


def test_equal_generation_time_requires_choice_and_personal_leave_follows_gap(tmp_path):
    """同制表时间不猜新旧；事假实扣不超过当日工时缺口，满工时不扣。"""
    rows = [('2026/12/08', '上班', '08:00', '--'), ('2026/12/08', '下班', '17:00', '--')]
    first = _book(tmp_path / '同时间甲.xlsx', '测试员工', 'tester', rows)
    second = _book(tmp_path / '同时间乙.xlsx', '测试员工', 'tester', [
        ('2026/12/08', '上班', '09:00', '--'), ('2026/12/08', '下班', '18:00', '--'),
    ])
    source, _ = merge_workbooks([str(first), str(second)])
    assert source.conflicts[0]['resolved'] is False
    assert source.conflicts[0]['selectedSourceId'] is None

    day = date(2026, 12, 8)
    attendance = _source(day, '09:00', '17:00')
    attendance.leave_records = [GeneralLeaveRecord(day, '事假', 2, '小时', '事假2小时', '打卡详情',
                                                  start_at=datetime(2026, 12, 8, 9), end_at=datetime(2026, 12, 8, 11))]
    report = calculate_attendance(attendance, _calendar(), settings={'lunchStart': None, 'lunchEnd': None})
    assert report.days[0].general_leave_requested_by_type == {'事假': 120}
    assert report.days[0].general_leave_deducted_by_type == {'事假': 0}
    assert report.days[0].other_leave_minutes == 0
    assert report.summary()['leaveTypeSummaries'] == [
        {'leaveType': '事假', 'requestedMinutes': 120, 'deductedMinutes': 0, 'compensatoryMinutes': 0, 'plainMinutes': 0},
    ]


def test_team_export_does_not_turn_unknown_net_into_zero(tmp_path, monkeypatch):
    """任一员工净额未知时，团队总计保持空白，不能伪造为零。"""
    normal = _book(tmp_path / '正常.xlsx', '员工甲', 'a', [
        ('2026/12/08', '上班', '09:00', '--'), ('2026/12/08', '下班', '18:00', '--'),
    ])
    unknown = _book(tmp_path / '待核对.xlsx', '员工乙', 'b', [
        ('2026/12/08', '上班', '--', '调休假16小时'),
        ('2026/12/08', '下班', '--', '调休假16小时'),
    ])
    monkeypatch.setattr(cli, '_SOURCE_CACHE', cli.SourceCache())
    result = cli.run_calculate(argparse.Namespace(
        input_paths=[str(normal), str(unknown)], overrides=[], export_root=str(tmp_path / '团队导出'),
        settings={'lunchStart': None, 'lunchEnd': None}, source_choices=None,
        source_choices_by_employee=None, progress=None, expected_employee=None,
        lunch_start=None, lunch_end=None, json_output=None,
    ))
    assert result['summary']['netExtraMinutes'] is None
    workbook = load_workbook(result['outputPath'], read_only=True, data_only=True)
    rows = {row[0]: row for row in workbook['团队汇总'].iter_rows(values_only=True)}
    assert rows['净剩（分钟）'][-1] is None
    workbook.close()


def test_older_day_wins_when_old_missing_punches_and_new_contains_punches(tmp_path):
    """旧表缺卡与新表补卡不拼接，较早版本决定整天原始记录。"""
    old = _book(tmp_path / '旧缺卡.xlsx', '测试员工', 'tester', [
        ('2026/12/08', '上班', '--', '--'), ('2026/12/08', '下班', '--', '--'),
    ], generated='2026-12-20 10:00')
    new = _book(tmp_path / '新补卡.xlsx', '测试员工', 'tester', [
        ('2026/12/08', '上班', '09:00', '--'), ('2026/12/08', '下班', '18:00', '--'),
    ], generated='2026-12-23 10:00')
    source, _ = merge_workbooks([str(new), str(old)])
    conflict = next(item for item in source.conflicts if item['workDate'] == '2026-12-08')
    assert conflict['resolved'] and conflict['automatic']
    selected = next(item for item in source.files if item['id'] == conflict['selectedSourceId'])
    assert selected['name'] == '旧缺卡.xlsx'
    day = next(item for item in calculate_attendance(source, _calendar()).days
               if item.work_date == date(2026, 12, 8))
    assert day.first_check_in is None and day.last_check_out is None
    assert not day.records


def test_month_summary_distinguishes_partial_calendar_month_from_coverage_gap():
    """月中开始或结束均标记非完整月度，但不能伪称为文件日期缺口。"""
    source = AttendanceSource(Path('source.xlsx'), '测试员工', 'tester',
                              date(2026, 12, 8), date(2026, 12, 11), [])
    report = calculate_attendance(source, _calendar())
    month = report.monthly_summaries()[0]
    assert month['isPartial'] is True
    assert month['hasCoverageGaps'] is False
    assert report.summary()['isPartial'] is False
