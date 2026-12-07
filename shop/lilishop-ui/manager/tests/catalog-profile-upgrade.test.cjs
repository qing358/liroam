/**
 * 上游配置在线创建、多国多形态上架与看板上游全盘监控测试。
 */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const srcDir = path.join(__dirname, '../src');
const readSrc = (rel) => fs.readFileSync(path.join(srcDir, rel), 'utf8');

test('api/liroam.js：暴露在线创建服务配置码、已映射区域范围与看板上游全盘监控接口', () => {
  const api = readSrc('api/liroam.js');
  for (const fn of [
    'createSupplierRemoteProfileOption',
    'createUpstreamProfileOption',
    'listListingMappedScopes',
    'getOpsUpstreamOverview',
  ]) {
    assert.equal(api.includes(fn), true, `api/liroam.js 缺少 ${fn}`);
  }
});

test('PlanOfferings.vue：支持在线新建服务配置码、流量包高级参数、多国家自由多选及未启用资费表防呆提示', () => {
  const vue = readSrc('views/liroam/catalog/PlanOfferings.vue');
  for (const token of [
    '在线新建服务配置码',
    'createSupplierRemoteProfileOption',
    '高级参数',
    'dTrim',
    'quotaType',
    'fupEnabled',
    'fupSpeedKbps',
    'apnSetting',
    'cycleNum',
    'regionCodes',
    '当前卡产品尚未启用资费表',
    '前往资费表',
    '可按国家或名称搜索上游全部流量包，底层卡型由服务配置码区分',
  ]) {
    assert.equal(vue.includes(token), true, `PlanOfferings.vue 缺少 ${token}`);
  }
  assert.doesNotMatch(vue, /#[0-9a-fA-F]{3,8}\b/, 'PlanOfferings.vue 写了色值');
  assert.doesNotMatch(vue, /\brgba?\(|\bhsla?\(/, 'PlanOfferings.vue 写了 rgb / hsl');
  assert.doesNotMatch(vue, /[·—「」『』]/, 'PlanOfferings.vue 含禁用符号');
});

test('ListingWizard.vue：支持多形态同时勾选、已配置套餐映射组合一键点选、多国家自由多选及未启用资费表防呆提示', () => {
  const vue = readSrc('views/liroam/catalog/ListingWizard.vue');
  for (const token of [
    'el-checkbox-group',
    'forms',
    'regionCodes',
    'listListingMappedScopes',
    '已配置套餐映射的区域',
    '当前卡产品尚未启用资费表',
    '前往资费表',
  ]) {
    assert.equal(vue.includes(token), true, `ListingWizard.vue 缺少 ${token}`);
  }
  assert.doesNotMatch(vue, /#[0-9a-fA-F]{3,8}\b/, 'ListingWizard.vue 写了色值');
  assert.doesNotMatch(vue, /\brgba?\(|\bhsla?\(/, 'ListingWizard.vue 写了 rgb / hsl');
  assert.doesNotMatch(vue, /[·—「」『』]/, 'ListingWizard.vue 含禁用符号');
});

test('OpsDashboard.vue：顶部核心区展示上游全盘运行监控、卡状态分布与刷新按钮', () => {
  const vue = readSrc('views/liroam/ops/OpsDashboard.vue');
  for (const token of [
    '上游全盘运行监控',
    '刷新上游数据',
    'getOpsUpstreamOverview',
    'totalCards',
    'idleCount',
    'provisionedCount',
    'activatedCount',
    'suspendedCount',
    'totalDataMb',
    'totalVoiceMinutes',
    'totalSmsCount',
  ]) {
    assert.equal(vue.includes(token), true, `OpsDashboard.vue 缺少 ${token}`);
  }
  assert.doesNotMatch(vue, /#[0-9a-fA-F]{3,8}\b/, 'OpsDashboard.vue 写了色值');
  assert.doesNotMatch(vue, /\brgba?\(|\bhsla?\(/, 'OpsDashboard.vue 写了 rgb / hsl');
  assert.doesNotMatch(vue, /[·—「」『』]/, 'OpsDashboard.vue 含禁用符号');
});
