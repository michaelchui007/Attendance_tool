import { useEffect, useState } from 'react';
import type { AttendanceDay, DayOverride } from '../types';
import { compactMinutes, restoreOriginalTimes, validateOverride } from '../attendanceState';
import { hoursToMinutes, signedHoursToMinutes } from '../settings';
import { displayDateTime, parseDateTimeInput } from '../dateTimeInput';
import ScheduleFields from './ScheduleFields';

interface Props { day: AttendanceDay; value: DayOverride; onChange: (value: DayOverride) => void; disabled: boolean; }

/** 文本提交成功后才覆盖有效时间，错误草稿保留在当前字段中。 */
function DateTimeField({ label, value, onCommit, describedBy }: {
  label: string;
  value: string | null;
  onCommit: (value: string | null) => void;
  describedBy: string;
}) {
  const [draft, setDraft] = useState(displayDateTime(value));
  const [error, setError] = useState('');
  useEffect(() => { setDraft(displayDateTime(value)); setError(''); }, [value]);

  function commit() {
    if (!draft.trim()) { setError(''); onCommit(null); return; }
    const normalized = parseDateTimeInput(draft);
    if (!normalized) { setError('请输入有效日期时间，例如 2026/12/08 9:00。'); return; }
    setDraft(displayDateTime(normalized));
    setError('');
    onCommit(normalized);
  }

  return <label>{label}<input
    aria-label={label}
    aria-describedby={describedBy}
    aria-invalid={Boolean(error)}
    type="text"
    inputMode="numeric"
    autoComplete="off"
    spellCheck={false}
    placeholder="2026/12/08 9:00"
    value={draft}
    onChange={event => { setDraft(event.target.value); setError(''); }}
    onBlur={commit}
    onKeyDown={event => { if (event.key === 'Enter') { event.preventDefault(); event.currentTarget.blur(); } }}
  />{error && <small className="field-error" role="alert">{error}</small>}</label>;
}

