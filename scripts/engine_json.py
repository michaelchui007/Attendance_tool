"""生成 Android Kotlin 引擎差分测试使用的 Python 基准 JSON。

脚本只读取源工作簿，不导出统计结果，也不访问在线节假日服务。输出会排除
本机绝对路径、缓存命中数等环境相关字段，使同一组文件在不同电脑上得到
相同的 canonical JSON。

用法：
    python scripts/engine_json.py 报表1.xlsx [报表2.xlsx ...]
    python scripts/engine_json.py 报表1.xlsx --output expected.json
    python scripts/engine_json.py 报表1.xlsx 报表2.xlsx \
        --source-choice 2026-12-25=0123456789abcdef
"""
from __future__ import annotations

import argparse
import json
import sys
from datetime import date
from pathlib import Path
from tempfile import TemporaryDirectory
from typing import Any

PROJECT_ROOT = Path(__file__).resolve().parents[1]
if str(PROJECT_ROOT) not in sys.path:
    sys.path.insert(0, str(PROJECT_ROOT))

from attendance_engine.calculator import calculate_attendance  # noqa: E402
from attendance_engine.calendar import HolidayCalendar  # noqa: E402
from attendance_engine.importer import merge_workbooks  # noqa: E402
from attendance_engine.schedules import normalize_settings  # noqa: E402

SCHEMA_VERSION = 1


def build_parser() -> argparse.ArgumentParser:
    """构建命令行参数。

    Returns:
        已配置输入路径、输出路径和来源选择的解析器。
    """
    parser = argparse.ArgumentParser(
        prog="engine_json",
        description="使用桌面端 Python 引擎生成 Android 差分测试基准 JSON",
    )
    parser.add_argument("paths", nargs="+", help="同一员工的一个或多个 .xlsx 源报表")
    parser.add_argument("--output", help="输出 JSON 路径；省略时写入标准输出")
    parser.add_argument(
        "--source-choice",
        action="append",
        default=[],
        metavar="WORK_DATE=SOURCE_ID",
        help="按日期指定冲突来源，可重复传入",
    )
    return parser


def parse_source_choices(values: list[str]) -> dict[str, str]:
    """解析并校验按日期指定的来源选择。

    Args:
        values: ``WORK_DATE=SOURCE_ID`` 形式的命令行参数。

    Returns:
        日期 ISO 字符串到来源内容标识的映射。

    Raises:
        ValueError: 参数格式、日期或来源标识无效。
    """
    choices: dict[str, str] = {}
    for value in values:
        work_date, separator, source_id = value.partition("=")
        if not separator or not work_date.strip() or not source_id.strip():
            raise ValueError(f"来源选择格式无效：{value}")
        try:
            normalized_date = date.fromisoformat(work_date.strip()).isoformat()
        except ValueError as exc:
            raise ValueError(f"来源选择日期无效：{work_date}") from exc
        normalized_id = source_id.strip()
        if len(normalized_id) != 16 or any(item not in "0123456789abcdef" for item in normalized_id):
            raise ValueError(f"来源标识须为 16 位小写十六进制：{source_id}")
        if normalized_date in choices and choices[normalized_date] != normalized_id:
            raise ValueError(f"{normalized_date} 重复指定了不同的来源")
        choices[normalized_date] = normalized_id
    return choices


