/**
 * 运营看板：趋势补零、迷你折线、权限降级、自动刷新（页面不可见暂停）与模板口径。
 * 纯函数在 views/liroam/ops/ops-dashboard.js，源码直接加载（无依赖）。
 */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const opsDir = path.join(__dirname, '../src/views/liroam/ops');
const read = (file) => fs.readFileSync(path.join(opsDir, file), 'utf8');

function load() {
  const utils = fs.readFileSync(path.join(__dirname, '../src/utils/liroam.js'), 'utf8').replace(/^export /gm, '');
  const mod = read('ops-dashboard.js').replace(/^import .*$/gm, '').replace(/^export /gm, '');
  return new Function(utils + mod + '; return { TREND_RANGES, lastDays, fillTrend, todayOf, hasTrendData, sparkPoints, dashboardPlan, quickEntries, startAutoRefresh, dayHeading };')();
}

const { TREND_RANGES, lastDays, fillTrend, todayOf, hasTrendData, sparkPoints, dashboardPlan, quickEntries, startAutoRefresh, dayHeading } = load();

const row = (day, extra = {}) => ({
  day, lines: 1, shopPaidFen: 100, channelPaidFen: 50, cardsDelivered: 1, refundFen: 0, costFen: 30, commissionFen: 0, grossFen: 120, ...extra,
});

test('趋势区间：7 / 14 / 30 日', () => {
  assert.deepEqual(TREND_RANGES, [7, 14, 30]);
});

test('lastDays：按区间天数升序，含当天，跨月跨年', () => {
  const days = lastDays(7, new Date(2026, 10, 29));
  assert.equal(days.length, 7);
  assert.equal(days[0], '2026-11-23');
  assert.equal(days[6], '2026-11-29');
  const across = lastDays(30, new Date(2027, 0, 5));
  assert.equal(across.length, 30);
  assert.equal(across[0], '2026-12-07');
  assert.equal(across[29], '2027-01-05');
});

test('fillTrend：缺失日期补零，长度等于区间天数，区间外的行丢弃', () => {
  for (const n of TREND_RANGES) {
    const days = lastDays(n, new Date(2026, 10, 29));
    const series = fillTrend(days, [row('2026-11-29'), row('2026-11-27', { lines: 4 }), row('2020-01-01')]);
    assert.equal(series.length, n);
    assert.deepEqual(series.map((d) => d.day), days);
  }
  const days = lastDays(7, new Date(2026, 10, 29));
  const series = fillTrend(days, [row('2026-11-29'), row('2026-11-27', { lines: 4 })]);
  assert.deepEqual(series[0], {
    day: '2026-11-23', lines: 0, paidFen: 0, shopPaidFen: 0, channelPaidFen: 0, cardsDelivered: 0, refundFen: 0, costFen: 0, grossFen: 0,
  });
  assert.equal(series[4].lines, 4);
  assert.equal(series[6].paidFen, 150);
  assert.equal(series[6].shopPaidFen, 100);
  assert.equal(series[6].grossFen, 120);
});

test('fillTrend：接口没返回（null / 非数组）时整段为零', () => {
  const days = lastDays(7, new Date(2026, 10, 29));
  for (const rows of [null, undefined, {}, []]) {
    const series = fillTrend(days, rows);
    assert.equal(series.length, 7);
    assert.ok(series.every((d) => d.paidFen === 0 && d.lines === 0 && d.grossFen === 0));
  }
});

test('todayOf：取序列最后一天，空序列为 null', () => {
  const days = lastDays(7, new Date(2026, 10, 29));
  const series = fillTrend(days, [row('2026-11-29', { lines: 8 })]);
  assert.equal(todayOf(series).lines, 8);
  assert.equal(todayOf(series).day, '2026-11-29');
  assert.equal(todayOf([]), null);
});

