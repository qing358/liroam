import assert from 'node:assert/strict';
import test from 'node:test';

import {
  PLAN_TEMPLATES,
  applyRounding,
  assertWhiteLabelText,
  buildGoodsCopy,
  computeRetailPriceFen,
  deterministicRequestKey,
  filterUnboundPlans,
  formatUpstreamPackageCode,
  parseArgs,
} from './seed-catalog.mjs';

test('parseArgs 解析默认参数与显式覆盖参数，拒绝非法毛利率与枚举', () => {
  assert.deepEqual(parseArgs([]), {
    supplierCode: null,
    marginRate: 0.35,
    rounding: 'TAIL_9',
    mode: 'LISTED',
  });
  assert.deepEqual(parseArgs(['--supplier-code', 'QUADCELL', '--margin-rate=0.4', '--rounding', 'YUAN', '--mode=DRAFT']), {
    supplierCode: 'QUADCELL',
    marginRate: 0.4,
    rounding: 'YUAN',
    mode: 'DRAFT',
  });
  assert.throws(() => parseArgs(['--margin-rate', '0.95']), /margin-rate/);
  assert.throws(() => parseArgs(['--margin-rate', '-0.1']), /margin-rate/);
  assert.throws(() => parseArgs(['--rounding', 'MAGIC']), /rounding/);
  assert.throws(() => parseArgs(['--mode', 'UNKNOWN']), /mode/);
});

test('applyRounding 与 computeRetailPriceFen 按成本、汇率、毛利率及尾数规则计算人民币分', () => {
  assert.equal(applyRounding(2510, 'TAIL_9'), 2590);
  assert.equal(applyRounding(2595, 'TAIL_9'), 2690);
  assert.equal(applyRounding(2510, 'YUAN'), 2600);
  assert.equal(applyRounding(2510.4, 'FEN'), 2510);

  const fen = computeRetailPriceFen({
    unitCostHkd: 4.5,
    dataGb: 5,
    cardFeeHkd: 4,
    fxHkdToCny: 0.92,
    marginRate: 0.35,
    rounding: 'TAIL_9',
  });
  // 批发成本 = (22.5 + 4) * 0.92 = 24.38 CNY = 2438 分；/ 0.65 = 3750.77 分 -> TAIL_9 为 3790 分
  assert.equal(fen, 3790);
});

test('formatUpstreamPackageCode 产出与模拟上游解析器兼容的标准套餐码', () => {
  assert.equal(formatUpstreamPackageCode({ dataGb: 5, validityDays: 7 }), '5GB-7D');
  assert.equal(formatUpstreamPackageCode({ dataGb: 3, validityDays: 3, voiceMinutes: 60, smsCount: 30 }), '3GB-3D-60MIN-30SMS');
});

test('buildGoodsCopy 生成纯白牌商品文案，assertWhiteLabelText 拦截任何上游商号或资源码泄露', () => {
  const copy = buildGoodsCopy({
    destinationName: '日本',
    isGroup: false,
    form: 'ESIM',
    skuKind: 'NEW_CARD',
    hasVoiceSms: false,
    kycBlocked: false,
  });
  assert.doesNotThrow(() => {
    assertWhiteLabelText(copy.goodsName);
    assertWhiteLabelText(copy.sellingPoint);
    assertWhiteLabelText(copy.intro);
  });
  assert.throws(() => assertWhiteLabelText('日本 Quadcell 高速卡'), /上游或违禁词/);
  assert.throws(() => assertWhiteLabelText('香港 45412_H 免实名卡'), /上游或违禁词/);
  assert.throws(() => assertWhiteLabelText('由拉卡拉提供收单'), /上游或违禁词/);
});

test('filterUnboundPlans 与 deterministicRequestKey 保证重跑幂等不重复建 SKU', () => {
  const plans = [
    { offeringId: 101, priceFen: 2990 },
    { offeringId: 102, priceFen: 4990 },
  ];
  const existingSkus = [
    { offeringId: 101, form: 'ESIM' },
    { offeringId: 102, form: 'PHYSICAL' },
  ];
  assert.deepEqual(filterUnboundPlans(plans, existingSkus, 'ESIM'), [{ offeringId: 102, priceFen: 4990 }]);
  assert.deepEqual(filterUnboundPlans(plans, [
    { offeringId: 101, form: 'ESIM' },
    { offeringId: 102, form: 'ESIM' },
  ], 'ESIM'), []);

  const k1 = deterministicRequestKey('seed-cat', 'SUP_B', 7, 'R:JP', 'ESIM', 'BASE', [101, 102]);
  const k2 = deterministicRequestKey('seed-cat', 'SUP_B', 7, 'R:JP', 'ESIM', 'BASE', [102, 101]);
  assert.equal(k1, k2);
  assert.ok(k1.length <= 64);

  for (const tpl of PLAN_TEMPLATES) {
    assert.doesNotMatch(tpl.name, /[+&<>]/, `套餐名 ${tpl.name} 不得含易被壳 XSS 过滤转义的符号`);
  }
});
