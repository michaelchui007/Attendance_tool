from __future__ import annotations

import argparse
import copy
import json
import sys
import threading
import traceback
from time import perf_counter, monotonic
from pathlib import Path
from typing import TextIO

from .calculator import calculate_attendance
from .calendar import HolidayCalendar, prefetch_holiday_data
from .exporter import export_report
from .parser import parse_attendance_workbook
from .importer import SourceCache, merge_workbooks
from .portable import inspect_workbook_state, save_workbook_state
from .team_exporter import export_team_reports

_SOURCE_CACHE = SourceCache()
_CALENDAR_CACHE = {}


def _configure_utf8_stdio() -> None:
    """明确标准输入输出编码，避免冻结程序按 Windows 本地代码页误读路径。"""
    for stream in (sys.stdin, sys.stdout, sys.stderr):
        reconfigure = getattr(stream, "reconfigure", None)
        if reconfigure is not None:
            reconfigure(encoding="utf-8", errors="strict")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(prog="attendance-engine", description="考勤统计计算引擎")
    subparsers = parser.add_subparsers(dest="command", required=True)
    calculate = subparsers.add_parser("calculate", help="读取 Excel、计算并导出结果")
    calculate.add_argument("--input", required=True, nargs="+", help="一个或多个源考勤 Excel 路径")
    calculate.add_argument("--export-root", help="导出根目录，默认源文件旁的 export_report")
    calculate.add_argument("--json-output", help="同时将结果 JSON 写入指定文件")
    calculate.add_argument("--lunch-start", help="午休开始时间 HH:mm，默认 12:00")
    calculate.add_argument("--lunch-end", help="午休结束时间 HH:mm，默认 13:30")
    subparsers.add_parser("serve", help="通过标准输入输出提供常驻 JSON Lines 服务")
    return parser


def _employee_groups(paths: list[str], progress=None) -> dict[tuple[str, str], list[str]]:
    """按姓名和账号拆分文件，单次解析后由各员工合并流程复用缓存。"""
    groups: dict[tuple[str, str], list[str]] = {}
    for index, value in enumerate(paths):
        source, _, _ = _SOURCE_CACHE.read(Path(value).expanduser().resolve())
        groups.setdefault((source.employee_name, source.employee_account), []).append(value)
        if progress:
            progress('parse', index + 1, len(paths), f'正在识别第 {index + 1}/{len(paths)} 份报表的员工')
    return groups


def _sum_values(items: list[dict], key: str):
    """汇总可空指标，任一员工结果未知时保持未知。"""
    values = [item.get(key) for item in items]
    return None if any(value is None for value in values) else sum(values)


def _multi_payload(reports: list[dict]) -> dict:
    """生成多员工总览，同时保留每名员工的完整日结果和导出路径。"""
    summary_keys = [
        'requiredStandardMinutes', 'actualEffectiveMinutes', 'extraMinutes',
        'compensatoryLeaveMinutes', 'netExtraMinutes', 'shortfallMinutes',
        'leaveRequestedMinutes', 'sickLeaveMinutes', 'annualLeaveMinutes',
        'annualNonOffsetMinutes', 'annualCoveredMinutes', 'otherLeaveMinutes', 'generalLeaveRequestedMinutes',
        'sickCompensatoryMinutes', 'sickRegularMinutes',
        'personalLeaveMinutes', 'personalCompensatoryMinutes', 'personalRegularMinutes', 'mealAllowance',
        'mealDayCount', 'normalDayCount', 'abnormalDayCount', 'attentionDayCount',
        'resolvedDayCount',
    ]
    summaries = [report['summary'] for report in reports]
    summary = {key: _sum_values(summaries, key) for key in summary_keys}
    summary.update({
        'employeeCount': len(reports),
        'requiresReview': any(item['requiresReview'] for item in summaries),
        'isPartial': any(item.get('isPartial') for item in summaries),
    })
    leave_types: dict[str, dict[str, int | None]] = {}
    for item in summaries:
        for row in item.get('leaveTypeSummaries', []):
            target = leave_types.setdefault(row['leaveType'], {
                'requestedMinutes': 0, 'deductedMinutes': 0, 'compensatoryMinutes': 0, 'plainMinutes': 0,
            })
            for key in target:
                value = row.get(key)
                target[key] = None if target[key] is None or value is None else target[key] + value
    summary['leaveTypeSummaries'] = [{'leaveType': key, **value} for key, value in sorted(leave_types.items())]
    months = sorted({month['month'] for report in reports for month in report['monthlySummaries']})
    monthly = []
    for month in months:
        subset = [next(item for item in report['monthlySummaries'] if item['month'] == month)
                  for report in reports if any(item['month'] == month for item in report['monthlySummaries'])]
        row = {key: _sum_values(subset, key) for key in summary_keys}
        row.update({'month': month, 'requiresReview': any(item['requiresReview'] for item in subset),
                    'isPartial': any(item.get('isPartial') for item in subset)})
        monthly.append(row)
    sources = []
    conflicts = []
    for report in reports:
        employee = report['employee']
        sources.extend({**item, 'employee': employee} for item in report['sources'])
        conflicts.extend({**item, 'employee': employee} for item in report['conflicts'])
    return {
        'success': True,
        'multiEmployee': True,
        'employeeCount': len(reports),
        'employees': reports,
        'period': {
            'startDate': min(report['period']['startDate'] for report in reports),
            'endDate': max(report['period']['endDate'] for report in reports),
        },
        'summary': summary,
        'monthlySummaries': monthly,
        'sources': sources,
        'conflicts': conflicts,
        'outputPath': None,
        'outputPaths': [report['outputPath'] for report in reports if report['outputPath']],
        'exportBlocked': any(report['exportBlocked'] for report in reports),
        'coverage': {
            'coveredDayCount': sum(report['coverage']['coveredDayCount'] for report in reports),
            'missingDates': sorted({day for report in reports for day in report['coverage']['missingDates']}),
        },
    }