test('hasTrendData：整段为零显示空态，任一日有订单或金额即有数据', () => {
  const days = lastDays(7, new Date(2026, 10, 29));
  assert.equal(hasTrendData(fillTrend(days, [])), false);
  assert.equal(hasTrendData(fillTrend(days, [row('2026-11-25', { shopPaidFen: 0, channelPaidFen: 0, grossFen: 0, lines: 0 })])), false);
  assert.equal(hasTrendData(fillTrend(days, [row('2026-11-25')])), true);
  assert.equal(hasTrendData([]), false);
});

test('sparkPoints：最大值贴顶、最小值贴底，常数序列居中，单点不报错', () => {
  assert.equal(sparkPoints([0, 10], 100, 20, 2), '0,18 100,2');
  assert.equal(sparkPoints([5, 5, 5], 100, 20, 2), '0,10 50,10 100,10');
  assert.equal(sparkPoints([3], 100, 20, 2), '0,10 100,10');
  assert.equal(sparkPoints([], 100, 20, 2), '');
});

test('权限降级：有 money 才有趋势；无 money 看板头改为待办数；无 ops 没有待处理与告警', () => {
  assert.deepEqual(dashboardPlan({ ops: true, money: true }), { head: 'money', trend: true, backlog: true, alerts: true, quick: true });
  assert.deepEqual(dashboardPlan({ ops: true, money: false }), { head: 'backlog', trend: false, backlog: true, alerts: true, quick: true });
  assert.deepEqual(dashboardPlan({ ops: false, money: true }), { head: 'money', trend: true, backlog: false, alerts: false, quick: true });
  assert.deepEqual(dashboardPlan({ ops: false, money: false }), { head: null, trend: false, backlog: false, alerts: false, quick: false });
});

test('快捷入口：只列已有路由，固定顺序', () => {
  const all = quickEntries(() => true);
  assert.deepEqual(all.map((e) => e.name), [
    'liroamCards', 'liroamManualTasks', 'liroamRefunds', 'liroamRepriceSuggestions', 'liroamReconciliation', 'liroamOpsReports',
  ]);
  assert.deepEqual(all.map((e) => e.label), ['卡台账', '人工待办', '退款单', '调价建议', '日对账', '报表']);
  assert.deepEqual(quickEntries((n) => n === 'liroamRefunds' || n === 'liroamCards').map((e) => e.name), ['liroamCards', 'liroamRefunds']);
  assert.deepEqual(quickEntries(() => false), []);
});

test('日期标题：日期与星期', () => {
  assert.equal(dayHeading(new Date(2026, 10, 29)), '2026-11-29 周日');
  assert.equal(dayHeading(new Date(2026, 10, 30)), '2026-11-30 周一');
});

function fakeDocument(hidden = false) {
  const listeners = new Set();
  return {
    hidden,
    addEventListener: (type, fn) => type === 'visibilitychange' && listeners.add(fn),
    removeEventListener: (type, fn) => type === 'visibilitychange' && listeners.delete(fn),
    setHidden(value) {
      this.hidden = value;
      listeners.forEach((fn) => fn());
    },
    listenerCount: () => listeners.size,
  };
}

test('自动刷新：每 60 秒一次，页面不可见时跳过，可见后补一次，停止后清理', (t) => {
  t.mock.timers.enable({ apis: ['setInterval', 'Date'] });
  const doc = fakeDocument();
  let calls = 0;
  const stop = startAutoRefresh(() => { calls += 1; }, { doc });

  t.mock.timers.tick(59000);
  assert.equal(calls, 0);
  t.mock.timers.tick(1000);
  assert.equal(calls, 1);

  doc.setHidden(true);
  t.mock.timers.tick(180000);
  assert.equal(calls, 1, '不可见时不刷新');

  doc.setHidden(false);
  assert.equal(calls, 2, '回到可见且已过一个周期，立即补一次');

  t.mock.timers.tick(30000);
  doc.setHidden(true);
  doc.setHidden(false);
  assert.equal(calls, 2, '没到一个周期，切回可见不重复刷新');

  stop();
  assert.equal(doc.listenerCount(), 0);
  t.mock.timers.tick(120000);
  assert.equal(calls, 2);
});

