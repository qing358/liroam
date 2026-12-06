/**
 * 管理后台「支付通道与路由」管控页及财务日对账通道切换单测（先红后绿）。
 * 覆盖：菜单 front_route 视图挂载、API 契约路径与参数、密钥脱敏不回显与留空不覆盖、
 * WECHAT_MP 硬锁定支付宝/云闪付、未就绪通道禁用防呆、全关断流二次确认、支付尝试列表双格式兼容、对账 channelCode 参数与品牌符号门禁。
 */
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const managerSrc = path.join(__dirname, '../src');
const readSrc = (rel) => fs.readFileSync(path.join(managerSrc, rel), 'utf8');

function loadModules() {
  const utils = readSrc('utils/liroam.js').replace(/^export /gm, '');
  const routing = readSrc('views/liroam/payment/payment-routing.js')
    .replace(/^import .*$/gm, '')
    .replace(/^export /gm, '');
  return new Function(
    utils +
      '\n' +
      routing +
      `; return {
        PAYMENT_RECON_CHANNELS,
        reconScopeText,
        buildPaymentReconPayload,
        PAYMENT_TERMINALS,
        PAYMENT_METHODS,
        ATTEMPT_STATUSES,
        LAKALA_GATEWAY_PRESETS,
        channelBadgeMeta,
        resolveChannelFields,
        createChannelDraft,
        buildChannelUpdatePayload,
        formatProbeOutcome,
        isForbiddenRouteCell,
        channelOptionState,
        buildRouteMatrixRows,
        detectZeroActiveRisk,
        toSaveRoutesPayload,
        normalizeAttemptPage,
        normalizeRefundAttemptPage,
        buildAttemptQueryParams,
        formatUtc8Time,
      };`
  )();
}

test('菜单 front_route 视图存在且未被动态路由列入弃用清单', () => {
  const frontRoute = 'liroam/payment/PaymentRouting';
  const viewFile = path.join(managerSrc, 'views', `${frontRoute}.vue`);
  assert.equal(fs.existsSync(viewFile), true, '缺少 PaymentRouting.vue 视图文件');

  const utilJs = readSrc('libs/util.js');
  assert.doesNotMatch(utilJs, /liroam\/payment\/PaymentRouting/, '不应被列入 DEPRECATED_FRONT_ROUTES');

  const lazyJs = readSrc('libs/lazyLoading.js');
  assert.match(lazyJs, /require\.context\("@\/views",\s*true,\s*\/\\\.vue\$\/\)/);
});

