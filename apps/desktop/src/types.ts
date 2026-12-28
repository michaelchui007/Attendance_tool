/** 源申请保留原值；每日申请量与实际扣减分别由引擎返回。 */
export interface LeaveRecord {
  workDate: string;
  minutes: number;
  description: string;
  sourceSheet: string;
  sourceRow: number;
  startAt: string | null;
  endAt: string | null;
  parseWarning: string;
  sourceFile?: string;
  sourceId?: string;
  sources?: RecordSource[];
}

/** 非调休假勤保留原始单位和日段，避免把 0.5 天误当 0.5 小时。 */
export interface GeneralLeaveRecord {
  workDate: string;
  leaveType: string;
  quantity: number;
  unit: string;
  description: string;
  sourceSheet: string;
  sourceRow: number;
  startAt: string | null;
  endAt: string | null;
  daySegment?: string;
  parseWarning?: string;
  itemIndex?: number;
  sources?: RecordSource[];
}

export interface LeaveTypeSummary {
  leaveType: string;
  requestedMinutes: number | null;
  deductedMinutes: number | null;
  compensatoryMinutes?: number | null;
  plainMinutes?: number | null;
  sickRegularMinutes?: number | null;
}
export interface RecordSource { sourceId: string; path: string; name: string; sourceSheet: string; sourceRow: number; }

/** 正常时段与标准工时相互独立；null 午休表示无午休。 */
export interface Schedule { workdayStart: string; workdayEnd: string; lunchStart: string | null; lunchEnd: string | null; }
export interface DateRule extends Schedule { id: string; name: string; startDate: string; endDate: string; }
export interface CalculationSettings extends Schedule { standardMinutes: number; dateRules: DateRule[]; }
export interface AppSettings { version: 1; calculation: CalculationSettings; outputRoot: string; }
export interface SourceFile { id: string; path: string; inputPath?: string; name: string; startDate: string; endDate: string; generatedAt?: string | null; duplicateOf?: string | null; cacheHit?: boolean; }
export interface SourceConflict { workDate: string; sourceIds: string[]; reason: string; resolved: boolean; selectedSourceId?: string | null; }
export interface ProgressInfo { stage: string; message: string; current?: number; total?: number; }

/** 本次文件会话内的每日首尾覆盖值，null 明确表示缺卡。 */
export interface DayOverride {
  workDate: string;
  resetTimes?: boolean;
  firstCheckIn?: string | null;
  lastCheckOut?: string | null;
  compensatoryLeaveMinutes?: number | null;
  /** 人工最终净剩覆盖值，正数增加、负数减少；与旧扣减字段分开。 */
  balanceAdjustmentMinutes?: number | null;
  leaveReason?: string | null;
  employeeAccount?: string;
  employeeName?: string;
  schedule?: Schedule | null;
}

export interface AttendanceDay {
  workDate: string;
  weekday: string;
  dayType: string;
  status: string;
  requiredStandardMinutes: number;
  actualRegularMinutes: number | null;
  actualEffectiveMinutes: number | null;
  extraMinutes: number | null;
  compensatoryLeaveMinutes: number | null;
  netExtraMinutes: number | null;
  /** 无调休且未指定扣减的完整工作日，低于标准工时的扣减分钟数。 */
  shortfallMinutes?: number;
  sickLeaveMinutes?: number;
  personalLeaveMinutes?: number;
  annualLeaveMinutes?: number;
  annualNonOffsetMinutes?: number;
  annualCoveredMinutes?: number;
  otherLeaveMinutes?: number;
  generalLeaveRequestedMinutes?: number;
  generalLeaveRequestedByType?: Record<string, number>;
  generalLeaveDeductedByType?: Record<string, number>;
  generalLeaveRecords?: GeneralLeaveRecord[];
  mealAllowance?: number;
  mealAllowanceAmount?: number;
  mealAllowanceEligible?: boolean;
  mealAllowanceReason?: string;
  balanceAdjustmentMinutes?: number;
  balanceAdjustmentReason?: string;
  autoNetExtraMinutes?: number | null;
  sickCompensatoryMinutes?: number;
  sickRegularMinutes?: number;
  personalCompensatoryMinutes?: number;
  personalRegularMinutes?: number;
  isBalanceEdited?: boolean;
  calculationMode?: string;
  leaveRequestedMinutes: number | null;
  leaveRecords: LeaveRecord[];
  originalFirstCheckIn: string | null;
  originalLastCheckOut: string | null;
  isEdited: boolean;
  requiresReview: boolean;
  needsAttention?: boolean;
  attentionReasons?: Array<{ code: string; message: string; action: string }>;
  resolutionStatus?: 'pending' | 'resolved' | 'normal' | 'notImported';
  covered: boolean;
  sourceIds: string[];
  schedule: Schedule & { standardMinutes: number; netScheduleMinutes: number };
  scheduleSource: string;
  autoCompensatoryLeaveMinutes: number | null;
  isLeaveEdited: boolean;
  leaveReason: string;
  rawDurationMinutes: number | null;
  lunchDeductionMinutes: number;
  locationBenefitMinutes: number;
  firstCheckIn: string | null;
  lastCheckOut: string | null;
  messages: string[];
  records: Array<{
    timestamp: string;
    punch_type: string;
    location: string;
    status: string;
    source_file?: string;
    source_sheet?: string;
    source_row?: number;
    sources?: RecordSource[];
  }>;
}

