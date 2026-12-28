import { useMemo } from 'react';
import type { AttendanceBatchResult, AttendanceResult } from '../types';
import { compactMinutes } from '../attendanceState';

interface Props {
  batch: AttendanceBatchResult;
  selectedAccount: string;
  onSelect: (result: AttendanceResult) => void;
}

/** 仅聚合已知净额，任一员工当天未知时在趋势中保留断点。 */
export function teamTrend(employees: AttendanceResult[]) {
  const dates = [...new Set(employees.flatMap(employee => employee.days.filter(day => day.covered !== false).map(day => day.workDate)))].sort();
  return dates.map(date => {
    const values = employees.map(employee => employee.days.find(day => day.workDate === date)?.netExtraMinutes).filter(value => value !== undefined);
    let total = 0;
    for (const value of values) { if (value === null) return { date, value: null }; total += value || 0; }
    return { date, value: total };
  });
}

function TrendChart({ employees }: { employees: AttendanceResult[] }) {
  const points = useMemo(() => teamTrend(employees), [employees]);
  const known = points.filter(point => point.value !== null).map(point => point.value!);
  if (!known.length) return <p className="muted">当前没有可绘制的已确定净额。</p>;
  const min = Math.min(0, ...known), max = Math.max(0, ...known);
  const range = Math.max(max - min, 60);
  const x = (index: number) => 46 + index * (684 / Math.max(points.length - 1, 1));
  const y = (value: number) => 132 - (value - min) * (100 / range);
  const segments: string[] = [];
  let segment: string[] = [];
  points.forEach((point, index) => {
    if (point.value === null) { if (segment.length) segments.push(segment.join(' ')); segment = []; }
    else segment.push(`${x(index)},${y(point.value!)}`);
  });
  if (segment.length) segments.push(segment.join(' '));
  return <div className="team-trend">
    <div className="team-chart-heading"><h3>团队每日净剩趋势</h3><span>{compactMinutes(Math.min(...known))} 至 {compactMinutes(Math.max(...known))}</span></div>
    <svg viewBox="0 0 760 160" role="img" aria-label="团队每日净剩趋势图，未知日期不连线">
      <line x1="46" x2="730" y1={y(0)} y2={y(0)} className="trend-zero" />
      {segments.map((segment, index) => <polyline key={index} points={segment} className="trend-line" />)}
      {points.map((point, index) => point.value !== null && <circle key={point.date} cx={x(index)} cy={y(point.value)} r="3" className={point.value < 0 ? 'trend-point negative' : 'trend-point'}><title>{`${point.date}：${compactMinutes(point.value)}`}</title></circle>)}
      <text x="8" y={y(max) + 4}>{compactMinutes(max)}</text><text x="8" y={y(min) + 4}>{compactMinutes(min)}</text>
      {points.length > 0 && <><text x="46" y="153">{points[0].date.slice(5)}</text><text x="730" y="153" textAnchor="end">{points.at(-1)!.date.slice(5)}</text></>}
    </svg>
    <details><summary>查看趋势数值</summary><div className="table-scroll"><table><thead><tr><th>日期</th><th>团队净剩</th></tr></thead><tbody>{points.map(point => <tr key={point.date}><td>{point.date}</td><td>{compactMinutes(point.value, '待核对')}</td></tr>)}</tbody></table></div></details>
  </div>;
}

/** 团队对比与员工快照切换，精确值优先于图表。 */
export default function TeamOverview({ batch, selectedAccount, onSelect }: Props) {
  if (batch.employeeCount < 2) return null;
  const summary = batch.summary;
  return <section className="team-overview" aria-label="多员工统计">
    <div className="team-heading"><div><span className="section-label">团队统计</span><h2>{batch.employeeCount} 位员工</h2><p>{batch.period.startDate} 至 {batch.period.endDate}</p></div><div className="team-total"><span>团队净剩</span><strong>{compactMinutes(summary.netExtraMinutes, '待核对')}</strong>{batch.outputPath && <small title={batch.outputPath}>团队汇总已导出</small>}</div></div>
    <div className="team-kpis"><div><span>实际有效工时</span><strong>{compactMinutes(summary.actualEffectiveMinutes)}</strong></div><div><span>加班时长</span><strong>{compactMinutes(summary.extraMinutes)}</strong></div><div><span>餐补</span><strong>¥{summary.mealAllowanceAmount ?? summary.mealAllowance ?? 0}</strong><small>{summary.mealDayCount ?? 0} 次</small></div><div><span>待处理</span><strong>{summary.attentionDayCount ?? 0} 天</strong></div></div>
    <div className="panel team-table-panel">
      <div className="panel-toolbar"><h3>员工对比</h3><span>点击任意一行查看该员工每日明细</span></div>
      <div className="table-scroll">
        <table className="team-table">
          <thead><tr><th>员工</th><th className="numeric">实际工时</th><th className="numeric">加班</th><th className="numeric">净剩</th><th className="numeric">餐补</th><th className="numeric">待处理</th><th>操作</th></tr></thead>
          <tbody>{batch.employees.map(employee => {
            const selected = employee.employee.account === selectedAccount;
            const select = () => onSelect(employee);
            return <tr
              key={employee.employee.account || employee.employee.name}
              className={selected ? 'selected' : ''}
              tabIndex={0}
              aria-label={`查看 ${employee.employee.name} 的每日明细`}
              onClick={select}
              onKeyDown={event => { if (event.key === 'Enter' || event.key === ' ') { event.preventDefault(); select(); } }}
            >
              <td><strong>{employee.employee.name}</strong><small className="employee-account">{employee.employee.account || '无账号'}</small></td>
              <td className="numeric">{compactMinutes(employee.summary.actualEffectiveMinutes)}</td>
              <td className="numeric">{compactMinutes(employee.summary.extraMinutes)}</td>
              <td className={'numeric ' + ((employee.summary.netExtraMinutes || 0) < 0 ? 'negative' : 'positive')}>{compactMinutes(employee.summary.netExtraMinutes, '待核对')}</td>
              <td className="numeric">¥{employee.summary.mealAllowanceAmount ?? employee.summary.mealAllowance ?? 0}</td>
              <td className="numeric">{employee.summary.attentionDayCount ?? 0}</td>
              <td><button className="text-button" tabIndex={-1} onClick={event => { event.stopPropagation(); select(); }}>{selected ? '当前员工' : '查看明细'}</button></td>
            </tr>;
          })}</tbody>
        </table>
      </div>
    </div>
    <div className="panel"><TrendChart employees={batch.employees} /></div>
  </section>;
}
