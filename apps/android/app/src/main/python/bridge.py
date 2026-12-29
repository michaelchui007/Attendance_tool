"""安卓端引擎桥：导入工作簿、离线计算并返回 JSON。"""
from __future__ import annotations

import json
from pathlib import Path


def calculate(paths, output_root, cache_dir, settings=None):
    """合并工作簿、离线计算并导出，返回完整结果 JSON。

    Args:
        paths: 已复制到应用私有目录的工作簿路径列表。
        output_root: 导出目录。
        cache_dir: 节假日缓存目录，避免依赖系统主目录。
        settings: 系统配置，省略时使用引擎默认值。

    Returns:
        报告字典的 JSON 字符串，包含导出文件路径。
    """
    if isinstance(paths, (str, bytes, Path)):
        paths = [paths]
    else:
        paths = list(paths)

    from attendance_engine.calendar import HolidayCalendar
    from attendance_engine.calculator import calculate_attendance
    from attendance_engine.exporter import export_report
    from attendance_engine.importer import merge_workbooks

    source, _ = merge_workbooks([str(path) for path in paths])
    calendar = HolidayCalendar.for_period(
        source.start_date, source.end_date, cache_dir=cache_dir, allow_online=False)
    report = calculate_attendance(source, calendar, settings=settings)
    Path(output_root).mkdir(parents=True, exist_ok=True)
    output = export_report(report, output_root)
    payload = report.to_dict()
    payload['outputPath'] = str(output)
    return json.dumps(payload, ensure_ascii=False)
