"""多员工统计工作簿导出，保持团队汇总与个人明细可追溯。"""
from __future__ import annotations

from datetime import datetime
import json
import os
from pathlib import Path
import re
import tempfile

from openpyxl import Workbook
from openpyxl.styles import Alignment, Font, PatternFill

_HEADER_FILL = PatternFill('solid', fgColor='16324F')
_HEADER_FONT = Font(color='FFFFFF', bold=True)
_TITLE_FONT = Font(size=16, bold=True, color='16324F')


def _optional_total(values: list[int | None]) -> int | None:
    """任一员工结果未知时保持未知，不能按零生成团队合计。"""
    return None if any(value is None for value in values) else sum(value or 0 for value in values)


def _style_header(sheet, row: int = 1) -> None:
    """统一表头样式和筛选，便于管理员核对大表。"""
    for cell in sheet[row]:
        cell.fill = _HEADER_FILL
        cell.font = _HEADER_FONT
        cell.alignment = Alignment(horizontal='center', vertical='center')
    if sheet.max_column:
        sheet.auto_filter.ref = f'A{row}:{sheet.cell(row, sheet.max_column).coordinate}'
    sheet.freeze_panes = f'A{row + 1}'


def _autosize(sheet) -> None:
    """按中英文显示宽度设置有界列宽。"""
    for column in sheet.columns:
        letter = column[0].column_letter
        width = max((sum(2 if ord(char) > 127 else 1 for char in str(cell.value or '')) for cell in column), default=8)
        sheet.column_dimensions[letter].width = min(max(width + 2, 10), 42)


def _sheet_name(name: str, account: str, used: set[str]) -> str:
    """生成合法且稳定的员工工作表名。"""
    base = re.sub(r'[\\/*?:\[\]]', '_', f'{name}_{account or "无账号"}')[:28] or '员工'
    candidate = base
    index = 2
    while candidate in used:
        candidate = f'{base[:25]}_{index}'
        index += 1
    used.add(candidate)
    return candidate


