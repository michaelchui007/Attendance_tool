from __future__ import annotations

from calendar import monthrange
from dataclasses import asdict, dataclass, field
from datetime import date, datetime
from enum import StrEnum
from pathlib import Path
from typing import Any


class PunchType(StrEnum):
    CHECK_IN = "上班"
    CHECK_OUT = "下班"


class DayType(StrEnum):
    NORMAL_WORKDAY = "普通工作日"
    MAKEUP_WORKDAY = "国家调休工作日"
    STATUTORY_HOLIDAY = "国家节假日"
    ORDINARY_WEEKEND = "普通周末"

    @property
    def is_workday(self) -> bool:
        return self in {self.NORMAL_WORKDAY, self.MAKEUP_WORKDAY}


class CalculationStatus(StrEnum):
    SUCCESS = "正常"
    MISSING_CHECK_IN = "缺少上班卡"
    MISSING_CHECK_OUT = "缺少下班卡"
    MISSING_BOTH = "全天缺卡"
    INVALID_TIME_RANGE = "时间范围异常"
    NOT_IMPORTED = "未导入"
    SOURCE_CONFLICT = "来源冲突"


@dataclass(slots=True)
class PunchRecord:
    employee_name: str
    employee_account: str
    timestamp: datetime
    work_date: date
    punch_type: PunchType
    location: str
    status: str = ""
    source_row: int = 0
    sources: list[dict[str, Any]] = field(default_factory=list)

    def to_dict(self) -> dict[str, Any]:
        data = asdict(self)
        data["timestamp"] = self.timestamp.isoformat(timespec="minutes")
        data["work_date"] = self.work_date.isoformat()
        data["punch_type"] = self.punch_type.value
        return data


@dataclass(slots=True)
class CompensatoryLeaveRecord:
    work_date: date
    minutes: int
    description: str
    source_sheet: str
    source_row: int = 0
    start_at: datetime | None = None
    end_at: datetime | None = None
    parse_warning: str = ""
    item_index: int = 0
    sources: list[dict[str, Any]] = field(default_factory=list)

    def to_dict(self) -> dict[str, Any]:
        data = {
            "workDate": self.work_date.isoformat(),
            "minutes": self.minutes,
            "description": self.description,
            "sourceSheet": self.source_sheet,
            "sourceRow": self.source_row,
            "startAt": self.start_at.isoformat(timespec="minutes") if self.start_at else None,
            "endAt": self.end_at.isoformat(timespec="minutes") if self.end_at else None,
            "parseWarning": self.parse_warning,
            "itemIndex": self.item_index,
        }
        if self.sources:
            data["sources"] = self.sources
        return data


@dataclass(slots=True)
class GeneralLeaveRecord:
    """报表中的非调休假勤申请，保留原始数量、单位与区间。"""

    work_date: date
    leave_type: str
    quantity: float
    unit: str
    description: str
    source_sheet: str
    source_row: int = 0
    start_at: datetime | None = None
    end_at: datetime | None = None
    day_segment: str = ""
    parse_warning: str = ""
    item_index: int = 0
    sources: list[dict[str, Any]] = field(default_factory=list)

    def to_dict(self) -> dict[str, Any]:
        """转换为前端可直接展示的原始假勤结构。"""
        data = {
            "workDate": self.work_date.isoformat(),
            "leaveType": self.leave_type,
            "quantity": self.quantity,
            "unit": self.unit,
            "description": self.description,
            "sourceSheet": self.source_sheet,
            "sourceRow": self.source_row,
            "startAt": self.start_at.isoformat(timespec="minutes") if self.start_at else None,
            "endAt": self.end_at.isoformat(timespec="minutes") if self.end_at else None,
            "daySegment": self.day_segment,
            "parseWarning": self.parse_warning,
            "itemIndex": self.item_index,
        }
        if self.sources:
            data["sources"] = self.sources
        return data


