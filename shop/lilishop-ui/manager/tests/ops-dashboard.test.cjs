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

test('主题样式：plain 主色按钮悬停时保持亮白文字，不与 text/link 混用深色文字', () => {
  const themeCss = fs.readFileSync(path.join(__dirname, '../../brand/theme.css'), 'utf8');
  assert.doesNotMatch(
    themeCss,
    /\.el-button\.el-button--primary\.is-plain\s*,[\s\S]*?--el-button-hover-text-color:\s*var\(--el-color-primary-dark-2\)/,
    'is-plain 按钮悬停底色为深青，文字不能设为深青'
  );
  assert.match(
    themeCss,
    /\.el-button\.el-button--primary\.is-plain\s*\{[\s\S]*?--el-button-hover-text-color:\s*var\(--el-color-white/,
    'is-plain 按钮悬停文字须保持亮白色'
  );
});

test('运营手册：挂载在顶部栏右上角最左侧（otherRouter），与全局底座组件风格统一、含上游控台联动且无违禁符号', () => {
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

  // 必须复用全局底座标准容器与 Element Plus 组件，禁止自造野路子 hero / 原生 table / pill
  for (const requiredToken of [
    'class="search',
    '<el-card',
    '<el-tabs',
    '<el-tab-pane',
    '<el-table',
    '<el-table-column',
    '<el-descriptions',
    '<el-tag',
    '<el-alert',
  ]) {
    assert.equal(manualVue.includes(requiredToken), true, `ops-manual.vue 须使用全局标准组件 ${requiredToken}`);
  }
  for (const forbiddenCustom of ['manual-hero', 'manual-section', 'journey-table', 'chapter-pill']) {
    assert.equal(manualVue.includes(forbiddenCustom), false, `ops-manual.vue 禁止自造非标结构 ${forbiddenCustom}`);
  }

  // 校验手册内所有跳转路由名均在 R__liroam_menu.sql 或 router.js 中真实存在，防止点按钮无响应
  const menuSql = fs.readFileSync(
    path.join(__dirname, '../../../../modules/liroam-schema/src/main/resources/db/migration/liroam/R__liroam_menu.sql'),
    'utf8'
  );
  const validRoutes = new Set([
    ...[...menuSql.matchAll(/\(\d+,\s*2,\s*'([^']+)'/g)].map((m) => m[1]),
    ...[...routerJs.matchAll(/name:\s*["']([^"']+)["']/g)].map((m) => m[1]),
  ]);
  const usedRoutes = [
    ...[...manualVue.matchAll(/goRoute\(['"]([^'"]+)['"]/g)].map((m) => m[1]),
    ...[...manualVue.matchAll(/route:\s*["']([^"']+)["']/g)].map((m) => m[1]),
  ];
  assert.ok(usedRoutes.length >= 10, 'ops-manual.vue 应包含各业务环节跳转路由');
  for (const r of usedRoutes) {
    assert.equal(validRoutes.has(r), true, `ops-manual.vue 引用了不存在的路由名 ${r}`);
  }

  // goRoute 支持 query 参数（如 { tab: 'tariffs' }）并传给 util.openNewPage 与 router.push
  assert.match(manualVue, /function\s+goRoute\(\s*routeName\s*,\s*query\s*\)/, 'ops-manual.vue 的 goRoute 须支持 query 参数');
  assert.match(manualVue, /goRoute\(act\.route,\s*act\.query\)/, 'ops-manual.vue 步骤按钮须支持传递 act.query');
  assert.match(manualVue, /goRoute\(row\.route,\s*row\.query\)/, 'ops-manual.vue 表格快捷按钮须支持传递 row.query');

  // 第一章 5 步首单上架与入池连贯向导及精确子 Tab 直达按钮
  for (const stepText of [
    '上传并启用上游资费表',
    '去上传并启用资费表',
    '查看卡产品列表',
    '核对或新建套餐模板',
    '去新建套餐模板',
    '建立套餐映射',
    '去新增套餐映射',
    '走旅行卡上架向导生成商品与 SKU',
    '去旅行卡上架向导',
    '去查看已上架 SKU 与改价',
    '同步上游空卡入池并到买家端验收',
    '去卡台账同步空卡',
    '去哪点什么',
    '填哪几个关键项',
    '怎么算配好',
  ]) {
    assert.equal(manualVue.includes(stepText), true, `ops-manual.vue 第一章 5 步向导缺少：${stepText}`);
  }
  for (const tabTarget of ['tariffs', 'products', 'templates', 'offerings', 'listing', 'skus']) {
    assert.match(manualVue, new RegExp(`tab:\\s*["']${tabTarget}["']`), `ops-manual.vue 缺少子标签直达 query tab=${tabTarget}`);
  }

  // 三个含子 Tab 的聚合容器页须同时支持初始化、onActivated（keep-alive 二次跳转）与 watch(route.query.tab)
  const cardProductsVue = fs.readFileSync(path.join(__dirname, '../src/views/liroam/catalog/CardProducts.vue'), 'utf8');
  const planOfferingsFile = fs.readFileSync(path.join(__dirname, '../src/views/liroam/catalog/PlanOfferings.vue'), 'utf8');
  const travelListingVue = fs.readFileSync(path.join(__dirname, '../src/views/liroam/catalog/TravelCardListing.vue'), 'utf8');
  for (const [name, src] of [
    ['CardProducts.vue', cardProductsVue],
    ['PlanOfferings.vue', planOfferingsFile],
    ['TravelCardListing.vue', travelListingVue],
  ]) {
    assert.match(src, /onActivated/, `${name} 须支持 keep-alive onActivated 子 Tab 同步`);
    assert.match(src, /watch\(\s*\(\)\s*=>\s*route\.query\.tab/, `${name} 须监听 route.query.tab 变化动态切换子 Tab`);
  }

  // 顶部快捷跳转按钮不能单独把「运营看板」设为实心激活态，所有快捷按钮须统一带 plain
  const headerActionsBlock = manualVue.match(/<div class="lr-header-actions">([\s\S]*?)<\/div>/)?.[1] || '';
  const headerBtns = [...headerActionsBlock.matchAll(/<el-button\b[^>]*>/g)].map((m) => m[0]);
  assert.ok(headerBtns.length >= 4, '顶部栏应有快捷跳转按钮');
  for (const btn of headerBtns) {
    assert.match(btn, /\bplain\b/, `顶部快捷跳转按钮不应默认处于实心激活态: ${btn}`);
  }

  // 步骤条标题须设置 white-space: nowrap 与 max-width: none 防止断字换行
  assert.match(manualVue, /white-space:\s*nowrap/, '步骤条标题须设置 white-space: nowrap 防止换行');
  assert.match(manualVue, /max-width:\s*none/, '步骤条标题须解除 Element Plus 默认 max-width: 50% 限制');

  // 六大核心板块（含 mvne-oss.quadcell.com 上游联动观测与退款/渠道/分销/支付周边机制）与关键白话业务口径齐全
  for (const text of [
    '上架一个套餐的先后顺序',
    '汇率与周边配置是怎么联动的',
    '用户从买卡到用完',
    '上游控台联动观测',
    '退款、渠道、分销与支付',
    '日常运营每日必看清单',
    'mvne-oss.quadcell.com',
    'service-profile',
    'data-package',
    'imsi-inventory',
    'sim-info',
    'sim-data-usage',
    'package-order-summary',
    'Provisioned',
    'Activated',
    '2004',
    'packCode',
    '港币（HKD）',
    '人民币（CNY）',
    '仅提醒 + 人工确认',
    '已下单锁价',
    '同卡加包',
    '待实名',
    '实名后交付',
    '纯软卡',
    '退款规则',
    '外部渠道',
    '买家认领',
    '底价差',
    '支付通道',
    '功能开关',
    'svcCode',
    'Area Group',
    '45407_D',
    '45407',
    '手机号码月租费',
    '上游服务配置码',
  ]) {
    assert.equal(manualVue.includes(text), true, `ops-manual.vue 缺少 ${text}`);
  }

  // 套餐映射页（PlanOfferings.vue）须支持录入与展示上游服务配置码 svcCode（写入 upstreamPayload）、下拉选择远端流量包与在线新建上游流量包
  const planOfferingsVue = fs.readFileSync(path.join(__dirname, '../src/views/liroam/catalog/PlanOfferings.vue'), 'utf8');
  for (const token of [
    'svcCode',
    'upstreamPayload',
    '上游服务配置码',
    'getSupplierUpstreamCapabilities',
    'listSupplierRemotePackages',
    'listSupplierRemoteProfileOptions',
    'createSupplierRemotePackage',
    '在线新建上游流量包',
  ]) {
    assert.equal(planOfferingsVue.includes(token), true, `PlanOfferings.vue 缺少 ${token}`);
  }

  // 卡台账（CardLedger.vue）须支持「从上游同步空卡」一键幂等入池
  const cardLedgerVue = fs.readFileSync(path.join(__dirname, '../src/views/liroam/cards/CardLedger.vue'), 'utf8');
  for (const token of ['从上游同步空卡', 'syncPoolFromUpstream']) {
    assert.equal(cardLedgerVue.includes(token), true, `CardLedger.vue 缺少 ${token}`);
  }

  // 运营手册须覆盖后台直连下拉选包、在线直建流量包、从上游同步空卡与多供应商隔离说明
  for (const token of ['在线新建上游流量包', '从上游同步空卡', '多供应商隔离']) {
    assert.equal(manualVue.includes(token), true, `ops-manual.vue 缺少 ${token}`);
  }

  // 遵守令牌规范，不写死色值、不用 · — 「 」 -> → 与 emoji
  assert.doesNotMatch(manualVue, /#[0-9a-fA-F]{3,8}\b/, 'ops-manual.vue 写了色值');
  assert.doesNotMatch(manualVue, /\brgba?\(|\bhsla?\(/, 'ops-manual.vue 写了 rgb / hsl');
  assert.doesNotMatch(manualVue, /[·—「」『』→]|->/, 'ops-manual.vue 含禁用符号 · — 「 」 『 』 -> →');
  assert.doesNotMatch(manualVue, /\p{Extended_Pictographic}/u, 'ops-manual.vue 含 emoji');
});

test('强刷后未点左侧菜单（currNav=home_index）直接从运营手册跳转：tagsList 包含全量菜单且 pageOpenedList 立即出现中文页签并更新 query', () => {
  const utilSrc = fs.readFileSync(path.join(__dirname, '../src/libs/util.js'), 'utf8');
  const appStoreSrc = fs.readFileSync(path.join(__dirname, '../src/stores/app.js'), 'utf8');

  // 1. initMenuData 中必须在 currNav === 'home_index' 提前 return 之前完成全量路由与 tagsList 同步
  const setTagsIdx = utilSrc.indexOf('appStore.setTagsList(');
  const homeReturnIdx = utilSrc.indexOf("if (currNav === 'home_index')");
  assert.ok(setTagsIdx > 0 && homeReturnIdx > 0 && setTagsIdx < homeReturnIdx, 'util.initMenuData 必须在 currNav === home_index return 之前调用 setTagsList 初始化全量菜单标签');

  // 2. bootstrapDynamicRoutesFromCache 或 initRouter 在有缓存 menuData 时须同步初始化菜单标签
  assert.match(utilSrc, /attachFirstRouterName/, 'util.js 须统一补齐 firstRouterName 确保跨模块跳转时左侧菜单联动');

  // 3. appStore.setTagsList 须按 name 去重合并，防止多次 initMenuData 重复堆积
  assert.match(appStoreSrc, /setTagsList\(list\)\s*\{[\s\S]*?new Set/, 'stores/app.js 的 setTagsList 须按 name 去重');

  // 4. 行为级沙盒验证：模拟在 /ops-manual 强刷后 currNav=home_index（从未点过左侧菜单），直接点击手册按钮跳转
  const otherChildren = [
    { path: 'home', title: '首页', name: 'home_index' },
    { path: 'ops-manual', title: '运营手册', name: 'ops-manual' },
  ];
  const fakeStore = {
    added: false,
    navList: [],
    currNav: '',
    currNavTitle: '',
    menuList: [],
    routers: [{ children: [...otherChildren] }],
    tagsList: [...otherChildren],
    pageOpenedList: [
      { title: '首页', path: '', name: 'home_index' },
      { title: '运营手册', path: 'ops-manual', name: 'ops-manual' },
    ],
    setNavList(list) { this.navList = list; },
    setCurrNav(v) { this.currNav = v; },
    setCurrNavTitle(v) { this.currNavTitle = v; },
    updateMenulist(routes) { this.menuList = routes; },
    updateAppRouter(routes) { this.routers = [{ children: [...otherChildren] }, ...(routes || [])]; },
    setTagsList(list) {
      const merged = [...otherChildren];
      const seen = new Set(merged.map((item) => item && item.name).filter(Boolean));
      for (const item of list || []) {
        const target = item && item.children ? item.children[0] : item;
        if (target && target.name && !seen.has(target.name)) {
          seen.add(target.name);
          merged.push(target);
        }
      }
      this.tagsList = merged;
    },
    increateTag(tagObj) { this.pageOpenedList.push(tagObj); },
    updateOpenedList(get) {
      const openedPage = this.pageOpenedList[get.index];
      if (get.argu) openedPage.argu = get.argu;
      if (get.query) openedPage.query = get.query;
      this.pageOpenedList.splice(get.index, 1, openedPage);
    },
  };
  const fakeRouter = {
    currentRoute: { value: { name: 'ops-manual', path: '/ops-manual', fullPath: '/ops-manual' } },
    hasRoute: () => true,
    getRoutes: () => [],
  };
  const sampleMenuData = [
    {
      name: 'liroam',
      title: '漫游',
      level: 0,
      children: [
        {
          name: 'liroamCatalog',
          title: '目录与定价',
          level: 1,
          children: [
            { name: 'liroamCardProducts', title: '卡产品与资费', level: 2, frontRoute: 'liroam/catalog/CardProducts' },
            { name: 'liroamPlanOfferings', title: '套餐模板与映射', level: 2, frontRoute: 'liroam/catalog/PlanOfferings' },
            { name: 'liroamTravelCardListing', title: '旅行卡上架', level: 2, frontRoute: 'liroam/catalog/TravelCardListing' },
          ],
        },
      ],
    },
  ];
  const fakeWindow = {
    localStorage: {
      store: { menuData: JSON.stringify(sampleMenuData), currNav: 'home_index' },
      getItem(k) { return this.store[k] || null; },
      setItem(k, v) { this.store[k] = String(v); },
    },
    document: { title: '' },
  };
  const runnableUtilSrc = utilSrc
    .replace(/^import .*$/gm, '')
    .replace(/^export default util;\s*$/m, 'return util;');
  const loadUtil = new Function('lazyLoading', 'getRouter', 'useAppStore', 'Cookies', 'window', runnableUtilSrc);
  const utilInstance = loadUtil((p) => p, () => fakeRouter, () => fakeStore, { get: () => '1' }, fakeWindow);

  // 强刷后即使 currNav=home_index（从未点过左侧菜单），openNewPage 也能自动从 menuData 初始化全量 tagsList 并生成中文页签
  utilInstance.openNewPage('liroamCardProducts', undefined, { tab: 'tariffs' });
  const cardProdTag = fakeStore.pageOpenedList.find((p) => p.name === 'liroamCardProducts');
  assert.ok(cardProdTag, '首次从运营手册点击按钮后，pageOpenedList 须立即生成 liroamCardProducts 页签');
  assert.equal(cardProdTag.title, '卡产品与资费', '页签须显示中文菜单名「卡产品与资费」');
  assert.deepEqual(cardProdTag.query, { tab: 'tariffs' }, '页签须携带 query: { tab: "tariffs" }');
  assert.equal(cardProdTag.firstRouterName, 'liroam', '页签须携带一级菜单标识以驱动左侧菜单联动');

  // 再次从运营手册点击同一页面的另一个子 Tab 按钮（查看卡产品列表），页签不重复且 query 更新为 products
  utilInstance.openNewPage('liroamCardProducts', undefined, { tab: 'products' });
  const allCardProdTags = fakeStore.pageOpenedList.filter((p) => p.name === 'liroamCardProducts');
  assert.equal(allCardProdTags.length, 1, '再次点击同一路由不同子 Tab 时不得重复生成页签');
  assert.deepEqual(allCardProdTags[0].query, { tab: 'products' }, '已有页签的 query 须更新为 { tab: "products" }');
});