def _sources(items: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """规范化记录来源，移除本机路径并固定排序。

    Args:
        items: 引擎记录携带的来源列表。

    Returns:
        只保留内容标识、文件名、工作表和行号的稳定列表。
    """
    normalized = [
        {
            "sourceId": item["sourceId"],
            "name": item["name"],
            "sourceSheet": item["sourceSheet"],
            "sourceRow": item["sourceRow"],
        }
        for item in items
    ]
    return sorted(
        normalized,
        key=lambda item: (
            item["sourceId"],
            item["sourceSheet"],
            item["sourceRow"],
            item["name"],
        ),
    )


def _source_files(items: list[dict[str, Any]]) -> list[dict[str, Any]]:
    """规范化参与合并的文件描述。

    Args:
        items: ``merge_workbooks`` 生成的文件列表。

    Returns:
        不含绝对路径和缓存状态的稳定文件列表。
    """
    return [
        {
            "inputIndex": index,
            "id": item["id"],
            "name": item["name"],
            "startDate": item["startDate"],
            "endDate": item["endDate"],
            "duplicateOf": item["duplicateOf"],
            "generatedAt": item["generatedAt"],
        }
        for index, item in enumerate(items, start=1)
    ]


def _punches(items: list[Any]) -> list[dict[str, Any]]:
    """规范化合并后的打卡记录。

    Args:
        items: 合并后的打卡记录。

    Returns:
        可与 Kotlin 解析器逐字段比较的记录列表。
    """
    return [
        {
            "employeeName": item.employee_name,
            "employeeAccount": item.employee_account,
            "timestamp": item.timestamp.isoformat(timespec="minutes"),
            "workDate": item.work_date.isoformat(),
            "punchType": item.punch_type.value,
            "location": item.location,
            "status": item.status,
            "sourceRow": item.source_row,
            "sources": _sources(item.sources),
        }
        for item in items
    ]


def _compensatory_leaves(items: list[Any]) -> list[dict[str, Any]]:
    """规范化合并后的调休申请记录。

    Args:
        items: 合并后的调休申请。

    Returns:
        可与 Kotlin 解析器逐字段比较的记录列表。
    """
    return [
        {
            "workDate": item.work_date.isoformat(),
            "minutes": item.minutes,
            "description": item.description,
            "sourceSheet": item.source_sheet,
            "sourceRow": item.source_row,
            "startAt": item.start_at.isoformat(timespec="minutes") if item.start_at else None,
            "endAt": item.end_at.isoformat(timespec="minutes") if item.end_at else None,
            "parseWarning": item.parse_warning,
            "itemIndex": item.item_index,
            "sources": _sources(item.sources),
        }
        for item in items
    ]


def _general_leaves(items: list[Any]) -> list[dict[str, Any]]:
    """规范化合并后的非调休申请记录。

    Args:
        items: 合并后的病假、事假、年假等申请。

    Returns:
        可与 Kotlin 解析器逐字段比较的记录列表。
    """
    return [
        {
            "workDate": item.work_date.isoformat(),
            "leaveType": item.leave_type,
            "quantity": item.quantity,
            "unit": item.unit,
            "description": item.description,
            "sourceSheet": item.source_sheet,
            "sourceRow": item.source_row,
            "startAt": item.start_at.isoformat(timespec="minutes") if item.start_at else None,
            "endAt": item.end_at.isoformat(timespec="minutes") if item.end_at else None,
            "daySegment": item.day_segment,
            "parseWarning": item.parse_warning,
            "itemIndex": item.item_index,
            "sources": _sources(item.sources),
        }
        for item in items
    ]


def _day(item: Any) -> dict[str, Any]:
    """规范化单日计算结果。

    Args:
        item: Python 引擎生成的单日结果。

    Returns:
        包含工时、假勤、净额、餐补和待处理状态的稳定字典。
    """
    return {
        "workDate": item.work_date.isoformat(),
        "weekday": "一二三四五六日"[item.work_date.weekday()],
        "dayType": item.day_type.value,
        "status": item.status.value,
        "covered": item.covered,
        "requiredStandardMinutes": item.required_standard_minutes,
        "actualRegularMinutes": item.actual_regular_minutes,
        "actualMinutes": item.actual_effective_minutes,
        "rawDurationMinutes": item.raw_duration_minutes,
        "lunchDeductionMinutes": item.lunch_deduction_minutes,
        "overtimeMinutes": item.extra_minutes,
        "leaveRequestedMinutes": item.leave_requested_minutes,
        "compensatoryDeductionMinutes": item.compensatory_leave_minutes,
        "autoCompensatoryLeaveMinutes": item.auto_compensatory_leave_minutes,
        "shortfallMinutes": item.shortfall_minutes,
        "sickLeaveMinutes": item.sick_leave_minutes,
        "sickCompensatoryMinutes": item.sick_compensatory_minutes,
        "sickRegularMinutes": item.sick_regular_minutes,
        "personalLeaveMinutes": item.personal_leave_minutes,
        "personalCompensatoryMinutes": item.personal_compensatory_minutes,
        "personalRegularMinutes": item.personal_regular_minutes,
        "annualLeaveMinutes": item.annual_leave_minutes,
        "annualNonOffsetMinutes": item.annual_non_offset_minutes,
        "annualCoveredMinutes": item.annual_covered_minutes,
        "otherLeaveMinutes": item.other_leave_minutes,
        "generalLeaveRequestedMinutes": item.general_leave_requested_minutes,
        "generalLeaveRequestedByType": item.general_leave_requested_by_type,
        "generalLeaveDeductedByType": item.general_leave_deducted_by_type,
        "netMinutes": item.net_extra_minutes,
        "autoNetMinutes": item.auto_net_extra_minutes,
        "balanceAdjustmentMinutes": item.balance_adjustment_minutes,
        "balanceAdjustmentReason": item.balance_adjustment_reason,
        "mealAllowance": item.meal_allowance,
        "firstCheckIn": item.first_check_in.isoformat(timespec="minutes") if item.first_check_in else None,
        "lastCheckOut": item.last_check_out.isoformat(timespec="minutes") if item.last_check_out else None,
        "originalFirstCheckIn": (
            item.original_first_check_in.isoformat(timespec="minutes")
            if item.original_first_check_in else None
        ),
        "originalLastCheckOut": (
            item.original_last_check_out.isoformat(timespec="minutes")
            if item.original_last_check_out else None
        ),
        "sourceIds": item.source_ids,
        "scheduleSource": item.schedule_source,
        "requiresReview": item.requires_review,
        "needsAttention": item.needs_attention,
        "resolutionStatus": item.resolution_status,
        "attentionReasons": item.attention_reasons,
        "isEdited": item.is_edited,
        "isLeaveEdited": item.is_leave_edited,
        "isBalanceEdited": item.is_balance_edited,
        "leaveReason": item.leave_reason,
    }


def build_payload(paths: list[str], source_choices: dict[str, str]) -> dict[str, Any]:
    """合并报表并按默认设置生成 canonical JSON 数据。

    Args:
        paths: 同一员工的一个或多个源报表路径。
        source_choices: 按日期指定的冲突来源。

    Returns:
        可直接序列化的完整基准数据。

    Raises:
        ValueError: 报表无法读取、员工不一致或来源选择无效。
        HolidayDataUnavailableError: 内置节假日数据不覆盖统计年份。
    """
    source, _ = merge_workbooks(paths, source_choices=source_choices or None)
    with TemporaryDirectory(prefix="attendance-engine-json-") as cache_dir:
        calendar = HolidayCalendar.for_period(
            source.start_date,
            source.end_date,
            cache_dir=cache_dir,
            allow_online=False,
        )
    report = calculate_attendance(source, calendar)
    return {
        "schemaVersion": SCHEMA_VERSION,
        "employee": {
            "name": source.employee_name,
            "account": source.employee_account,
        },
        "period": {
            "startDate": source.start_date.isoformat(),
            "endDate": source.end_date.isoformat(),
        },
        "settings": normalize_settings(None),
        "calendarMode": "offline-builtin",
        "calendar": calendar.to_dict(),
        "sources": _source_files(source.files),
        "conflicts": source.conflicts,
        "sourceChoices": source.source_choices,
        "coverage": {
            "coveredDates": sorted(item.isoformat() for item in source.covered_dates or set()),
            "coveredDayCount": len(source.covered_dates or set()),
            "missingDates": [
                item.work_date.isoformat() for item in report.days if not item.covered
            ],
        },
        "sourceData": {
            "punches": _punches(source.records),
            "compensatoryLeaves": _compensatory_leaves(source.compensatory_leave_records),
            "generalLeaves": _general_leaves(source.leave_records),
        },
        "days": [_day(item) for item in report.days],
        "summary": report.summary(),
        "monthlySummaries": report.monthly_summaries(),
        "exportBlocked": any(not item["resolved"] for item in source.conflicts),
    }


def write_payload(payload: dict[str, Any], output: str | None) -> None:
    """以稳定键序和 UTF-8 编码写出 JSON。

    Args:
        payload: 已生成的基准数据。
        output: 输出路径；为空时写入标准输出。
    """
    text = json.dumps(
        payload,
        ensure_ascii=False,
        sort_keys=True,
        separators=(",", ":"),
        allow_nan=False,
    )
    if output is None:
        sys.stdout.write(text + "\n")
        return
    target = Path(output).expanduser().resolve()
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(text + "\n", encoding="utf-8")


def main() -> int:
    """执行命令行入口。

    Returns:
        成功返回 0，报表或参数错误返回 1。
    """
    args = build_parser().parse_args()
    try:
        source_paths = [str(Path(value).expanduser()) for value in args.paths]
        if args.output:
            output_path = Path(args.output).expanduser().resolve()
            if any(output_path == Path(value).expanduser().resolve() for value in source_paths):
                raise ValueError("输出路径不能覆盖源报表")
        payload = build_payload(source_paths, parse_source_choices(args.source_choice))
        write_payload(payload, args.output)
    except Exception as exc:  # noqa: BLE001 - CLI 需要把引擎错误统一转为可读文本
        print(f"engine_json: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