@dataclass(slots=True)
class AttendanceSource:
    input_path: Path
    employee_name: str
    employee_account: str
    start_date: date
    end_date: date
    records: list[PunchRecord]
    compensatory_leave_records: list[CompensatoryLeaveRecord] = field(default_factory=list)
    leave_records: list[GeneralLeaveRecord] = field(default_factory=list)
    generated_at: datetime | None = None
    files: list[dict[str, Any]] = field(default_factory=list)
    covered_dates: set[date] | None = None
    conflicts: list[dict[str, Any]] = field(default_factory=list)
    source_choices: dict[str, str] = field(default_factory=dict)


@dataclass(slots=True)
class DailyAttendanceResult:
    work_date: date
    day_type: DayType
    status: CalculationStatus
    required_standard_minutes: int
    actual_regular_minutes: int | None
    actual_effective_minutes: int | None
    extra_minutes: int | None
    compensatory_leave_minutes: int | None = 0
    net_extra_minutes: int | None = 0
    raw_duration_minutes: int | None = None
    lunch_deduction_minutes: int = 0
    location_benefit_minutes: int = 0
    first_check_in: datetime | None = None
    last_check_out: datetime | None = None
    records: list[PunchRecord] = field(default_factory=list)
    messages: list[str] = field(default_factory=list)
    leave_requested_minutes: int | None = 0
    leave_records: list[CompensatoryLeaveRecord] = field(default_factory=list)
    original_first_check_in: datetime | None = None
    original_last_check_out: datetime | None = None
    is_edited: bool = False
    requires_review: bool = False
    covered: bool = True
    source_ids: list[str] = field(default_factory=list)
    schedule: dict[str, Any] = field(default_factory=dict)
    schedule_source: str = "默认规则"
    auto_compensatory_leave_minutes: int | None = 0
    is_leave_edited: bool = False
    leave_reason: str = ""
    attention_reasons: list[dict[str, str]] = field(default_factory=list)
    needs_attention: bool = False
    resolution_status: str = "normal"
    shortfall_minutes: int = 0
    sick_leave_minutes: int = 0
    personal_leave_minutes: int = 0
    annual_leave_minutes: int = 0
    annual_non_offset_minutes: int = 0
    annual_covered_minutes: int = 0
    other_leave_minutes: int = 0
    general_leave_records: list[GeneralLeaveRecord] = field(default_factory=list)
    general_leave_requested_minutes: int = 0
    meal_allowance: int = 0
    general_leave_requested_by_type: dict[str, int] = field(default_factory=dict)
    general_leave_deducted_by_type: dict[str, int] = field(default_factory=dict)
    sick_compensatory_minutes: int = 0
    sick_regular_minutes: int = 0
    personal_compensatory_minutes: int = 0
    personal_regular_minutes: int = 0
    auto_net_extra_minutes: int | None = None
    balance_adjustment_minutes: int | None = None
    balance_adjustment_reason: str = ""
    is_balance_edited: bool = False

    def to_dict(self) -> dict[str, Any]:
        return {
            "workDate": self.work_date.isoformat(),
            "weekday": "一二三四五六日"[self.work_date.weekday()],
            "dayType": self.day_type.value,
            "status": self.status.value,
            "requiredStandardMinutes": self.required_standard_minutes,
            "actualRegularMinutes": self.actual_regular_minutes,
            "actualEffectiveMinutes": self.actual_effective_minutes,
            "extraMinutes": self.extra_minutes,
            "shortfallMinutes": self.shortfall_minutes,
            "sickLeaveMinutes": self.sick_leave_minutes,
            "sickCompensatoryMinutes": self.sick_compensatory_minutes,
            "sickRegularMinutes": self.sick_regular_minutes,
            "personalLeaveMinutes": self.personal_leave_minutes,
            "personalCompensatoryMinutes": self.personal_compensatory_minutes,
            "personalRegularMinutes": self.personal_regular_minutes,
            "annualLeaveMinutes": self.annual_leave_minutes,
            "annualNonOffsetMinutes": self.annual_non_offset_minutes,
            "annualCoveredMinutes": self.annual_covered_minutes,
            "otherLeaveMinutes": self.other_leave_minutes,
            "generalLeaveRequestedMinutes": self.general_leave_requested_minutes,
            "generalLeaveRequestedByType": self.general_leave_requested_by_type,
            "generalLeaveDeductedByType": self.general_leave_deducted_by_type,
            "generalLeaveRecords": [record.to_dict() for record in self.general_leave_records],
            "mealAllowance": self.meal_allowance,
            "autoNetExtraMinutes": self.auto_net_extra_minutes,
            "balanceAdjustmentMinutes": self.balance_adjustment_minutes,
            "balanceAdjustmentReason": self.balance_adjustment_reason,
            "isBalanceEdited": self.is_balance_edited,
            "compensatoryLeaveMinutes": self.compensatory_leave_minutes,
            "netExtraMinutes": self.net_extra_minutes,
            "rawDurationMinutes": self.raw_duration_minutes,
            "lunchDeductionMinutes": self.lunch_deduction_minutes,
            "locationBenefitMinutes": self.location_benefit_minutes,
            "firstCheckIn": self.first_check_in.isoformat(timespec="minutes") if self.first_check_in else None,
            "lastCheckOut": self.last_check_out.isoformat(timespec="minutes") if self.last_check_out else None,
            "messages": self.messages,
            "records": [record.to_dict() for record in self.records],
            "leaveRequestedMinutes": self.leave_requested_minutes,
            "leaveRecords": [record.to_dict() for record in self.leave_records],
            "originalFirstCheckIn": self.original_first_check_in.isoformat(timespec="minutes") if self.original_first_check_in else None,
            "originalLastCheckOut": self.original_last_check_out.isoformat(timespec="minutes") if self.original_last_check_out else None,
            "isEdited": self.is_edited,
            "requiresReview": self.requires_review,
            "covered": self.covered,
            "sourceIds": self.source_ids,
            "schedule": self.schedule,
            "scheduleSource": self.schedule_source,
            "autoCompensatoryLeaveMinutes": self.auto_compensatory_leave_minutes,
            "isLeaveEdited": self.is_leave_edited,
            "leaveReason": self.leave_reason,
            "attentionReasons": self.attention_reasons,
            "needsAttention": self.needs_attention,
            "resolutionStatus": self.resolution_status,
        }