def _run_multi_calculate(args: argparse.Namespace, groups: dict[tuple[str, str], list[str]]) -> dict:
    """逐员工应用独立修订和来源选择，避免同日期跨员工串改。"""
    reports = []
    overrides = getattr(args, 'overrides', None) or []
    if not isinstance(overrides, list):
        raise ValueError('考勤修订必须为列表')
    for (name, account), paths in groups.items():
        selected = []
        for item in overrides:
            if not isinstance(item, dict) or item.get('employeeAccount') != account:
                continue
            if item.get('employeeName') not in (None, name):
                raise ValueError('修订的员工姓名与账号不一致')
            selected.append(item)
        choices_by_employee = getattr(args, 'source_choices_by_employee', None)
        choices = choices_by_employee.get(account) if isinstance(choices_by_employee, dict) else getattr(args, 'source_choices', None)
        child = copy.copy(args)
        child.input_paths = paths
        child.overrides = selected
        child.source_choices = choices
        child.expected_employee = {'name': name, 'account': account}
        child._single_employee = True
        # 团队 JSON 由外层统一写入，避免最后一名员工覆盖团队结果。
        child.json_output = None
        reports.append(run_calculate(child))
    payload = _multi_payload(reports)
    if not payload['exportBlocked']:
        team_path = export_team_reports(reports, getattr(args, 'export_root', None))
        payload['outputPath'] = str(team_path)
        payload['outputPaths'].append(str(team_path))
    return payload


def run_calculate(args: argparse.Namespace) -> dict:
    """复用已解析文件及日历，批量合并后计算，冲突未处理时禁止导出。"""
    started = perf_counter()
    progress = getattr(args, 'progress', None)
    paths = getattr(args, 'input_paths', None) or args.input
    if isinstance(paths, str):
        paths = [paths]
    if not getattr(args, '_single_employee', False):
        groups = _employee_groups(paths, progress)
        if len(groups) > 1:
            payload = _run_multi_calculate(args, groups)
            if getattr(args, 'json_output', None):
                output = Path(args.json_output).expanduser().resolve()
                output.parent.mkdir(parents=True, exist_ok=True)
                output.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding='utf-8')
            return payload
    source, cache_hits = merge_workbooks(paths, cache=_SOURCE_CACHE,
                                        source_choices=getattr(args, 'source_choices', None), progress=progress)
    expected_employee = getattr(args, 'expected_employee', None)
    if expected_employee is not None:
        if not isinstance(expected_employee, dict) or (expected_employee.get('name'), expected_employee.get('account')) != (source.employee_name, source.employee_account):
            raise ValueError('源文件员工已改变，不能将原有人工修订应用到新员工；请清空文件集后重新导入')
    parsed = perf_counter()
    if progress:
        progress('calendar', len(paths), len(paths), '正在加载工作日历')
    key = (source.start_date, source.end_date)
    cached_calendar = _CALENDAR_CACHE.get(key)
    if cached_calendar and monotonic() - cached_calendar[0] < 86400:
        holiday_calendar = cached_calendar[1]
    else:
        holiday_calendar = HolidayCalendar.for_period(source.start_date, source.end_date)
        _CALENDAR_CACHE[key] = (monotonic(), holiday_calendar)
        if len(_CALENDAR_CACHE) > 16:
            del _CALENDAR_CACHE[next(iter(_CALENDAR_CACHE))]
    calendar_loaded = perf_counter()
    if progress:
        progress('calculate', len(paths), len(paths), '正在计算每日工时与调休')
    report = calculate_attendance(
        source, holiday_calendar, overrides=getattr(args, "overrides", None),
        lunch_start=getattr(args, "lunch_start", None), lunch_end=getattr(args, "lunch_end", None),
        settings=getattr(args, "settings", None),
    )
    calculated = perf_counter()
    if not any(not item['resolved'] for item in source.conflicts):
        if progress:
            progress('export', len(paths), len(paths), '正在导出统计结果')
        export_report(report, args.export_root)
    finished = perf_counter()
    payload = report.to_dict()
    payload['timings'] = {'parseMs': round((parsed - started) * 1000, 2),
                          'calendarMs': round((calendar_loaded - parsed) * 1000, 2),
                          'calculateMs': round((calculated - calendar_loaded) * 1000, 2),
                          'exportMs': round((finished - calculated) * 1000, 2),
                          'totalMs': round((finished - started) * 1000, 2), 'cacheHits': cache_hits}
    if getattr(args, 'json_output', None):
        output = Path(args.json_output).expanduser().resolve()
        output.parent.mkdir(parents=True, exist_ok=True)
        output.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")
    return payload