test('模板口径：告警行有去处理链接，趋势区块受权限开关，副标无装饰符号', () => {
  const dash = read('OpsDashboard.vue');
  assert.match(dash, /去处理/);
  assert.match(dash, /<router-link[^>]*ALERTS_ROUTE/);
  assert.match(dash, /v-if="plan\.trend"/);
  assert.match(dash, /OpsTrendChart/);
  assert.match(dash, /el-skeleton/);
  assert.match(dash, /加载失败/);
});

test('看板源码：不写色值、不用 · — 与 emoji', () => {
  for (const file of ['OpsDashboard.vue', 'OpsTrendChart.vue', 'OpsSparkline.vue', 'ops-dashboard.js']) {
    const source = read(file);
    assert.doesNotMatch(source, /#[0-9a-fA-F]{3,8}\b/, `${file} 写了色值`);
    assert.doesNotMatch(source, /\brgba?\(|\bhsla?\(/, `${file} 写了 rgb / hsl`);
    assert.doesNotMatch(source, /[·—]/, `${file} 含装饰符号`);
    assert.doesNotMatch(source, /\p{Extended_Pictographic}/u, `${file} 含 emoji`);
  }
});

test('运营手册：挂载在顶部栏右上角最左侧（otherRouter），覆盖四大核心章节且遵守令牌样式规范', () => {
  const mainVue = fs.readFileSync(path.join(__dirname, '../src/views/Main.vue'), 'utf8');
  const routerJs = fs.readFileSync(path.join(__dirname, '../src/router/router.js'), 'utf8');
  const manualPath = path.join(__dirname, '../src/views/liroam/ops-manual.vue');
  assert.equal(fs.existsSync(manualPath), true, '缺少 views/liroam/ops-manual.vue');
  const manualVue = fs.readFileSync(manualPath, 'utf8');

  // 顶部栏右上角 user-module 最左侧为运营手册入口（位于 message-tip 之前）
  const userModIdx = mainVue.indexOf('user-module');
  const manualBtnIdx = mainVue.indexOf('运营手册');
  const msgTipIdx = mainVue.indexOf('<message-tip');
  assert.ok(userModIdx > 0 && manualBtnIdx > userModIdx && manualBtnIdx < msgTipIdx, '运营手册入口须位于顶部栏右上角最左侧');

  // 路由注册在 otherRouter 下
  assert.match(routerJs, /path:\s*["']ops-manual["']/);
  assert.match(routerJs, /name:\s*["']ops-manual["']/);
  assert.match(routerJs, /views\/liroam\/ops-manual\.vue/);

  // 四大核心章节与关键白话业务口径齐全
  for (const text of [
    '上架一个套餐的先后顺序',
    '汇率与周边配置是怎么联动的',
    '用户从买卡到用完',
    '日常运营每日必看清单',
    'packCode',
    '港币（HKD）',
    '人民币（CNY）',
    '仅提醒 + 人工确认',
    '已下单锁价',
    '同卡加包',
    '待实名',
  ]) {
    assert.equal(manualVue.includes(text), true, `ops-manual.vue 缺少「${text}」`);
  }

  // 遵守令牌规范，不写死色值、不用 · — 与 emoji
  assert.doesNotMatch(manualVue, /#[0-9a-fA-F]{3,8}\b/, 'ops-manual.vue 写了色值');
  assert.doesNotMatch(manualVue, /\brgba?\(|\bhsla?\(/, 'ops-manual.vue 写了 rgb / hsl');
  assert.doesNotMatch(manualVue, /[·—]/, 'ops-manual.vue 含装饰符号');
  assert.doesNotMatch(manualVue, /\p{Extended_Pictographic}/u, 'ops-manual.vue 含 emoji');
});