@dataclass(slots=True)
class AttendanceReport:
    source: AttendanceSource
    days: list[DailyAttendanceResult]
    output_path: Path | None = None
    calendar_info: dict[str, Any] = field(default_factory=dict)
    rules: dict[str, Any] = field(default_factory=dict)

    @property
    def required_standard_minutes(self) -> int:
        return sum(day.required_standard_minutes for day in self.days)

    @property
    def actual_effective_minutes(self) -> int:
        return sum(day.actual_effective_minutes or 0 for day in self.days)

    @property
    def extra_minutes(self) -> int:
        return sum(day.extra_minutes or 0 for day in self.days)

    @property
    def compensatory_leave_minutes(self) -> int | None:
        if any(day.compensatory_leave_minutes is None for day in self.days if day.covered):
            return None
        return sum(day.compensatory_leave_minutes or 0 for day in self.days)

    @property
    def net_extra_minutes(self) -> int | None:
        """累加已覆盖日期的净额，保留未知结果及独立工时不足扣减。"""
        if any(day.net_extra_minutes is None for day in self.days if day.covered):
            return None
        return sum(day.net_extra_minutes or 0 for day in self.days if day.covered)

    @property
    def shortfall_minutes(self) -> int:
        """汇总已确认的工时不足，不将缺卡或未导入视为零出勤。"""
        return sum(day.shortfall_minutes for day in self.days if day.covered)

    @property
    def sick_leave_minutes(self) -> int:
        """汇总病假实际扣减，与其他假种分开披露。"""
        return sum(day.sick_leave_minutes for day in self.days if day.covered)

    @property
    def sick_compensatory_minutes(self) -> int:
        """汇总由月内调休余额承担的病假实扣来源。"""
        return sum(day.sick_compensatory_minutes for day in self.days if day.covered)

    @property
    def sick_regular_minutes(self) -> int:
        """汇总调休余额不足后由普通扣减承担的病假实扣来源。"""
        return sum(day.sick_regular_minutes for day in self.days if day.covered)

    @property
    def personal_leave_minutes(self) -> int:
        """汇总事假实际扣减，与病假分开披露。"""
        return sum(day.personal_leave_minutes for day in self.days if day.covered)

    @property
    def personal_compensatory_minutes(self) -> int:
        """汇总由月内调休余额承担的事假实扣来源。"""
        return sum(day.personal_compensatory_minutes for day in self.days if day.covered)

    @property
    def personal_regular_minutes(self) -> int:
        """汇总调休余额不足后需要占用事假额度的时长。"""
        return sum(day.personal_regular_minutes for day in self.days if day.covered)

    @property
    def annual_leave_minutes(self) -> int:
        """汇总年假实际扣减，不混入调休。"""
        return sum(day.annual_leave_minutes for day in self.days if day.covered)

    @property
    def annual_non_offset_minutes(self) -> int:
        """汇总年假日不计抵扣的实际出勤，保证净额计算可审计。"""
        return sum(day.annual_non_offset_minutes for day in self.days if day.covered)

    @property
    def annual_covered_minutes(self) -> int:
        """汇总全天年假覆盖的标准工时，用于把当天净额回正到 0。"""
        return sum(day.annual_covered_minutes for day in self.days if day.covered)

    @property
    def other_leave_minutes(self) -> int:
        """汇总病假、年假及其他非调休假勤的实际扣减。"""
        return sum(day.other_leave_minutes for day in self.days if day.covered)

    @property
    def general_leave_requested_minutes(self) -> int:
        """汇总非调休假勤申请量。"""
        return sum(day.general_leave_requested_minutes for day in self.days if day.covered)

    @property
    def meal_allowance(self) -> int:
        """按已覆盖且净额可确定的日期累计餐补金额。"""
        return sum(day.meal_allowance for day in self.days if day.covered)

    @property
    def meal_day_count(self) -> int:
        """统计获得餐补的天数，每天最多一次。"""
        return sum(day.meal_allowance > 0 for day in self.days if day.covered)

    @property
    def leave_type_summaries(self) -> list[dict[str, Any]]:
        """按假种汇总申请和实际扣减，调休也使用同一披露结构。"""
        rows = []
        if self.leave_requested_minutes or self.compensatory_leave_minutes:
            rows.append({"leaveType": "调休假", "requestedMinutes": self.leave_requested_minutes,
                         "deductedMinutes": self.compensatory_leave_minutes})
        grouped: dict[str, list[int]] = {}
        for day in self.days:
            if not day.covered:
                continue
            for record in day.general_leave_records:
                grouped.setdefault(record.leave_type, [0, 0])
            for leave_type, requested in day.general_leave_requested_by_type.items():
                grouped.setdefault(leave_type, [0, 0])[0] += requested
            for leave_type, deducted in day.general_leave_deducted_by_type.items():
                grouped.setdefault(leave_type, [0, 0])[1] += deducted
        for leave_type, values in sorted(grouped.items()):
            compensatory = {'病假': self.sick_compensatory_minutes, '事假': self.personal_compensatory_minutes}.get(leave_type, 0)
            plain = {'病假': self.sick_regular_minutes, '事假': self.personal_regular_minutes}.get(
                leave_type, values[1] if leave_type == '年假' else 0)
            rows.append({"leaveType": leave_type, "requestedMinutes": values[0], "deductedMinutes": values[1],
                         "compensatoryMinutes": compensatory, "plainMinutes": plain})
        if rows and rows[0]['leaveType'] == '调休假':
            rows[0].update(compensatoryMinutes=self.compensatory_leave_minutes, plainMinutes=0)
        return rows

    @property
    def leave_requested_minutes(self) -> int | None:
        """汇总已分摊的申请量，任何未知日量均保持待核对。"""
        if any(day.leave_requested_minutes is None for day in self.days if day.covered):
            return None
        return sum(day.leave_requested_minutes or 0 for day in self.days)

    @property
    def abnormal_day_count(self) -> int:
        return sum(day.covered and (day.status is not CalculationStatus.SUCCESS or day.requires_review) for day in self.days)

    @property
    def attention_day_count(self) -> int:
        """统计尚未处理的日期，不将已确认的原始异常重新作为待办。"""
        return sum(day.covered and day.needs_attention for day in self.days)

    @property
    def resolved_day_count(self) -> int:
        """统计已经通过有效人工修订处理的日期。"""
        return sum(day.covered and day.resolution_status == 'resolved' for day in self.days)

    def summary(self) -> dict[str, Any]:
        """汇总已覆盖日期，缺失月份显式标记而非当作零出勤。"""
        return {
            "requiredStandardMinutes": self.required_standard_minutes,
            "actualEffectiveMinutes": self.actual_effective_minutes,
            "extraMinutes": self.extra_minutes,
            "compensatoryLeaveMinutes": self.compensatory_leave_minutes,
            "netExtraMinutes": self.net_extra_minutes,
            "normalDayCount": sum(day.covered for day in self.days) - self.abnormal_day_count,
            "shortfallMinutes": self.shortfall_minutes,
            "abnormalDayCount": self.abnormal_day_count,
            "attentionDayCount": self.attention_day_count,
            "resolvedDayCount": self.resolved_day_count,
            "leaveRequestedMinutes": self.leave_requested_minutes,
            "sickLeaveMinutes": self.sick_leave_minutes,
            "sickCompensatoryMinutes": self.sick_compensatory_minutes,
            "sickRegularMinutes": self.sick_regular_minutes,
            "personalLeaveMinutes": self.personal_leave_minutes,
            "personalCompensatoryMinutes": self.personal_compensatory_minutes,
            "personalRegularMinutes": self.personal_regular_minutes,
            "annualLeaveMinutes": self.annual_leave_minutes,
            "annualNonOffsetMinutes": self.annual_non_offset_minutes,
            "annualCoveredMinutes": self.annual_covered_minutes,
            "otherLeaveMinutes": self.other_leave_minutes,
            "generalLeaveRequestedMinutes": self.general_leave_requested_minutes,
            "leaveTypeSummaries": self.leave_type_summaries,
            "mealAllowance": self.meal_allowance,
            "mealDayCount": self.meal_day_count,
            "requiresReview": any(day.requires_review for day in self.days if day.covered),
            "isPartial": any(not day.covered for day in self.days),
        }

    def monthly_summaries(self) -> list[dict[str, Any]]:
        """逐月小计并标出日期缺口及未覆盖完整自然月的统计区间。"""
        months = sorted({day.work_date.strftime('%Y-%m') for day in self.days})
        results = []
        for month in months:
            days = [day for day in self.days if day.work_date.strftime('%Y-%m') == month]
            summary = AttendanceReport(self.source, days).summary()
            year, month_number = map(int, month.split('-'))
            partial_month = (days[0].work_date.day != 1
                             or days[-1].work_date.day != monthrange(year, month_number)[1])
            results.append({"month": month, **summary,
                            "hasCoverageGaps": any(not day.covered for day in days),
                            "isPartial": summary['isPartial'] or partial_month})
        return results

    def to_dict(self) -> dict[str, Any]:
        return {
            "success": True,
            "employee": {
                "name": self.source.employee_name,
                "account": self.source.employee_account,
            },
            "period": {
                "startDate": self.source.start_date.isoformat(),
                "endDate": self.source.end_date.isoformat(),
            },
            "summary": self.summary(),
            "days": [day.to_dict() for day in self.days],
            "compensatoryLeaves": [
                record.to_dict() for record in self.source.compensatory_leave_records
            ],
            "generalLeaves": [record.to_dict() for record in self.source.leave_records],
            "calendar": self.calendar_info,
            "rules": self.rules,
            "outputPath": str(self.output_path) if self.output_path else None,
            "sources": self.source.files,
            "conflicts": self.source.conflicts,
            "exportBlocked": any(not item['resolved'] for item in self.source.conflicts),
            "coverage": {"missingDates": [day.work_date.isoformat() for day in self.days if not day.covered],
                         "coveredDayCount": sum(day.covered for day in self.days)},
            "monthlySummaries": self.monthly_summaries(),
        }