test('API 封装严格对齐宿主机后端契约路径与方法', () => {
  const apiJs = readSrc('api/liroam.js');
  assert.match(apiJs, /export const listPaymentChannels\s*=[\s\S]*?getRequest\("\/liroam\/payment-routing\/channels"\)/);
  assert.match(apiJs, /export const updatePaymentChannel\s*=[\s\S]*?putRequest\(`\/liroam\/payment-routing\/channels\/\$\{encodeURIComponent\(code\)\}`/);
  assert.match(apiJs, /export const probePaymentChannel\s*=[\s\S]*?postRequest\(`\/liroam\/payment-routing\/channels\/\$\{encodeURIComponent\(code\)\}\/probe`/);
  assert.match(apiJs, /export const listPaymentRoutes\s*=[\s\S]*?getRequest\("\/liroam\/payment-routing\/routes"\)/);
  assert.match(apiJs, /export const savePaymentRoutes\s*=[\s\S]*?putRequest\("\/liroam\/payment-routing\/routes",\s*\{\s*routes\s*\}/);
  assert.match(apiJs, /export const listPaymentAttempts\s*=[\s\S]*?getRequest\("\/liroam\/payment-routing\/attempts",\s*params\)/);
  assert.match(apiJs, /export const runPaymentRecon\s*=[\s\S]*?postRequest\("\/liroam\/recon\/payment"/);
});

test('通道草稿与保存载荷：密钥绝不明文填入输入框，留空不覆盖后端既有密文，修改才上送，显式清空传 __CLEAR__', () => {
  const { resolveChannelFields, createChannelDraft, buildChannelUpdatePayload } = loadModules();

  const lakalaChannel = {
    channelCode: 'LAKALA',
    displayName: '拉卡拉聚合收单',
    enabled: true,
    simulated: false,
    config: {
      baseUrl: 'https://s2.lakala.com',
      appId: 'OP123456',
      serialNo: '01abcdef',
      merchantNo: '8221000',
      termNo: 'D90001',
      subAppId: '',
    },
    secretConfigured: {
      privateKeyPem: true,
      gatewayCertPems: true,
    },
    secretMasks: {
      privateKeyPem: 'PEM 已加密配置（长度 1679）',
      gatewayCertPems: 'PEM 已加密配置（长度 1240）',
    },
    fields: [
      { key: 'baseUrl', label: '开放平台网关地址', secret: false, required: true, placeholder: 'https://s2.lakala.com' },
      { key: 'appId', label: '开放平台 AppID', secret: false, required: true, placeholder: 'OP0000...' },
      { key: 'serialNo', label: '商户证书序列号', secret: false, required: true, placeholder: '01...' },
      { key: 'merchantNo', label: '银联商户号', secret: false, required: true, placeholder: '822...' },
      { key: 'termNo', label: '终端号', secret: false, required: true, placeholder: 'D9...' },
      { key: 'subAppId', label: '关联小程序 AppID', secret: false, required: false, placeholder: 'wx...' },
      { key: 'privateKeyPem', label: '商户 API 私钥(PEM)', secret: true, required: true, placeholder: '-----BEGIN PRIVATE KEY-----' },
      { key: 'gatewayCertPems', label: '网关验签公钥证书(.cer)', secret: true, required: true, placeholder: '-----BEGIN CERTIFICATE-----' },
    ],
  };

  const fields = resolveChannelFields(lakalaChannel);
  assert.equal(fields.length, 8);

  const draft = createChannelDraft(lakalaChannel);
  assert.equal(draft.enabled, true);
  assert.equal(draft.config.merchantNo, '8221000');
  assert.equal(draft.secrets.privateKeyPem, '', '已配置密钥也不得回填任何字符到输入框');
  assert.equal(draft.secrets.gatewayCertPems, '');

  // 不改密钥仅改终端号时，secrets 必须为空对象，保留后端原密文
  draft.config.termNo = 'D90002';
  const payloadKeepSecret = buildChannelUpdatePayload(draft, fields);
  assert.equal(payloadKeepSecret.enabled, true);
  assert.equal(payloadKeepSecret.config.termNo, 'D90002');
  assert.deepEqual(payloadKeepSecret.secrets, {});

  // 主动输入新私钥且对网关证书勾选清空
  draft.secrets.privateKeyPem = '  NEW_PEM_CONTENT  ';
  draft.clearSecrets.gatewayCertPems = true;
  const payloadUpdateSecret = buildChannelUpdatePayload(draft, fields);
  assert.deepEqual(payloadUpdateSecret.secrets, {
    privateKeyPem: 'NEW_PEM_CONTENT',
    gatewayCertPems: '__CLEAR__',
  });

  // 直连通道后端 fields 为空时，自动回退内置字段定义
  const wechatFallbackFields = resolveChannelFields({ channelCode: 'WECHAT_DIRECT', fields: [] });
  assert.equal(wechatFallbackFields.some((f) => f.key === 'mchId' && !f.secret), true);
  assert.equal(wechatFallbackFields.some((f) => f.key === 'apiKey3' && f.secret), true);
});

test('通道资质徽标与网关探测结果格式化：拉卡拉标注持牌一清，探测展示连通状态与耗时', () => {
  const { channelBadgeMeta, formatProbeOutcome } = loadModules();

  const lakalaMeta = channelBadgeMeta({ channelCode: 'LAKALA', simulated: false });
  assert.match(lakalaMeta.qualification, /央行持牌|合规一清/);

  const mockMeta = channelBadgeMeta({ channelCode: 'MOCK', simulated: true });
  assert.equal(mockMeta.tagType, 'warning');

  const okProbe = formatProbeOutcome(
    { ready: true, code: 'BBS11105', message: '网关双向加签验签与连通性自检通过（BBS11105）', checkedAt: '2026-11-30T10:00:00Z' },
    186
  );
  assert.equal(okProbe.ok, true);
  assert.equal(okProbe.tagType, 'success');
  assert.equal(okProbe.elapsedText, '186 ms');
  assert.equal(okProbe.checkedAtText, '2026-11-30 18:00:00 (UTC+8)');

  const failProbe = formatProbeOutcome(
    { ready: false, code: 'CONFIG_INCOMPLETE', message: '缺少商户号(merchantNo)', checkedAt: null },
    12
  );
  assert.equal(failProbe.ok, false);
  assert.equal(failProbe.tagType, 'danger');
  assert.match(failProbe.summary, /缺少商户号/);
});

test('路由矩阵防呆：WECHAT_MP 硬锁定支付宝与云闪付，未启用或未就绪通道禁选，PC/WECHAT_MP 全关触发断流告警', () => {
  const {
    isForbiddenRouteCell,
    channelOptionState,
    buildRouteMatrixRows,
    detectZeroActiveRisk,
    toSaveRoutesPayload,
  } = loadModules();

  assert.equal(isForbiddenRouteCell('WECHAT_MP', 'ALIPAY'), true);
  assert.equal(isForbiddenRouteCell('WECHAT_MP', 'UNIONPAY'), true);
  assert.equal(isForbiddenRouteCell('WECHAT_MP', 'WECHAT'), false);
  assert.equal(isForbiddenRouteCell('PC', 'ALIPAY'), false);

  const channels = [
    {
      channelCode: 'WECHAT_DIRECT',
      displayName: '微信官方直连',
      enabled: true,
      ready: true,
      supportedMethods: ['WECHAT'],
      supportedTerminals: ['PC', 'H5', 'WECHAT_H5', 'WECHAT_MP'],
    },
    {
      channelCode: 'LAKALA',
      displayName: '拉卡拉聚合收单',
      enabled: true,
      ready: false,
      readinessMessage: '缺少商户私钥',
      supportedMethods: ['WECHAT', 'ALIPAY', 'UNIONPAY'],
      supportedTerminals: ['PC', 'H5', 'WECHAT_H5', 'WECHAT_MP'],
    },
    {
      channelCode: 'ALIPAY_DIRECT',
      displayName: '支付宝官方直连',
      enabled: false,
      ready: true,
      supportedMethods: ['ALIPAY'],
      supportedTerminals: ['PC', 'H5', 'WECHAT_H5'],
    },
  ];

  // 未就绪通道禁选并带原因
  const lakalaOpt = channelOptionState(channels[1], 'PC', 'WECHAT');
  assert.equal(lakalaOpt.compatible, true);
  assert.equal(lakalaOpt.selectable, false);
  assert.match(lakalaOpt.reason, /缺少商户私钥/);

  // 已停用通道禁选并带原因
  const alipayOpt = channelOptionState(channels[2], 'PC', 'ALIPAY');
  assert.equal(alipayOpt.compatible, true);
  assert.equal(alipayOpt.selectable, false);
  assert.match(alipayOpt.reason, /停用/);

  // 不支持该支付方式的通道直接不兼容
  const wxForAlipay = channelOptionState(channels[0], 'PC', 'ALIPAY');
  assert.equal(wxForAlipay.compatible, false);

  const rawRoutes = [
    { terminal: 'PC', paymentMethod: 'WECHAT', channelCode: 'WECHAT_DIRECT', enabled: true, sortOrder: 10 },
    { terminal: 'PC', paymentMethod: 'ALIPAY', channelCode: 'ALIPAY_DIRECT', enabled: false, sortOrder: 20 },
    { terminal: 'WECHAT_MP', paymentMethod: 'WECHAT', channelCode: 'WECHAT_DIRECT', enabled: true, sortOrder: 10 },
    { terminal: 'WECHAT_MP', paymentMethod: 'ALIPAY', channelCode: 'ALIPAY_DIRECT', enabled: true, sortOrder: 20, forbiddenOnTerminal: true },
  ];

  const rows = buildRouteMatrixRows(rawRoutes, channels);
  assert.equal(rows.length, 4, '应包含 WECHAT / ALIPAY / UNIONPAY / WALLET 四行');
  const alipayRow = rows.find((r) => r.paymentMethod === 'ALIPAY');
  assert.equal(alipayRow.cells.WECHAT_MP.forbidden, true);
  assert.equal(alipayRow.cells.WECHAT_MP.enabled, false, '禁止格即使脏数据为 true 也必须强制为 false');

  const payload = toSaveRoutesPayload(rows);
  const mpAlipayItem = payload.find((i) => i.terminal === 'WECHAT_MP' && i.paymentMethod === 'ALIPAY');
  assert.equal(mpAlipayItem.enabled, false);

  // 断流保护：把 PC 下唯一开启的微信支付关掉时，识别出 PC 网页端断流风险
  const afterDisabledPc = payload.map((item) =>
    item.terminal === 'PC' && item.paymentMethod === 'WECHAT' ? { ...item, enabled: false } : item
  );
  const risks = detectZeroActiveRisk(rawRoutes, afterDisabledPc);
  assert.deepEqual(risks, ['PC 网页端']);
});

test('支付尝试与原路退审计列表：兼容分页对象与数组返回，查询参数自动剔除空值', () => {
  const { normalizeAttemptPage, normalizeRefundAttemptPage, buildAttemptQueryParams } = loadModules();

  const fromPage = normalizeAttemptPage({
    records: [
      {
        attemptNo: 'ATP001',
        liOrderSn: 'O20261130001',
        sn: 'T20261130001',
        terminal: 'WECHAT_MP',
        paymentMethod: 'WECHAT',
        channelCode: 'LAKALA',
        merchantNo: '8221000',
        termNo: 'D90001',
        channelTradeNo: '20261130112233',
        channelLogNo: '66202611301234',
        accTradeNo: '4200002026',
        amountFen: 3900,
        status: 'SUCCEEDED',
        createdAt: '2026-11-30T08:30:00Z',
      },
    ],
    total: 25,
  });
  assert.equal(fromPage.total, 25);
  assert.equal(fromPage.records.length, 1);
  assert.equal(fromPage.records[0].orderSnText, 'O20261130001');
  assert.equal(fromPage.records[0].tradeSnText, 'T20261130001');
  assert.equal(fromPage.records[0].amountYuan, '39.00');
  assert.equal(fromPage.records[0].channelLogNo, '66202611301234');
  assert.equal(fromPage.records[0].createdAtText, '2026-11-30 16:30:00 (UTC+8)');

  const fromArray = normalizeAttemptPage([
    { attemptNo: 'ATP002', orderSn: 'O2', tradeSn: 'T2', status: 'CREATED', amountFen: 100 },
  ]);
  assert.equal(fromArray.total, 1);
  assert.equal(fromArray.records[0].orderSnText, 'O2');

  const refundPage = normalizeRefundAttemptPage({
    records: [
      {
        refundAttemptNo: 'RFA001',
        orderSn: 'O20261130001',
        afterSaleSn: 'AS001',
        originAttemptNo: 'ATP001',
        channelCode: 'LAKALA',
        merchantNo: '8221000',
        termNo: 'D90001',
        originLogNo: '66202611301234',
        channelRefundLogNo: '66202611309999',
        refundFen: 3900,
        status: 'SUCCEEDED',
        createdAt: '2026-11-30T09:00:00Z',
      },
    ],
    total: 1,
  });
  assert.equal(refundPage.total, 1);
  assert.equal(refundPage.records[0].refundYuan, '39.00');
  assert.equal(refundPage.records[0].originLogNo, '66202611301234');
  assert.equal(refundPage.records[0].channelRefundLogNo, '66202611309999');

  const empty = normalizeAttemptPage(null);
  assert.deepEqual(empty, { records: [], total: 0 });

  assert.deepEqual(
    buildAttemptQueryParams({ orderSn: ' O123 ', tradeSn: '', channelCode: 'LAKALA', status: '', current: 2, limit: 50 }),
    { orderSn: 'O123', channelCode: 'LAKALA', current: 2, limit: 50 }
  );
});

test('财务日对账通道选择：组装 channelCode 参数并正确翻译对账批次范围', () => {
  const { PAYMENT_RECON_CHANNELS, buildPaymentReconPayload, reconScopeText } = loadModules();

  assert.deepEqual(
    PAYMENT_RECON_CHANNELS.map((c) => c.value),
    ['LAKALA', 'WECHAT_DIRECT', 'ALIPAY_DIRECT']
  );

  assert.deepEqual(buildPaymentReconPayload('2026-11-29', 'order_sn,amount\nO1,10.00', 'LAKALA'), {
    day: '2026-11-29',
    channelCode: 'LAKALA',
    csv: 'order_sn,amount\nO1,10.00',
  });
  assert.deepEqual(buildPaymentReconPayload('2026-11-29', 'order_sn,trade_no,amount\nO1,T1,10.00', ''), {
    day: '2026-11-29',
    csv: 'order_sn,trade_no,amount\nO1,T1,10.00',
  });

  assert.equal(reconScopeText({ kind: 'PAYMENT_DAILY', scopeRef: 'LAKALA' }), '拉卡拉聚合收单');
  assert.equal(reconScopeText({ kind: 'PAYMENT_DAILY', scopeRef: 'WECHAT_DIRECT' }), '微信官方直连');
  assert.equal(reconScopeText({ kind: 'PAYMENT_DAILY', scopeRef: null }), '-');
  assert.equal(reconScopeText({ kind: 'SUPPLIER_DAILY', scopeRef: '2' }), '供应商 2');
  assert.equal(reconScopeText({ kind: 'CHANNEL_DAILY', scopeRef: 'JD' }), '渠道 JD');
});

test('源码品牌与文案门禁：不写硬编码色值、不用 ·、不用 emoji、按钮不加直角引号', () => {
  for (const rel of [
    'views/liroam/payment/PaymentRouting.vue',
    'views/liroam/payment/payment-routing.js',
    'views/liroam/ops/Reconciliation.vue',
  ]) {
    const source = readSrc(rel);
    assert.doesNotMatch(source, /#[0-9a-fA-F]{3,8}\b/, `${rel} 写了硬编码色值`);
    assert.doesNotMatch(source, /\brgba?\(|\bhsla?\(/, `${rel} 写了 rgb/hsl 色值`);
    assert.doesNotMatch(source, /·/, `${rel} 含中点分隔符`);
    assert.doesNotMatch(source, /\p{Extended_Pictographic}/u, `${rel} 含 emoji`);
    assert.doesNotMatch(source, /<el-button[^>]*>[^<]*[「」][^<]*<\/el-button>/, `${rel} 按钮含直角引号`);
  }
});
