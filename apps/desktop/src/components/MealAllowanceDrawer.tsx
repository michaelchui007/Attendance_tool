import { useState } from 'react';
import type { AttendanceResult } from '../types';
import { compactMinutes } from '../attendanceState';
import { formatMinutes } from '../formatters';

interface Props { result: AttendanceResult | null; onClose: () => void; }

/** 餐补逐日保留判断依据，金额不与调休扣减混算。 */
export default function MealAllowanceDrawer({ result, onClose }: Props) {
  if (!result) return null;
  const [month, setMonth] = useState('period');
  const amount = (day: AttendanceResult['days'][number]) => day.mealAllowanceAmount ?? day.mealAllowance ?? 0;
  const days = month === 'period' ? result.days : result.days.filter(day => day.workDate.startsWith(month + '-'));
  const eligible = days.filter(day => amount(day) > 0);
  const total = eligible.reduce((sum, day) => sum + amount(day), 0);
  const reason = (day: AttendanceResult['days'][number]) => {
    if (amount(day) > 0) return day.requiredStandardMinutes > 0 ? '工作日净剩超过 2 小时' : '休息日实际工时超过 10 小时';
    if (day.covered === false) return '当天未导入';
    if (day.requiredStandardMinutes > 0) return day.netExtraMinutes === null ? '净剩待核对，暂不计算' : '工作日净剩未超过 2 小时';
    return day.actualEffectiveMinutes === null ? '实际工时未知，暂不计算' : '休息日实际工时未超过 10 小时';
  };
  return <div className="drawer-overlay" role="presentation" onMouseDown={onClose}><aside className="drawer meal-drawer" role="dialog" aria-modal="true" aria-labelledby="meal-title" onMouseDown={event => event.stopPropagation()}>
    <header className="drawer-header"><div><p className="eyebrow">MEAL ALLOWANCE</p><h2 id="meal-title">餐补统计</h2><span>{result.employee.name} · {result.period.startDate} 至 {result.period.endDate}</span></div><button className="drawer-close" onClick={onClose} aria-label="关闭餐补明细">×</button></header>
    <div className="drawer-scroll">
      <div className="panel-toolbar meal-period-filter"><h3>餐补汇总</h3><label>统计期间<select aria-label="餐补统计期间" value={month} onChange={event => setMonth(event.target.value)}><option value="period">全部已覆盖期间</option>{result.monthlySummaries.map(item => <option key={item.month} value={item.month}>{item.month}{item.isPartial ? "（区间不完整）" : ""}</option>)}</select></label></div>
      <div className="meal-total"><div><span>餐补金额</span><strong>¥{total}</strong></div><div><span>计补次数</span><strong>{eligible.length}</strong></div></div>
      <section className="insight-section"><h3>计算规则</h3><p>工作日当天净剩加班超过 2 小时计 25 元；休息日实际工作超过 10 小时计 25 元。每天最多一次，等于阈值不计补。</p></section>
      <section className="insight-section"><h3>已计餐补</h3>{eligible.length ? <div className="balance-list">{eligible.map(day => <div className="meal-day" key={day.workDate}><div><strong>{day.workDate} 周{day.weekday}</strong><span>{reason(day)}</span><small>净剩 {compactMinutes(day.netExtraMinutes, '待核对')} · 实际 {compactMinutes(day.actualEffectiveMinutes, '未计算')}</small></div><b>¥{amount(day)}</b></div>)}</div> : <p className="insight-empty">当前没有符合餐补条件的日期</p>}</section>
      <section className="insight-section"><details><summary>查看全部日期的判断依据</summary><div className="balance-list">{days.map(day => <div className="meal-day muted-meal-day" key={day.workDate}><div><strong>{day.workDate} 周{day.weekday}</strong><span>{reason(day)}</span><small>净剩 {compactMinutes(day.netExtraMinutes, '待核对')} · 实际 {formatMinutes(day.actualEffectiveMinutes)}</small></div><b>{amount(day) ? '¥' + amount(day) : '不计'}</b></div>)}</div></details></section>
    </div>
  </aside></div>;
}
