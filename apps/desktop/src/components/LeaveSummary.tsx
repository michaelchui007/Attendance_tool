import { useState } from 'react';
import type { AttendanceResult, LeaveTypeSummary } from '../types';
import { compactMinutes } from '../attendanceState';

function LeaveTable({ rows }: { rows: LeaveTypeSummary[] }) {
  if (!rows.length) return <p className="muted">当前期间没有识别到假勤申请。</p>;
  return <div className="table-scroll"><table><thead><tr><th>假种</th><th className="numeric">申请时长</th><th className="numeric">调休承担</th><th className="numeric">普通或独立扣减</th></tr></thead><tbody>{rows.map(row => {
    const compensatory = row.compensatoryMinutes ?? (row.leaveType === '调休假' ? row.deductedMinutes : 0);
    const plain = row.plainMinutes ?? row.sickRegularMinutes ?? ((row.deductedMinutes ?? 0) - (compensatory ?? 0));
    return <tr key={row.leaveType}><td>{row.leaveType}</td><td className="numeric">{compactMinutes(row.requestedMinutes, '待核对')}</td><td className="numeric">{compactMinutes(compensatory, '待核对')}</td><td className="numeric">{compactMinutes(plain, '待核对')}</td></tr>;
  })}</tbody></table></div>;
}

/** 各假种申请和实际扣减分行，支持查看单月而不混淆口径。 */
export default function LeaveSummary({ result }: { result: AttendanceResult }) {
  const [month, setMonth] = useState('period');
  const current = month === 'period' ? result.summary : result.monthlySummaries.find(item => item.month === month) || result.summary;
  return <section className="panel leave-summary-panel"><div className="panel-toolbar"><div><h3>假勤汇总</h3><span>申请与实际扣减分开统计</span></div><label>统计期间<select aria-label="假勤统计期间" value={month} onChange={event => setMonth(event.target.value)}><option value="period">全部已覆盖期间</option>{result.monthlySummaries.map(item => <option key={item.month} value={item.month}>{item.month}{item.isPartial ? '（区间不完整）' : ''}</option>)}</select></label></div>{current.isPartial && <p className="partial-note">当前月份或导入区间不完整，以下仅代表已覆盖数据。</p>}<LeaveTable rows={current.leaveTypeSummaries || []} /></section>;
}
