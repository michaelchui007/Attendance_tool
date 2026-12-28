/** 渲染真实组件为静态标记，验证团队、餐补、假勤汇总与编辑面板的可见内容。 */
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const vm = require('node:vm');
const ts = require('typescript');
const React = require('react');
const { renderToStaticMarkup } = require('react-dom/server');

const cache = new Map();
/** 内存转译被测组件，保留真实模块间调用。 */
function load(name) {
  if (cache.has(name)) return cache.get(name);
  const base = path.resolve(__dirname, '../src', name);
  const filename = fs.existsSync(base + '.ts') ? base + '.ts' : base + '.tsx';
  const output = ts.transpileModule(fs.readFileSync(filename, 'utf8'), {
    compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022, jsx: ts.JsxEmit.ReactJSX },
  }).outputText;
  const module = { exports: {} };
  cache.set(name, module.exports);
  vm.runInThisContext('(function(require,module,exports){' + output + '\n})', { filename })(
    request => request.startsWith('.') ? load(path.posix.normalize(path.posix.join(path.posix.dirname(name), request))) : require(request),
    module, module.exports);
  return module.exports;
}

const render = (component, props) => renderToStaticMarkup(React.createElement(component, props));

/** 生成最小每日结果，测试只关心被断言的字段。 */
function day(overrides = {}) {
  return {
    workDate: '2026-11-02', weekday: '一', dayType: '普通工作日', status: '正常',
    requiredStandardMinutes: 480, actualRegularMinutes: 480, actualEffectiveMinutes: 540,
    extraMinutes: 60, compensatoryLeaveMinutes: 0, netExtraMinutes: 60, shortfallMinutes: 0,
    sickLeaveMinutes: 0, personalLeaveMinutes: 0, annualLeaveMinutes: 0, annualNonOffsetMinutes: 0,
    generalLeaveRequestedMinutes: 0, generalLeaveRequestedByType: {}, generalLeaveDeductedByType: {},
    generalLeaveRecords: [], mealAllowance: 0, leaveRequestedMinutes: 0, leaveRecords: [],
    originalFirstCheckIn: '2026-11-02T09:00', originalLastCheckOut: '2026-11-02T18:00',
    isEdited: false, requiresReview: false, needsAttention: false, covered: true, sourceIds: [],
    schedule: { workdayStart: '09:00', workdayEnd: '18:00', lunchStart: null, lunchEnd: null, standardMinutes: 480, netScheduleMinutes: 480 },
    scheduleSource: '默认规则', autoCompensatoryLeaveMinutes: 0, isLeaveEdited: false, leaveReason: '',
    rawDurationMinutes: 540, lunchDeductionMinutes: 0, locationBenefitMinutes: 0,
    firstCheckIn: '2026-11-02T09:00', lastCheckOut: '2026-11-02T18:00', messages: [], records: [],
    ...overrides,
  };
}

/** 生成最小单人结果。 */
function result(overrides = {}) {
  const days = overrides.days || [day()];
  return {
    success: true, employee: { name: '测试员工', account: 'tester' },
    period: { startDate: days[0].workDate, endDate: days[days.length - 1].workDate },
    days,
    summary: {
      requiredStandardMinutes: 480, actualEffectiveMinutes: 540, extraMinutes: 60,
      compensatoryLeaveMinutes: 0, netExtraMinutes: 60, mealAllowance: 0, mealDayCount: 0,
      leaveTypeSummaries: [], attentionDayCount: 0, isPartial: false,
      ...(overrides.summary || {}),
    },
    monthlySummaries: overrides.monthlySummaries || [{ month: '2026-11', isPartial: false, leaveTypeSummaries: [], summary: {} }],
    ...overrides.rest,
  };
}

const LeaveSummary = load('components/LeaveSummary').default;
const TeamOverview = load('components/TeamOverview').default;
const MealAllowanceDrawer = load('components/MealAllowanceDrawer').default;
const AboutDialog = load('components/AboutDialog').default;
const DayEditor = load('components/DayEditor').default;

test('假勤汇总按假种显示申请、调休承担与普通扣减', () => {
  const rows = [
    { leaveType: '事假', requestedMinutes: 480, deductedMinutes: 480, compensatoryMinutes: 300, plainMinutes: 180 },
    { leaveType: '病假', requestedMinutes: 240, deductedMinutes: 240, compensatoryMinutes: 0, plainMinutes: 240 },
    { leaveType: '年假', requestedMinutes: 240, deductedMinutes: 240, compensatoryMinutes: 0, plainMinutes: 240 },
  ];
  const html = render(LeaveSummary, { result: result({ summary: { leaveTypeSummaries: rows } }) });
  assert.match(html, /假勤汇总/);
  assert.match(html, /申请与实际扣减分开统计/);
  for (const row of rows) assert.ok(html.includes(row.leaveType), row.leaveType);
  assert.ok(html.includes('8h') && html.includes('5h') && html.includes('3h') && html.includes('4h'));
  assert.doesNotMatch(html, /当前月份或导入区间不完整/);
});