def _write_payload(stream: TextIO, payload: dict) -> None:
    stream.write(json.dumps(payload, ensure_ascii=False, separators=(",", ":")) + "\n")
    stream.flush()


def run_server(
    input_stream: TextIO | None = None,
    output_stream: TextIO | None = None,
    error_stream: TextIO | None = None,
    prefetch: bool = True,
) -> int:
    input_stream = input_stream or sys.stdin
    output_stream = output_stream or sys.stdout
    error_stream = error_stream or sys.stderr
    if prefetch:
        threading.Thread(target=prefetch_holiday_data, daemon=True).start()
    _write_payload(output_stream, {"event": "ready", "protocolVersion": 1})

    for raw_line in input_stream:
        if not raw_line.strip():
            continue
        request_id = None
        try:
            request = json.loads(raw_line)
            request_id = request.get("requestId")
            command = request.get("command")
            if command not in {"calculate", "inspect_workbook_state", "save_workbook_state"}:
                raise ValueError("不支持的 Sidecar 命令")
            input_path = request.get("inputPath")
            input_paths = request.get("inputPaths")
            if input_paths is None:
                if not isinstance(input_path, str) or not input_path.strip():
                    raise ValueError("缺少源考勤 Excel 路径")
            elif not isinstance(input_paths, list) or not input_paths or any(not isinstance(p, str) or not p.strip() for p in input_paths):
                raise ValueError("源文件路径须为非空字符串列表")
            if command != "calculate":
                paths = input_paths if input_paths is not None else [input_path]
                if command == "inspect_workbook_state":
                    payload = inspect_workbook_state(paths)
                else:
                    payload = save_workbook_state(paths, request.get('settings'), request.get('overrides', []),
                                                  request.get('expectedEmployee'), request.get('expectedSources'))
                if request_id is not None:
                    payload['requestId'] = request_id
                _write_payload(output_stream, payload)
                continue
            output_root = request.get("outputRoot")
            if output_root is not None and not isinstance(output_root, str):
                raise ValueError("输出目录必须是字符串")
            def report_progress(stage, current, total, message):
                """在最终结果前发送同一请求的进度事件。"""
                _write_payload(output_stream, {'event': 'progress', 'requestId': request_id,
                                               'stage': stage, 'current': current, 'total': total, 'message': message})

            payload = run_calculate(
                argparse.Namespace(
                    input=input_path, export_root=output_root, json_output=None,
                    overrides=request.get("overrides"), lunch_start=request.get("lunchStart"),
                    lunch_end=request.get("lunchEnd"),
                    input_paths=input_paths, settings=request.get('settings'),
                    source_choices=request.get('sourceChoices'), progress=report_progress,
                    source_choices_by_employee=request.get('sourceChoicesByEmployee'),
                    expected_employee=request.get('expectedEmployee'),
                )
            )
        except Exception as exc:  # Protocol boundary: keep the server alive for later requests.
            traceback.print_exc(file=error_stream)
            payload = {"success": False, "error": str(exc)}
        if request_id is not None:
            payload["requestId"] = request_id
        _write_payload(output_stream, payload)
    return 0


def main(argv: list[str] | None = None) -> int:
    _configure_utf8_stdio()
    parser = build_parser()
    args = parser.parse_args(argv)
    try:
        if args.command == "serve":
            return run_server()
        if args.command == "calculate":
            payload = run_calculate(args)
        else:
            parser.error("未知命令")
            return 2
        _write_payload(sys.stdout, payload)
        return 0
    except Exception as exc:  # CLI boundary: return structured failure to the desktop shell.
        traceback.print_exc(file=sys.stderr)
        _write_payload(sys.stdout, {"success": False, "error": str(exc)})
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