def export_team_reports(reports: list[dict], export_root: str | Path | None = None) -> Path:
    """导出团队汇总、每日数据、餐补、来源和每位员工明细。

    Args:
        reports: 各员工独立计算后的完整结果，不修改这些结果。
        export_root: 输出目录；省略时使用首个源文件旁的 export_report，避免依赖进程工作目录。

    Returns:
        原子写入完成的团队工作簿路径。
    """
    if not reports:
        raise ValueError('团队导出至少需要一名员工')
    if export_root:
        output = Path(export_root).expanduser().resolve()
    else:
        first_sources = reports[0].get('sources') or []
        base = Path(first_sources[0]['path']).parent if first_sources else Path.cwd()
        output = base / 'export_report'
    output.mkdir(parents=True, exist_ok=True)
    timestamp = datetime.now().strftime('%Y%m%d_%H%M%S')
    destination = output / f'团队考勤统计_{timestamp}.xlsx'
    suffix = 2
    while destination.exists():
        destination = output / f'团队考勤统计_{timestamp}-{suffix}.xlsx'
        suffix += 1

    wb = Workbook()
    summary = wb.active
    summary.title = '团队汇总'
    summary.append(['指标', *[f"{item['employee']['name']}（{item['employee']['account'] or '无账号'}）" for item in reports], '团队合计'])
    rows = [
        ('统计开始', [item['period']['startDate'] for item in reports], min(item['period']['startDate'] for item in reports)),
        ('统计结束', [item['period']['endDate'] for item in reports], max(item['period']['endDate'] for item in reports)),
        ('应计标准（分钟）', [item['summary']['requiredStandardMinutes'] for item in reports], sum(item['summary']['requiredStandardMinutes'] for item in reports)),
        ('实际有效（分钟）', [item['summary']['actualEffectiveMinutes'] for item in reports], sum(item['summary']['actualEffectiveMinutes'] for item in reports)),
        ('加班（分钟）', [item['summary']['extraMinutes'] for item in reports], sum(item['summary']['extraMinutes'] for item in reports)),
        ('调休扣减（分钟）', [item['summary']['compensatoryLeaveMinutes'] for item in reports], _optional_total([item['summary']['compensatoryLeaveMinutes'] for item in reports])),
        ('病假实扣（分钟）', [item['summary']['sickLeaveMinutes'] for item in reports], sum(item['summary']['sickLeaveMinutes'] for item in reports)),
        ('病假调休来源（分钟）', [item['summary']['sickCompensatoryMinutes'] for item in reports], sum(item['summary']['sickCompensatoryMinutes'] for item in reports)),
        ('病假普通扣减（分钟）', [item['summary']['sickRegularMinutes'] for item in reports], sum(item['summary']['sickRegularMinutes'] for item in reports)),
        ('事假实扣（分钟）', [item['summary']['personalLeaveMinutes'] for item in reports], sum(item['summary']['personalLeaveMinutes'] for item in reports)),
        ('事假调休来源（分钟）', [item['summary']['personalCompensatoryMinutes'] for item in reports], sum(item['summary']['personalCompensatoryMinutes'] for item in reports)),
        ('事假占用额度（分钟）', [item['summary']['personalRegularMinutes'] for item in reports], sum(item['summary']['personalRegularMinutes'] for item in reports)),
        ('年假独立扣减（分钟）', [item['summary']['annualLeaveMinutes'] for item in reports], sum(item['summary']['annualLeaveMinutes'] for item in reports)),
        ('年假日出勤不计抵（分钟）', [item['summary']['annualNonOffsetMinutes'] for item in reports], sum(item['summary']['annualNonOffsetMinutes'] for item in reports)),
        ('全天年假覆盖标准（分钟）', [item['summary']['annualCoveredMinutes'] for item in reports], sum(item['summary']['annualCoveredMinutes'] for item in reports)),
        ('工时不足（分钟）', [item['summary']['shortfallMinutes'] for item in reports], sum(item['summary']['shortfallMinutes'] for item in reports)),
        ('净剩（分钟）', [item['summary']['netExtraMinutes'] for item in reports], _optional_total([item['summary']['netExtraMinutes'] for item in reports])),
        ('餐补次数', [item['summary']['mealDayCount'] for item in reports], sum(item['summary']['mealDayCount'] for item in reports)),
        ('餐补金额（元）', [item['summary']['mealAllowance'] for item in reports], sum(item['summary']['mealAllowance'] for item in reports)),
        ('待处理天数', [item['summary']['attentionDayCount'] for item in reports], sum(item['summary']['attentionDayCount'] for item in reports)),
        ('数据不完整', ['是' if item['summary'].get('isPartial') else '否' for item in reports], '是' if any(item['summary'].get('isPartial') for item in reports) else '否'),
    ]
    for label, values, total in rows:
        summary.append([label, *values, total])
    summary['A1'].font = _TITLE_FONT
    _style_header(summary)
    _autosize(summary)

    daily = wb.create_sheet('每日汇总')
    daily.append(['日期', '姓名', '账号', '日期类型', '实际有效（分钟）', '加班（分钟）', '调休扣减（分钟）',
                  '病假实扣（分钟）', '事假扣减（分钟）', '事假调休来源（分钟）', '事假占用额度（分钟）',
                  '年假扣减（分钟）', '年假日出勤不计抵（分钟）', '全天年假覆盖标准（分钟）', '工时不足（分钟）', '净剩（分钟）', '餐补（元）', '人工最终调整（分钟）'])
    meal = wb.create_sheet('餐补明细')
    meal.append(['日期', '姓名', '账号', '日期类型', '当日净剩（分钟）', '门槛（分钟）', '金额（元）', '计算规则'])
    used = set(wb.sheetnames)
    for report in reports:
        employee = report['employee']
        for day in report['days']:
            daily.append([day['workDate'], employee['name'], employee['account'], day['dayType'],
                          day['actualEffectiveMinutes'], day['extraMinutes'], day['compensatoryLeaveMinutes'],
                          day['sickLeaveMinutes'], day['personalLeaveMinutes'], day['personalCompensatoryMinutes'], day['personalRegularMinutes'],
                          day['annualLeaveMinutes'], day['annualNonOffsetMinutes'], day['annualCoveredMinutes'], day['shortfallMinutes'],
                          day['netExtraMinutes'], day['mealAllowance'], day['balanceAdjustmentMinutes']])
            if day['mealAllowance']:
                workday = day['dayType'] in {'普通工作日', '国家调休工作日'}
                threshold = 120 if workday else 600
                meal.append([day['workDate'], employee['name'], employee['account'], day['dayType'],
                             day['netExtraMinutes'], threshold, day['mealAllowance'],
                             f"{'工作日' if workday else '休息日'}净剩严格超过{threshold}分钟"])
        sheet = wb.create_sheet(_sheet_name(employee['name'], employee['account'], used))
        sheet.append(['日期', '状态', '最早上班', '最晚下班', '实际有效', '加班', '调休申请', '调休实扣',
                      '病假申请', '病假实扣', '病假调休来源', '病假普通扣减',
                      '事假申请', '事假实扣', '事假调休来源', '事假占用额度',
                      '年假扣减', '年假日出勤不计抵', '全天年假覆盖标准', '工时不足',
                      '净剩', '自动试算净剩', '人工最终调整', '调整原因', '餐补', '其他假勤申请', '计算说明'])
        for day in report['days']:
            sheet.append([day['workDate'], day['status'], day['firstCheckIn'], day['lastCheckOut'],
                          day['actualEffectiveMinutes'], day['extraMinutes'], day['leaveRequestedMinutes'],
                          day['compensatoryLeaveMinutes'], day['generalLeaveRequestedByType'].get('病假', 0),
                          day['sickLeaveMinutes'], day['sickCompensatoryMinutes'], day['sickRegularMinutes'],
                          day['generalLeaveRequestedByType'].get('事假', 0), day['personalLeaveMinutes'],
                          day['personalCompensatoryMinutes'], day['personalRegularMinutes'],
                          day['annualLeaveMinutes'], day['annualNonOffsetMinutes'], day['annualCoveredMinutes'], day['shortfallMinutes'], day['netExtraMinutes'],
                          day['autoNetExtraMinutes'], day['balanceAdjustmentMinutes'], day['balanceAdjustmentReason'],
                          day['mealAllowance'], json.dumps(day['generalLeaveRequestedByType'], ensure_ascii=False),
                          '；'.join(day['messages'])])
        _style_header(sheet)
        _autosize(sheet)
    for sheet in (daily, meal):
        _style_header(sheet)
        _autosize(sheet)

    sources = wb.create_sheet('来源清单')
    sources.append(['姓名', '账号', '文件标识', '文件名', '路径', '开始日期', '结束日期', '制表时间', '重复来源', '缓存命中'])
    for report in reports:
        for item in report['sources']:
            sources.append([report['employee']['name'], report['employee']['account'], item['id'], item['name'],
                            item['path'], item['startDate'], item['endDate'], item.get('generatedAt'),
                            item.get('duplicateOf'), '是' if item.get('cacheHit') else '否'])
    _style_header(sources)
    _autosize(sources)

    handle, temporary = tempfile.mkstemp(prefix='.attendance-team-', suffix='.tmp', dir=output)
    os.close(handle)
    try:
        wb.save(temporary)
        os.replace(temporary, destination)
    finally:
        wb.close()
        Path(temporary).unlink(missing_ok=True)
    return destination
