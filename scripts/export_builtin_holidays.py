"""把内置日历库的节假日与调休上班日导出为安卓引擎使用的 JSON 资源。

用法：
    python scripts/export_builtin_holidays.py 输出.json
"""
from __future__ import annotations

import argparse
import json
from pathlib import Path

import chinese_calendar
from chinese_calendar.constants import holidays, workdays


def main() -> int:
    parser = argparse.ArgumentParser(description="导出内置节假日数据")
    parser.add_argument("output", type=Path, help="输出 JSON 路径")
    args = parser.parse_args()
    payload = {
        "source": f"chinese-calendar {chinese_calendar.__version__}",
        "holidays": {day.isoformat(): name for day, name in sorted(holidays.items())},
        "workdays": {day.isoformat(): name for day, name in sorted(workdays.items())},
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(payload, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    print(f"已导出 {len(payload['holidays'])} 个节假日、{len(payload['workdays'])} 个调休上班日：{args.output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