/** 每日修订按字段保存，单独调整不要求补造时间。 */
export default function DayEditor({ day, value, onChange, disabled }: Props) {
  const legacyManual = value.balanceAdjustmentMinutes == null && value.compensatoryLeaveMinutes != null;
  const manual = value.balanceAdjustmentMinutes != null || legacyManual;
  const initialMinutes = legacyManual ? value.compensatoryLeaveMinutes : value.balanceAdjustmentMinutes;
  const [hours, setHours] = useState(initialMinutes == null ? '' : String(initialMinutes / 60));
  const first = value.resetTimes ? day.originalFirstCheckIn : value.firstCheckIn === undefined ? day.firstCheckIn : value.firstCheckIn;
  const last = value.resetTimes ? day.originalLastCheckOut : value.lastCheckOut === undefined ? day.lastCheckOut : value.lastCheckOut;
  const error = validateOverride(value);

  /** 修改一项时间时传递整对时间，未编辑时间维持当前有效值。 */
  function changeTime(field: 'firstCheckIn' | 'lastCheckOut', input: string | null) {
    onChange({ ...value, resetTimes: false, firstCheckIn: first?.slice(0, 16) || null, lastCheckOut: last?.slice(0, 16) || null, [field]: input });
  }

  function changeMode(mode: string) {
    if (mode === 'auto') {
      setHours('');
      onChange({ ...value, compensatoryLeaveMinutes: null, balanceAdjustmentMinutes: null, leaveReason: '' });
    } else {
      setHours('0');
      onChange({ ...value, compensatoryLeaveMinutes: null, balanceAdjustmentMinutes: 0, leaveReason: value.leaveReason || '' });
    }
  }

  function changeHours(input: string) {
    setHours(input);
    if (legacyManual) onChange({ ...value, compensatoryLeaveMinutes: hoursToMinutes(input, true) });
    else onChange({ ...value, balanceAdjustmentMinutes: signedHoursToMinutes(input), compensatoryLeaveMinutes: null });
  }

  return <div className="day-editor">
    <fieldset disabled={disabled} className="time-editor"><legend>打卡时间</legend>
      <DateTimeField label="上班日期与时间" value={first} onCommit={input => changeTime('firstCheckIn', input)} describedBy="attendance-time-help" />
      <DateTimeField label="下班日期与时间" value={last} onCommit={input => changeTime('lastCheckOut', input)} describedBy="attendance-time-help" />
      <small id="attendance-time-help">支持 2026/12/08 9:00、2026-12-08 09:00；按 Enter 或离开字段确认。04:00 前归前一天，留空保持缺卡。</small>
      <button className="text-button" onClick={() => onChange(restoreOriginalTimes(value))}>恢复原始打卡时间</button>
      {value.resetTimes && <p>已选择恢复源表时间；原始缺卡或时间异常会保留，保存后重新计算。</p>}
    </fieldset>
    <fieldset className="deduction-editor" disabled={disabled}><legend>人工调整</legend>
      <label>调整方式<select aria-label="扣减方式" value={manual ? legacyManual ? 'legacy' : 'manual' : 'auto'} onChange={event => event.target.value === 'legacy' ? undefined : changeMode(event.target.value)}><option value="auto">自动计算</option><option value="manual">人工指定最终净剩</option>{legacyManual && <option value="legacy">旧版调休扣减</option>}</select></label>
      {!manual && <p>自动调休建议：{compactMinutes(day.autoCompensatoryLeaveMinutes, '待核对')}；同时应用病假、年假和工时不足规则。</p>}
      {manual && <>
        <label>{legacyManual ? '扣减调休（小时）' : '最终净剩（小时）'}<input aria-label={legacyManual ? '扣减调休（小时）' : '最终净剩（小时）'} type="number" step="any" value={hours} onChange={event => changeHours(event.target.value)} onBlur={() => { const minutes = legacyManual ? hoursToMinutes(hours, true) : signedHoursToMinutes(hours); if (Number.isFinite(minutes)) setHours(String(minutes / 60)); }} /></label>
        <small>{legacyManual ? '旧版输入 8 或 −8 均表示扣除 8 小时；切回自动后可改用人工最终净剩。' : '正数增加净剩，负数减少净剩，0 表示将当天净剩调整为 0。保存后不再叠加其他自动扣减。'}</small>
        <label>手动调整原因（选填）<input aria-label="手动扣减原因" value={value.leaveReason || ''} placeholder="不填写时记录为“手动调整”" onChange={event => onChange({ ...value, leaveReason: event.target.value })} /></label>
        <p className="deduction-preview">{legacyManual ? '对净额的影响：−' + (Number.isFinite(value.compensatoryLeaveMinutes) ? compactMinutes(value.compensatoryLeaveMinutes!) : '待填写') : '保存后当天净剩：' + (Number.isFinite(value.balanceAdjustmentMinutes) ? compactMinutes(value.balanceAdjustmentMinutes!) : '待填写')}</p>
        <button className="text-button" onClick={() => changeMode('auto')}>恢复自动计算</button>
      </>}
    </fieldset>
    <fieldset className="day-schedule-editor" disabled={disabled}><legend>当日作息</legend><label className="checkbox-field"><input type="checkbox" checked={Boolean(value.schedule)} onChange={event => onChange({ ...value, schedule: event.target.checked ? { workdayStart: day.schedule.workdayStart, workdayEnd: day.schedule.workdayEnd, lunchStart: day.schedule.lunchStart, lunchEnd: day.schedule.lunchEnd } : null })} />单独设置这一天</label>{value.schedule ? <ScheduleFields prefix="当日作息" value={value.schedule} onChange={schedule => onChange({ ...value, schedule })} disabled={disabled} /> : <p>按系统默认作息或覆盖当天的日期段规则计算。</p>}</fieldset>
    {error && <p className="field-error" role="alert">{error}</p>}
  </div>;
}