export interface AttendanceResult {
  success: boolean;
  employee: { name: string; account: string };
  period: { startDate: string; endDate: string };
  summary: {
    requiredStandardMinutes: number;
    actualEffectiveMinutes: number;
    extraMinutes: number;
    compensatoryLeaveMinutes: number | null;
    netExtraMinutes: number | null;
    /** 已覆盖日期的工时不足扣减合计，不包含调休扣减。 */
    shortfallMinutes?: number;
    sickLeaveMinutes?: number;
    personalLeaveMinutes?: number;
    annualLeaveMinutes?: number;
  annualNonOffsetMinutes?: number;
  annualCoveredMinutes?: number;
    otherLeaveMinutes?: number;
    generalLeaveRequestedMinutes?: number;
    mealAllowance?: number;
    mealAllowanceAmount?: number;
    mealDayCount?: number;
    leaveTypeSummaries?: LeaveTypeSummary[];
    employeeCount?: number;
    leaveRequestedMinutes: number | null;
    requiresReview: boolean;
    normalDayCount: number;
    abnormalDayCount: number;
    attentionDayCount?: number;
    resolvedDayCount?: number;
    isPartial?: boolean;
  };
  days: AttendanceDay[];
  compensatoryLeaves: LeaveRecord[];
  rules: CalculationSettings & {
    dayBoundary: string;
    locationBenefitEnabled: false;
  };
  calendar: {
    strategy: string;
    years: Array<{
      year: number;
      source: "online" | "cache" | "stale-cache" | "builtin";
      fetchedAt?: string;
      sourceUrl?: string;
    }>;
    warnings: string[];
  };
  outputPath: string | null;
  exportBlocked?: boolean;
  sources: SourceFile[];
  conflicts: SourceConflict[];
  coverage: { missingDates: string[]; coveredDayCount: number };
  monthlySummaries: Array<AttendanceResult["summary"] & { month: string }>;
  timings?: Record<string, number>;
}

export interface NativePathSelection {
  path: string | null;
  pathUtf16: number[] | null;
}

/** 工作簿携带的数据只在用户明确选择后应用，不执行其中任何内容。 */
export interface WorkbookState { schemaVersion: number; settings: CalculationSettings; overrides: DayOverride[]; savedAt: string; }
export interface WorkbookStateFile { inputPath: string; path: string; sourceId?: string; employee?: { name: string; account: string }; period?: { startDate: string; endDate: string }; status: 'none' | 'valid' | 'invalid'; state: WorkbookState | null; message: string; }
export interface WorkbookStateInspection { success: boolean; files: WorkbookStateFile[]; }
export interface WorkbookStateSaveResult { success: boolean; allSaved: boolean; files: Array<{ inputPath: string; path: string; success: boolean; backupPath?: string; error?: string; sourceId?: string }>; }

/** 多员工结果保留每位员工完整报告，团队页只切换本地快照。 */
export interface AttendanceBatchResult {
  success: true;
  multiEmployee: true;
  employeeCount: number;
  employees: AttendanceResult[];
  period: { startDate: string; endDate: string };
  summary: AttendanceResult['summary'];
  monthlySummaries: AttendanceResult['monthlySummaries'];
  sources: Array<SourceFile & { employee: { name: string; account: string } }>;
  conflicts: Array<SourceConflict & { employee: { name: string; account: string } }>;
  outputPath: string | null;
  outputPaths: string[];
  exportBlocked: boolean;
  coverage: { coveredDayCount: number; missingDates: string[] };
}