test('假勤汇总在没有任何假勤时给出空态文案', () => {
  const html = render(LeaveSummary, { result: result() });
  assert.match(html, /当前期间没有识别到假勤申请。/);
});

test('假勤汇总在区间不完整时给出提示', () => {
  const html = render(LeaveSummary, { result: result({ summary: { isPartial: true } }) });
  assert.match(html, /当前月份或导入区间不完整，以下仅代表已覆盖数据。/);
});

test('团队视图仅在多员工时出现并显示对比表与趋势', () => {
  const single = { multiEmployee: true, employeeCount: 1, employees: [result()], period: { startDate: '2026-11-02', endDate: '2026-11-02' }, summary: result().summary, outputPath: null };
  assert.equal(render(TeamOverview, { batch: single, selectedAccount: 'tester', onSelect: () => {} }), '');

  const unknown = result({ days: [day({ workDate: '2026-11-03', netExtraMinutes: null, status: '全天缺卡' })], rest: { employee: { name: '未知员工', account: 'unknown' } } });
  const batch = {
    multiEmployee: true, employeeCount: 2, employees: [result(), unknown],
    period: { startDate: '2026-11-02', endDate: '2026-11-03' },
    summary: { ...result().summary, netExtraMinutes: 60, actualEffectiveMinutes: 1080, extraMinutes: 120, mealAllowance: 25, mealDayCount: 1, attentionDayCount: 1 },
    outputPath: '/tmp/团队.xlsx',
  };
  const html = render(TeamOverview, { batch, selectedAccount: 'tester', onSelect: () => {} });
  assert.match(html, /2 位员工/);
  assert.ok(html.includes('测试员工') && html.includes('未知员工'));
  assert.match(html, /团队净剩/);
  assert.match(html, /团队每日净剩趋势/);
  assert.match(html, /未知日期不连线/);
  assert.ok(html.includes('待核对'), '未知净额显示待核对');
  assert.ok(html.includes('团队汇总已导出'));
  assert.match(html, /点击任意一行查看该员工每日明细/);
  assert.ok(html.includes('aria-label="查看 测试员工 的每日明细"'), '整行可点击并带可访问标签');
  assert.ok(html.includes('tabindex="0"'), '整行可用键盘聚焦');
});

test('餐补抽屉区分计补与未计原因且金额可累加', () => {
  assert.equal(render(MealAllowanceDrawer, { result: null, onClose: () => {} }), '');
  const days = [
    day({ workDate: '2026-11-02', netExtraMinutes: 180, mealAllowance: 25 }),
    day({ workDate: '2026-11-03', netExtraMinutes: 60, mealAllowance: 0 }),
    day({ workDate: '2026-11-04', requiredStandardMinutes: 0, actualEffectiveMinutes: 660, netExtraMinutes: 660, mealAllowance: 25, dayType: '普通周末' }),
  ];
  const html = render(MealAllowanceDrawer, { result: result({ days }), onClose: () => {} });
  assert.match(html, /餐补统计/);
  assert.match(html, /¥50/);
  assert.match(html, /工作日净剩超过 2 小时/);
  assert.match(html, /休息日实际工时超过 10 小时/);
  assert.match(html, /工作日净剩未超过 2 小时/);
  assert.match(html, /计补次数/);
});

test('关于弹窗展示版本、作者与更新入口', () => {
  const html = render(AboutDialog, { version: '0.4.4', author: '测试作者', onClose: () => {} });
  assert.match(html, /关于考勤统计/);
  assert.match(html, /版本：0\.4\.4/);
  assert.match(html, /测试作者/);
  assert.match(html, /检查更新/);
  assert.match(html, /打开 Release 下载页/);
  assert.match(html, /考勤资料在本机处理/);
});

test('考勤编辑面板提供快速时间输入与人工最终净剩', () => {
  const target = day();
  const auto = render(DayEditor, { day: target, value: { workDate: target.workDate }, onChange: () => {}, disabled: false });
  assert.match(auto, /上班日期与时间/);
  assert.match(auto, /下班日期与时间/);
  assert.match(auto, /2026\/12\/08 9:00/);
  assert.match(auto, /按 Enter 或离开字段确认/);
  assert.match(auto, /自动调休建议/);

  const manual = render(DayEditor, { day: target, value: { workDate: target.workDate, balanceAdjustmentMinutes: -480 }, onChange: () => {}, disabled: false });
  assert.match(manual, /最终净剩（小时）/);
  assert.match(manual, /手动调整原因（选填）/);
  assert.match(manual, /保存后当天净剩：−8h/);
  assert.match(manual, /恢复自动计算/);
});
