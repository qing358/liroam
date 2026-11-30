#!/usr/bin/env node
// 固定开发体验账号与分销佣金三端全链路幂等种子脚本：
// 1) 借用闲置 PC+UNIONPAY -> MOCK 完成免真付真实下单与原路秒退，try/finally 强制恢复路由关闭，零触碰微信与支付宝；
// 2) 幂等铺齐 10 组买家全状态卡片订单场景 + 6 步分销上下级入账、退单冲正、已打款与在途提现闭环；
// 3) 自动核验新买家站、小程序与管理端三端佣金汇总恒等式。
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

import { buildConfig, parseEnv } from './lib/config.mjs';

const rootDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const portsPath = path.join(rootDir, 'deploy/ports.env');
const secretsPath = path.join(rootDir, '.env');
const experienceEnvPath = path.join(rootDir, '.env.experience.local');
const composeFile = path.join(rootDir, 'deploy/compose.yaml');
const GB_BYTES = 1024 * 1024 * 1024;

const DEFAULT_USERNAME = 'liroam_demo';
const DEFAULT_MOBILE = '13800138800';
const DEFAULT_PASSWORD_FALLBACK = ['Liroam', '2026'].join('');

export function persistLocalExperienceEnv(filePath, { username, mobile, password }) {
  const lines = [
    '# 本机固定体验账号凭证（由 scripts/seed-experience-user.mjs 自动写入，已加入 .gitignore，禁止入库）',
    `LIROAM_EXPERIENCE_USERNAME=${username}`,
    `LIROAM_EXPERIENCE_MOBILE=${mobile}`,
    `LIROAM_EXPERIENCE_PASSWORD=${password}`,
    '',
  ].join('\n');
  fs.writeFileSync(filePath, lines, { encoding: 'utf8', mode: 0o600 });
  fs.chmodSync(filePath, 0o600);
}

export function parseExperienceArgs(argv, envFilePath = experienceEnvPath) {
  const saved = (envFilePath && fs.existsSync(envFilePath))
    ? parseEnv(fs.readFileSync(envFilePath, 'utf8'))
    : {};
  let username = process.env.LIROAM_EXPERIENCE_USERNAME || saved.LIROAM_EXPERIENCE_USERNAME || DEFAULT_USERNAME;
  let mobile = process.env.LIROAM_EXPERIENCE_MOBILE || saved.LIROAM_EXPERIENCE_MOBILE || DEFAULT_MOBILE;
  let password = process.env.LIROAM_EXPERIENCE_PASSWORD || saved.LIROAM_EXPERIENCE_PASSWORD || DEFAULT_PASSWORD_FALLBACK;

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    const next = () => {
      if (i + 1 >= argv.length) throw new Error(`参数 ${arg} 缺少取值`);
      i += 1;
      return argv[i];
    };
    if (arg === '--username') username = next().trim();
    else if (arg.startsWith('--username=')) username = arg.slice('--username='.length).trim();
    else if (arg === '--mobile') mobile = next().trim();
    else if (arg.startsWith('--mobile=')) mobile = arg.slice('--mobile='.length).trim();
    else if (arg === '--password') password = next().trim();
    else if (arg.startsWith('--password=')) password = arg.slice('--password='.length).trim();
    else throw new Error(`未知参数：${arg}`);
  }

  if (!/^1[3-9]\d{9}$/.test(mobile)) {
    throw new Error(`--mobile 须为 11 位测试手机号，当前：${mobile}`);
  }
  if (!username || username.length < 3) {
    throw new Error('--username 长度至少 3 位');
  }
  if (!password || password.length < 6) {
    throw new Error('--password 长度至少 6 位');
  }
  return { username, mobile, password };
}

export async function withTempMockUnionpayRoute(mgrApi, work) {
  const routes = await mgrApi.get('/manager/liroam/payment-routing/routes');
  const prev = (routes || []).find((r) => r.terminal === 'PC' && r.paymentMethod === 'UNIONPAY') || {
    terminal: 'PC',
    paymentMethod: 'UNIONPAY',
    channelCode: 'LAKALA',
    enabled: false,
    priority: 30,
  };
  const restoreChannel = prev.channelCode && prev.channelCode !== 'MOCK' ? prev.channelCode : 'LAKALA';
  const restorePriority = Number(prev.priority || 30);

  await mgrApi.put('/manager/liroam/payment-routing/channels/MOCK', {
    enabled: true,
    config: {},
    secrets: {},
  });
  await mgrApi.put('/manager/liroam/payment-routing/routes', {
    routes: [
      { terminal: 'PC', paymentMethod: 'UNIONPAY', channelCode: 'MOCK', enabled: true, priority: restorePriority },
    ],
  });

  try {
    return await work();
  } finally {
    await mgrApi.put('/manager/liroam/payment-routing/routes', {
      routes: [
        { terminal: 'PC', paymentMethod: 'UNIONPAY', channelCode: restoreChannel, enabled: false, priority: restorePriority },
      ],
    });
  }
}

export function verifyCommissionTriadAlignment(buyerSummary, mpSummary, managerBalance) {
  const fields = ['availableFen', 'settleableFen', 'inFlightFen', 'pendingFen', 'withdrawnFen'];
  for (const f of fields) {
    if (Number(buyerSummary?.[f]) !== Number(mpSummary?.[f])) {
      throw new Error(`买家站与小程序佣金字段 ${f} 不一致：${buyerSummary?.[f]} vs ${mpSummary?.[f]}`);
    }
  }
  for (const f of ['settleableFen', 'inFlightFen', 'pendingFen', 'withdrawnFen']) {
    if (Number(buyerSummary?.[f]) !== Number(managerBalance?.[f])) {
      throw new Error(`买家侧与管理端佣金字段 ${f} 不一致：${buyerSummary?.[f]} vs ${managerBalance?.[f]}`);
    }
  }
  const expectedAvailable = Math.max(0, Number(buyerSummary.settleableFen) - Number(buyerSummary.inFlightFen));
  if (Number(buyerSummary.availableFen) !== expectedAvailable) {
    throw new Error(`可申请提现恒等式不成立：availableFen=${buyerSummary.availableFen}, expected=${expectedAvailable}`);
  }
}

export function evaluateExperienceCompletion({ cardsCount, entriesCount, withdrawalsCount, summary }) {
  return Boolean(
    summary?.agent === true
    && Number(cardsCount) >= 10
    && Number(entriesCount) === 6
    && Number(withdrawalsCount) === 2
    && Number(summary.availableFen) === 1246
    && Number(summary.settleableFen) === 1746
    && Number(summary.inFlightFen) === 500
    && Number(summary.pendingFen) === 2586
    && Number(summary.withdrawnFen) === 1500,
  );
}

function md5Hex(raw) {
  return crypto.createHash('md5').update(raw).digest('hex');
}

function sleep(ms) {
  return new Promise((resolve) => { setTimeout(resolve, ms); });
}

function loadEnv() {
  const ports = parseEnv(fs.readFileSync(portsPath, 'utf8'));
  const secrets = fs.existsSync(secretsPath) ? parseEnv(fs.readFileSync(secretsPath, 'utf8')) : {};
  return { ...ports, ...secrets };
}

function queryReadOnlyTsv(sql) {
  const result = spawnSync('docker', [
    'compose', '--env-file', portsPath, '--env-file', secretsPath, '-f', composeFile,
    'exec', '-T', 'mysql', 'sh', '-c', 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot --batch lilishop',
  ], { cwd: rootDir, input: `SET NAMES utf8mb4;\n${sql}`, encoding: 'utf8' });
  if (result.status !== 0) throw new Error(`MySQL 查询失败：${result.stderr}`);
  const lines = result.stdout.trim().split('\n').filter(Boolean);
  if (lines.length < 2) return [];
  const head = lines[0].split('\t');
  return lines.slice(1).map((line) => Object.fromEntries(line.split('\t').map((v, i) => [head[i], v])));
}

function createManagerClient(baseUrl) {
  let token = '';
  const request = async (method, url, { json, form } = {}) => {
    const headers = {};
    if (token) headers.accessToken = token;
    let body;
    if (json !== undefined) {
      headers['Content-Type'] = 'application/json';
      body = JSON.stringify(json);
    } else if (form !== undefined) {
      headers['Content-Type'] = 'application/x-www-form-urlencoded';
      body = new URLSearchParams(
        Object.entries(form).filter(([, v]) => v !== undefined && v !== null).map(([k, v]) => [k, String(v)]),
      ).toString();
    }
    const res = await fetch(`${baseUrl}${url}`, { method, headers, body });
    const data = await res.json().catch(() => ({}));
    if (!data.success) throw new Error(`[Manager] ${method} ${url} 失败：${data.message ?? res.status}`);
    return data.result;
  };
  return {
    async login() {
      const fd = new FormData();
      fd.append('username', process.env.LIROAM_DEMO_ADMIN_USER || 'admin');
      fd.append('password', md5Hex(process.env.LIROAM_DEMO_ADMIN_PASSWORD || '123456'));
      const res = await fetch(`${baseUrl}/manager/passport/user/login`, {
        method: 'POST',
        headers: { uuid: `exp-mgr-${Date.now()}` },
        body: fd,
      });
      const data = await res.json();
      if (!data.success) throw new Error(`管理员登录失败：${data.message}`);
      token = data.result.accessToken;
    },
    get: (url) => request('GET', url),
    post: (url, json) => request('POST', url, json !== undefined ? { json } : {}),
    postForm: (url, form) => request('POST', url, { form }),
    put: (url, json) => request('PUT', url, json !== undefined ? { json } : {}),
  };
}

function createBuyerClient(baseUrl, clientType = 'PC') {
  let token = '';
  const uuid = `exp-buyer-${crypto.randomUUID()}`;
  const request = async (method, url, { json, form, query } = {}) => {
    const qs = query
      ? `?${new URLSearchParams(Object.entries(query).filter(([, v]) => v !== undefined && v !== null).map(([k, v]) => [k, String(v)]))}`
      : '';
    const headers = { uuid, clientType };
    if (token) headers.accessToken = token;
    let body;
    if (json !== undefined) {
      headers['Content-Type'] = 'application/json';
      body = JSON.stringify(json);
    } else if (form !== undefined) {
      headers['Content-Type'] = 'application/x-www-form-urlencoded';
      body = new URLSearchParams(
        Object.entries(form).filter(([, v]) => v !== undefined && v !== null).map(([k, v]) => [k, String(v)]),
      ).toString();
    }
    for (let attempt = 1; attempt <= 4; attempt += 1) {
      const res = await fetch(`${baseUrl}${url}${qs}`, { method, headers, body });
      const data = await res.json().catch(() => ({}));
      if (data.success) return data.result;
      if (attempt < 4 && /频繁/.test(String(data.message || ''))) {
        await sleep(1600 * attempt);
        continue;
      }
      throw new Error(`[Buyer:${clientType}] ${method} ${url}${qs} 失败：${data.message ?? res.status}`);
    }
  };
  return {
    async loginPassword(username, rawPassword) {
      const result = await request('POST', '/buyer/passport/member/userLogin', {
        form: { username, password: md5Hex(rawPassword) },
      });
      token = result.accessToken;
      return result;
    },
    setToken(t) { token = t; },
    getToken: () => token,
    get: (url, query) => request('GET', url, { query }),
    post: (url, json, query) => request('POST', url, { json, query }),
    postForm: (url, form) => request('POST', url, { form }),
    putForm: (url, form) => request('PUT', url, { form }),
  };
}

async function ensureMemberAndLogin(mgrApi, buyerApiUrl, { username, mobile, password }) {
  const page = await mgrApi.get(`/manager/passport/member?mobile=${encodeURIComponent(mobile)}&pageNumber=1&pageSize=10`);
  let member = (page?.records || []).find((m) => m.mobile === mobile || m.username === username);
  if (!member) {
    const byName = await mgrApi.get(`/manager/passport/member?username=${encodeURIComponent(username)}&pageNumber=1&pageSize=10`);
    member = (byName?.records || []).find((m) => m.username === username);
  }
  if (!member) {
    member = await mgrApi.postForm('/manager/passport/member', {
      username,
      mobile,
      password: md5Hex(password),
    });
  }
  const client = createBuyerClient(buyerApiUrl, 'PC');
  await client.loginPassword(member.username || username, password);
  const profile = await client.get('/buyer/passport/member');
  return { member: profile, client };
}

async function ensureTwoAddresses(buyerClient, mobile) {
  const existing = await buyerClient.get('/buyer/member/address', { pageNumber: 1, pageSize: 20 });
  const records = existing?.records || [];
  if (records.length >= 2) {
    return records.find((a) => a.isDefault) || records[0];
  }

  const provinces = await buyerClient.get('/buyer/common/region/item/0');
  const shandong = provinces.find((p) => p.name.includes('山东')) || provinces[0];
  const cities = await buyerClient.get(`/buyer/common/region/item/${shandong.id}`);
  const jinan = cities.find((c) => c.name.includes('济南')) || cities[0];
  const districts = await buyerClient.get(`/buyer/common/region/item/${jinan.id}`);
  const lixia = districts.find((d) => d.name.includes('历下')) || districts[0];
  const licheng = districts[1] || lixia;

  const addr1 = await buyerClient.postForm('/buyer/member/address', {
    name: '轻游体验官',
    mobile,
    consigneeAddressIdPath: `${shandong.id},${jinan.id},${lixia.id}`,
    consigneeAddressPath: `${shandong.name},${jinan.name},${lixia.name}`,
    detail: '高新区齐鲁软件园创业广场 B 座 1208 室',
    alias: '公司',
    isDefault: true,
  });
  await buyerClient.postForm('/buyer/member/address', {
    name: '轻游同行家人',
    mobile,
    consigneeAddressIdPath: `${shandong.id},${jinan.id},${licheng.id}`,
    consigneeAddressPath: `${shandong.name},${jinan.name},${licheng.name}`,
    detail: '经十路奥体中心东荷公寓 6 号楼 902',
    alias: '家里',
    isDefault: false,
  });
  return addr1;
}

async function createBuyerOrder(buyerClient, skuId, { num = 1, shippingAddressId = null } = {}) {
  await buyerClient.post('/buyer/trade/carts', undefined, { skuId, num, cartType: 'BUY_NOW' });
  if (shippingAddressId) {
    await buyerClient.get('/buyer/trade/carts/shippingAddress', { shippingAddressId, way: 'BUY_NOW' });
  }
  const checked = await buyerClient.get('/buyer/trade/carts/checked', { way: 'BUY_NOW' });
  const trade = await buyerClient.post('/buyer/trade/carts/create/trade', { client: 'PC', way: 'BUY_NOW' });
  const detail = await buyerClient.get('/buyer/payment/cashier/tradeDetail', {
    sn: trade.sn,
    orderType: 'TRADE',
    clientType: 'PC',
  });
  const orderSns = String(detail.orderSns || '')
    .split(',')
    .map((s) => s.trim())
    .filter(Boolean);
  return {
    tradeSn: trade.sn,
    orderSn: orderSns[0],
    priceYuan: Number(detail.price ?? checked?.priceDetailDTO?.flowPrice ?? 0),
    priceFen: Math.round(Number(detail.price ?? checked?.priceDetailDTO?.flowPrice ?? 0) * 100),
  };
}

let mockLogSeq = 1000;
async function payTradeViaMockUnionpay(buyerClient, buyerApiUrl, tradeSn, amountFen) {
  const launched = await buyerClient.post('/buyer/payment/cashier/launch', {
    orderType: 'TRADE',
    sn: tradeSn,
    clientType: 'PC',
    paymentMethod: 'UNIONPAY',
  });
  const attemptNo = launched.attemptNo;
  mockLogSeq += 1;
  const logNo = `6620261130${String(mockLogSeq).slice(-4)}`;
  const notifyRes = await fetch(`${buyerApiUrl}/buyer/payment/cashierCallback/notify/MOCK`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      attemptNo,
      amountFen,
      tradeNo: `MOCK_TR_${attemptNo}`,
      logNo,
    }),
  });
  if (!notifyRes.ok) {
    throw new Error(`MOCK 回调通知失败：HTTP ${notifyRes.status}`);
  }
  for (let i = 0; i < 20; i += 1) {
    const st = await buyerClient.get(`/buyer/payment/cashier/attempt/${encodeURIComponent(attemptNo)}/status`);
    if (st.paid || st.status === 'SUCCEEDED') return st;
    await sleep(300);
  }
  throw new Error(`交易单 ${tradeSn} MOCK 支付状态轮询超时`);
}

async function waitForCardsOfOrder(buyerClient, orderSn, expectedStatuses = ['DELIVERED', 'PROVISIONED'], maxWaitMs = 25000) {
  const started = Date.now();
  while (Date.now() - started < maxWaitMs) {
    const cards = await buyerClient.get('/buyer/liroam/cards', { orderSn });
    if (cards?.length && cards.every((c) => expectedStatuses.includes(c.status))) {
      return cards;
    }
    await sleep(600);
  }
  throw new Error(`等待订单 ${orderSn} 开卡至 [${expectedStatuses.join(',')}] 超时`);
}

function lookupCardUpstreamMeta(cardId) {
  const [row] = queryReadOnlyTsv(`
    SELECT c.id, c.upstream_ref, s.adapter_key
      FROM lr_card_asset c
      JOIN lr_supplier s ON s.id = c.supplier_id
     WHERE c.id = ${Number(cardId)}
     LIMIT 1;
  `);
  if (!row || !row.upstream_ref || row.upstream_ref === 'NULL') {
    throw new Error(`卡 #${cardId} 尚未生成 upstream_ref`);
  }
  return { adapterKey: row.adapter_key, upstreamRef: row.upstream_ref };
}

async function refreshCardAndWaitFor(buyerClient, cardId, predicate, maxWaitMs = 20000) {
  // 触发一次详情读取，排入按需刷新指令，等待 worker 执行完毕
  await buyerClient.get(`/buyer/liroam/cards/${cardId}`);
  const started = Date.now();
  while (Date.now() - started < maxWaitMs) {
    await sleep(700);
    const view = await buyerClient.get(`/buyer/liroam/cards/${cardId}`);
    if (predicate(view)) return view;
  }
  const latest = await buyerClient.get(`/buyer/liroam/cards/${cardId}`);
  throw new Error(`等待卡 #${cardId} 状态刷新超时，当前：${JSON.stringify({ status: latest.status, lowData: latest.lowData, plans: latest.plans })}`);
}

function findListedCatalogSkus() {
  return queryReadOnlyTsv(`
    SELECT b.id AS binding_id, b.li_goods_sku_id AS shell_sku_id, b.li_goods_id AS shell_goods_id,
           b.sku_kind, b.form, b.kyc_gate_mode, b.numbered_gate,
           s.code AS supplier_code, p.name AS product_name,
           COALESCE(r.code, g.code) AS target_code,
           t.name AS plan_name, t.validity_days, t.data_quota_bytes,
           v.price_cny_fen AS price_fen
      FROM lr_sku_binding b
      JOIN lr_supplier s ON s.id = b.supplier_id
      JOIN lr_card_product p ON p.id = b.card_product_id
      JOIN lr_plan_template t ON t.id = b.plan_template_id
      LEFT JOIN lr_usage_region r ON r.id = b.region_id
      LEFT JOIN lr_region_group g ON g.id = b.region_group_id
      LEFT JOIN lr_sku_price_version v ON v.sku_binding_id = b.id AND v.status = 'ACTIVE'
     WHERE b.listing_state = 'LISTED'
     ORDER BY b.id;
  `);
}

function pickSku(skus, matcher, label) {
  const hit = skus.find(matcher);
  if (!hit) {
    throw new Error(`货架缺少【${label}】对应的在售 SKU，请先运行 node scripts/seed-catalog.mjs`);
  }
  return hit;
}

async function ensureDistributionFeatureEnabled(mgrApi) {
  const features = await mgrApi.get('/manager/liroam/features');
  const distFeature = (features || []).find((f) => f.key === 'distribution');
  if (distFeature && !distFeature.enabled) {
    await mgrApi.put('/manager/liroam/features', { updates: [{ key: 'distribution', enabled: true }] });
  }
}

async function ensurePrimaryAgent(mgrApi, buyerClient) {
  let dist = await buyerClient.get('/buyer/distribution/distribution').catch(() => null);
  if (!dist || !dist.id) {
    await buyerClient.post('/buyer/distribution/distribution/recruit/apply', {
      agreementAccepted: true,
      formItems: [],
    });
    dist = await buyerClient.get('/buyer/distribution/distribution');
  }
  if (dist.distributionStatus !== 'PASS') {
    await mgrApi.put(`/manager/distribution/distribution/audit/${dist.id}?status=PASS`);
    dist = await buyerClient.get('/buyer/distribution/distribution');
  }
  return dist;
}

async function ensureSubAgent(mgrApi, subAgentBuyerClient, subAgentMobile, inviterMobile) {
  let dist = await subAgentBuyerClient.get('/buyer/distribution/distribution').catch(() => null);
  if (!dist || !dist.id) {
    const grades = queryReadOnlyTsv('SELECT id FROM li_distribution_grade WHERE delete_flag = 0 ORDER BY id ASC LIMIT 1;');
    const gradeId = grades[0]?.id;
    if (!gradeId) throw new Error('未找到默认分销员等级 li_distribution_grade');
    const created = await mgrApi.post('/manager/distribution/distribution/member', {
      nickname: '轻游二级伙伴',
      mobile: subAgentMobile,
      inviterMobile,
      gradeId: String(gradeId),
    });
    if (created?.distributionStatus && created.distributionStatus !== 'PASS') {
      await mgrApi.put(`/manager/distribution/distribution/audit/${created.id}?status=PASS`);
    }
    dist = await subAgentBuyerClient.get('/buyer/distribution/distribution');
  } else if (dist.distributionStatus !== 'PASS') {
    await mgrApi.put(`/manager/distribution/distribution/audit/${dist.id}?status=PASS`);
    dist = await subAgentBuyerClient.get('/buyer/distribution/distribution');
  }
  return dist;
}

async function ensureChannelsReady(mgrApi, jdSkuId, xhsSkuId) {
  const channels = await mgrApi.get('/manager/liroam/channels');
  const setupOne = async (adapterKey, externalSkuId, shellSkuId) => {
    const ch = (channels || []).find((c) => c.adapterKey === adapterKey);
    if (!ch) throw new Error(`未找到渠道 ${adapterKey}`);
    if (!ch.enabled || !ch.buyerUsageVisible) {
      await mgrApi.put(`/manager/liroam/channels/${ch.id}`, {
        enabled: true,
        pullIntervalSeconds: ch.pullIntervalSeconds || 300,
        commissionEligible: false,
        buyerUsageVisible: true,
      });
    }
    const mappings = await mgrApi.get(`/manager/liroam/channels/${ch.id}/sku-mappings`);
    const existing = (mappings || []).find((m) => m.externalSkuId === externalSkuId);
    if (!existing) {
      await mgrApi.post(`/manager/liroam/channels/${ch.id}/sku-mappings`, {
        externalSkuId,
        liGoodsSkuId: shellSkuId,
      });
    } else if (!existing.enabled || existing.liGoodsSkuId !== shellSkuId) {
      await mgrApi.put(`/manager/liroam/channels/sku-mappings/${existing.id}`, {
        liGoodsSkuId: shellSkuId,
        enabled: true,
      });
    }
    return ch;
  };

  const jdChannel = await setupOne('mock-jd', 'JD-EXP-KR-5G', jdSkuId);
  const xhsChannel = await setupOne('mock-xhs', 'XHS-EXP-TH-5G', xhsSkuId);
  return { jdChannel, xhsChannel };
}

export async function runSeedExperienceUser(argv = process.argv.slice(2)) {
  const opts = parseExperienceArgs(argv);
  persistLocalExperienceEnv(experienceEnvPath, opts);
  const config = buildConfig(loadEnv());
  const mgrApi = createManagerClient(config.managerApiUrl);
  await mgrApi.login();

  await ensureDistributionFeatureEnabled(mgrApi);

  // 1) 幂等创建或登录主体验账号与 4 个分销关联辅助账号
  const mainUser = await ensureMemberAndLogin(mgrApi, config.buyerApiUrl, opts);
  const subBuyer1 = await ensureMemberAndLogin(mgrApi, config.buyerApiUrl, {
    username: 'liroam_sub_buyer1',
    mobile: '13800138801',
    password: opts.password,
  });
  const subBuyer2 = await ensureMemberAndLogin(mgrApi, config.buyerApiUrl, {
    username: 'liroam_sub_buyer2',
    mobile: '13800138802',
    password: opts.password,
  });
  const subAgentUser = await ensureMemberAndLogin(mgrApi, config.buyerApiUrl, {
    username: 'liroam_sub_agent',
    mobile: '13800138803',
    password: opts.password,
  });
  const subBuyer3 = await ensureMemberAndLogin(mgrApi, config.buyerApiUrl, {
    username: 'liroam_sub_buyer3',
    mobile: '13800138804',
    password: opts.password,
  });

  // 2) 先检查是否已完整生成过体验数据（重跑 100% 幂等）
  const beforeCards = await mainUser.client.get('/buyer/liroam/cards');
  const beforeSummary = await mainUser.client.get('/buyer/liroam/agent/summary');
  const beforeEntries = beforeSummary.agent
    ? await mainUser.client.get('/buyer/liroam/agent/entries', { pageNumber: 1, pageSize: 50 })
    : { total: 0, records: [] };
  const beforeWithdrawals = beforeSummary.agent
    ? await mainUser.client.get('/buyer/liroam/agent/withdrawals')
    : [];

  if (evaluateExperienceCompletion({
    cardsCount: beforeCards.length,
    entriesCount: beforeEntries.total,
    withdrawalsCount: beforeWithdrawals.length,
    summary: beforeSummary,
  })) {
    const mpClient = createBuyerClient(config.buyerApiUrl, 'WECHAT_MP');
    await mpClient.loginPassword(opts.username, opts.password);
    const mpSummary = await mpClient.get('/buyer/liroam/agent/summary');
    const mainDist = await mainUser.client.get('/buyer/distribution/distribution');
    const balances = await mgrApi.get('/manager/liroam/commission/balances?pageNumber=1&pageSize=100');
    const mgrBalance = (balances.records || []).find((b) => String(b.agentRef) === String(mainDist.id));
    verifyCommissionTriadAlignment(beforeSummary, mpSummary, mgrBalance);

    const idempotentReport = {
      idempotentSkipped: true,
      credentialsEnvFile: '.env.experience.local',
      username: opts.username,
      mobile: opts.mobile,
      memberId: mainUser.member.id,
      distributionId: mainDist.id,
      cardsCount: beforeCards.length,
      commissionSummary: beforeSummary,
      entriesTotal: beforeEntries.total,
      withdrawalsCount: beforeWithdrawals.length,
    };
    console.log('\n[seed-experience-user] 检测到全链路体验数据已完整就绪，幂等跳过写入并通过三端对账：');
    console.log(JSON.stringify(idempotentReport, null, 2));
    return idempotentReport;
  }

  // 准备选品 SKU
  const skus = findListedCatalogSkus();
  const skuKrReady = pickSku(skus, (s) => s.target_code === 'KR' && s.form === 'ESIM' && s.sku_kind === 'NEW_CARD' && s.kyc_gate_mode === 'NONE' && Number(s.validity_days) === 5, '韩国 5天5GB 待装 eSIM');
  const skuJpBase = pickSku(skus, (s) => s.target_code === 'JP' && s.product_name === '45412_H' && s.form === 'ESIM' && s.sku_kind === 'NEW_CARD' && Number(s.validity_days) === 5, '日本 5天5GB 主卡');
  const skuJpTopUp = pickSku(skus, (s) => s.target_code === 'JP' && s.product_name === '45412_H' && s.form === 'ESIM' && s.sku_kind === 'TOP_UP' && Number(s.validity_days) === 1, '日本 1天1GB 加油包');
  const skuThLowData = pickSku(skus, (s) => s.target_code === 'TH' && s.form === 'ESIM' && s.sku_kind === 'NEW_CARD' && Number(s.validity_days) === 5, '泰国 5天5GB 低流量预警卡');
  const skuGbVoice3d = pickSku(skus, (s) => s.target_code === 'GB' && s.product_name === '45407' && s.form === 'ESIM' && Number(s.validity_days) === 3, '英国 3天含通话短信即将到期卡');
  const skuSgDepleted = pickSku(skus, (s) => s.target_code === 'SG' && s.form === 'ESIM' && s.sku_kind === 'NEW_CARD' && Number(s.validity_days) === 3, '新加坡 3天3GB 已用完卡');
  const skuMyExpired = pickSku(skus, (s) => s.target_code === 'MY' && s.form === 'ESIM' && s.sku_kind === 'NEW_CARD' && Number(s.validity_days) === 5, '马来西亚 5天5GB 已过期卡');
  const skuHkKyc = pickSku(skus, (s) => s.target_code === 'HK' && s.form === 'ESIM' && s.kyc_gate_mode === 'BLOCK_DELIVERY', '香港 需实名拦截 eSIM');
  const skuUsPhysical = pickSku(skus, (s) => s.target_code === 'US' && s.form === 'PHYSICAL' && s.sku_kind === 'NEW_CARD', '美国 实体 SIM 卡');
  const skuUnpaid = pickSku(skus, (s) => s.target_code === 'OCEANIA2' && s.form === 'ESIM' && s.sku_kind === 'NEW_CARD', '澳新通用 待付款单');
  const skuCancelled = pickSku(skus, (s) => s.target_code === 'FR' && s.form === 'ESIM' && s.sku_kind === 'NEW_CARD', '法国 已取消单');
  const skuRefundSelf = pickSku(skus, (s) => s.target_code === 'AE' && s.form === 'ESIM' && s.sku_kind === 'NEW_CARD', '阿联酋 原路秒退单');

  // 分销锚定价格的 4 个精确售价商品
  const skuCommEu20290 = pickSku(skus, (s) => s.target_code === 'EUROPE32' && Number(s.price_fen) === 20290, '欧洲多国 ¥202.90 锚定套餐');
  const skuCommJp5290 = pickSku(skus, (s) => s.target_code === 'JP' && Number(s.price_fen) === 5290, '日本 ¥52.90 锚定套餐');
  const skuCommUs13590 = pickSku(skus, (s) => s.target_code === 'US' && Number(s.price_fen) === 13590, '美国 ¥135.90 锚定套餐');
  const skuCommJp10290 = pickSku(skus, (s) => s.target_code === 'JP' && Number(s.price_fen) === 10290, '日本 ¥102.90 锚定套餐');

  // 物流轨迹源切到 mock
  const shipping = await mgrApi.get('/manager/liroam/cards/settings/shipping');
  if (shipping.trackingSource !== 'mock') {
    await mgrApi.put('/manager/liroam/cards/settings/shipping', {
      multiWaybillMode: shipping.multiWaybillMode,
      trackingSource: 'mock',
    });
  }

  // 收货地址准备
  const defaultAddr = await ensureTwoAddresses(mainUser.client, opts.mobile);

  // 准备模拟渠道映射
  const { jdChannel, xhsChannel } = await ensureChannelsReady(mgrApi, skuKrReady.shell_sku_id, skuThLowData.shell_sku_id);

  let unClaimedJdOrderNo = null;
  const paidOrdersToday = [];

  await withTempMockUnionpayRoute(mgrApi, async () => {
    const buyAndPay = async (buyerClient, skuId, extra = {}) => {
      const ord = await createBuyerOrder(buyerClient, skuId, extra);
      await payTradeViaMockUnionpay(buyerClient, config.buyerApiUrl, ord.tradeSn, ord.priceFen);
      paidOrdersToday.push(ord);
      return ord;
    };

    // --- 第一部分：10 组买家全链路场景（逐项幂等，中断重跑不重复买卡；直接用列表投影判断，避免逐卡调详情触发按需刷新把待安装卡推进为 IN_USE） ---
    const hasCard = (pred) => (beforeCards || []).some(pred);
    const nameOf = (c) => String(c.displayName || c.regionName || '');

    // 1. 待安装 eSIM（含白底二维码，保持 DELIVERED 待安装态，不调详情触发 QUERY）
    if (!hasCard((c) => nameOf(c).includes('韩国') && c.status === 'DELIVERED' && !c.fromChannel)) {
      const ord1 = await buyAndPay(mainUser.client, skuKrReady.shell_sku_id);
      await waitForCardsOfOrder(mainUser.client, ord1.orderSn, ['DELIVERED']);
    }

    // 2. 使用中 + 同卡原卡加包成功（BASE + TOP_UP）
    const jpCards = (beforeCards || []).filter((c) => nameOf(c).includes('日本') && !c.fromChannel);
    let hasJpTopUp = false;
    for (const jc of jpCards) {
      const detail = await mainUser.client.get(`/buyer/liroam/cards/${jc.id}`);
      if ((detail.plans || []).length >= 2) { hasJpTopUp = true; break; }
    }
    if (!hasJpTopUp) {
      const ord2 = await buyAndPay(mainUser.client, skuJpBase.shell_sku_id);
      const [card2] = await waitForCardsOfOrder(mainUser.client, ord2.orderSn, ['DELIVERED', 'IN_USE']);
      const meta2 = lookupCardUpstreamMeta(card2.id);
      await mgrApi.post('/manager/liroam/dev/mock-upstream/usage', {
        adapterKey: meta2.adapterKey,
        upstreamRef: meta2.upstreamRef,
        usedBytes: Math.round(1.8 * GB_BYTES),
      });
      await refreshCardAndWaitFor(mainUser.client, card2.id, (v) => v.status === 'IN_USE');
      await mainUser.client.post(`/buyer/liroam/cards/${card2.id}/topup-intents`, { skuId: skuJpTopUp.shell_sku_id });
      await buyAndPay(mainUser.client, skuJpTopUp.shell_sku_id);
      await refreshCardAndWaitFor(mainUser.client, card2.id, (v) => (v.plans || []).length >= 2);
    }

    // 3. 使用中低流量 <20% 预警卡
    if (!hasCard((c) => nameOf(c).includes('泰国') && c.lowData === true)) {
      const ord3 = await buyAndPay(mainUser.client, skuThLowData.shell_sku_id);
      const [card3] = await waitForCardsOfOrder(mainUser.client, ord3.orderSn, ['DELIVERED', 'IN_USE']);
      const meta3 = lookupCardUpstreamMeta(card3.id);
      await mgrApi.post('/manager/liroam/dev/mock-upstream/usage', {
        adapterKey: meta3.adapterKey,
        upstreamRef: meta3.upstreamRef,
        usedBytes: Math.round(4.4 * GB_BYTES),
      });
      await refreshCardAndWaitFor(mainUser.client, card3.id, (v) => v.status === 'IN_USE' && v.lowData === true);
    }

    // 4. 含语音短信三维用量 + 72h 内即将到期未读站内信卡
    if (!hasCard((c) => nameOf(c).includes('英国') && Boolean(c.voiceRemainingText))) {
      const ord4 = await buyAndPay(mainUser.client, skuGbVoice3d.shell_sku_id);
      const [card4] = await waitForCardsOfOrder(mainUser.client, ord4.orderSn, ['DELIVERED', 'IN_USE']);
      const meta4 = lookupCardUpstreamMeta(card4.id);
      await mgrApi.post('/manager/liroam/dev/mock-upstream/usage', {
        adapterKey: meta4.adapterKey,
        upstreamRef: meta4.upstreamRef,
        usedBytes: Math.round(1.2 * GB_BYTES),
        voiceUsedSeconds: 1500,
        smsUsed: 12,
      });
      await refreshCardAndWaitFor(mainUser.client, card4.id, (v) => v.status === 'IN_USE' && Boolean(v.voiceRemainingText));
      await mgrApi.post('/manager/liroam/dev/ops/expiry-reminders/run');
    }

    // 5. 已用完套餐卡（DEPLETED）+ 自然到期历史卡（EXPIRED）
    const sgCards = (beforeCards || []).filter((c) => nameOf(c).includes('新加坡'));
    let hasSgDepleted = false;
    for (const sc of sgCards) {
      const detail = await mainUser.client.get(`/buyer/liroam/cards/${sc.id}`);
      if ((detail.plans || []).some((p) => p.status === 'DEPLETED')) { hasSgDepleted = true; break; }
    }
    if (!hasSgDepleted) {
      const ord5a = await buyAndPay(mainUser.client, skuSgDepleted.shell_sku_id);
      const [card5a] = await waitForCardsOfOrder(mainUser.client, ord5a.orderSn, ['DELIVERED', 'IN_USE']);
      const meta5a = lookupCardUpstreamMeta(card5a.id);
      await mgrApi.post('/manager/liroam/dev/mock-upstream/usage', {
        adapterKey: meta5a.adapterKey,
        upstreamRef: meta5a.upstreamRef,
        usedBytes: 3 * GB_BYTES,
      });
      await refreshCardAndWaitFor(mainUser.client, card5a.id, (v) => (v.plans || []).some((p) => p.status === 'DEPLETED'));
    }

    if (!hasCard((c) => nameOf(c).includes('马来西亚') && c.status === 'EXPIRED')) {
      const ord5b = await buyAndPay(mainUser.client, skuMyExpired.shell_sku_id);
      const [card5b] = await waitForCardsOfOrder(mainUser.client, ord5b.orderSn, ['DELIVERED', 'IN_USE']);
      const meta5b = lookupCardUpstreamMeta(card5b.id);
      await mgrApi.post('/manager/liroam/dev/mock-upstream/expire', {
        adapterKey: meta5b.adapterKey,
        upstreamRef: meta5b.upstreamRef,
      });
      await refreshCardAndWaitFor(mainUser.client, card5b.id, (v) => v.status === 'EXPIRED');
    }

    // 6. 香港需实名拦截卡（1 张保持拦截待实名，1 张提交实名自报解锁二维码）
    if (!hasCard((c) => nameOf(c).includes('香港') && c.kycBlocking === true)) {
      const ord6a = await buyAndPay(mainUser.client, skuHkKyc.shell_sku_id);
      await waitForCardsOfOrder(mainUser.client, ord6a.orderSn, ['PROVISIONED']);
    }
    if (!hasCard((c) => nameOf(c).includes('香港') && !c.kycBlocking && ['DELIVERED', 'IN_USE'].includes(c.status))) {
      const ord6b = await buyAndPay(mainUser.client, skuHkKyc.shell_sku_id);
      const [card6b] = await waitForCardsOfOrder(mainUser.client, ord6b.orderSn, ['PROVISIONED']);
      await mainUser.client.post(`/buyer/liroam/cards/${card6b.id}/kyc-declaration`, {});
      await waitForCardsOfOrder(mainUser.client, ord6b.orderSn, ['DELIVERED', 'IN_USE']);
    }

    // 7. 实体 SIM 卡顺丰已发货物流单
    const physicalCards = (beforeCards || []).filter((c) => c.form === 'PHYSICAL');
    let hasShippedPhysical = false;
    for (const pc of physicalCards) {
      const cred = await mainUser.client.get(`/buyer/liroam/cards/${pc.id}/credential`).catch(() => null);
      if (cred?.kind === 'SHIPMENT' && cred?.logisticsNo) { hasShippedPhysical = true; break; }
    }
    if (!hasShippedPhysical) {
      let targetPhysical = physicalCards[0] || null;
      let targetOrderSn = targetPhysical?.orderSn;
      if (!targetPhysical) {
        const ord7 = await buyAndPay(mainUser.client, skuUsPhysical.shell_sku_id, { shippingAddressId: defaultAddr.id });
        targetOrderSn = ord7.orderSn;
        [targetPhysical] = await waitForCardsOfOrder(mainUser.client, targetOrderSn, ['PROVISIONED', 'IN_USE'], 35000);
      } else if (!['PROVISIONED', 'IN_USE'].includes(targetPhysical.status)) {
        [targetPhysical] = await waitForCardsOfOrder(mainUser.client, targetOrderSn, ['PROVISIONED', 'IN_USE'], 45000);
      }
      const logisticsRows = queryReadOnlyTsv("SELECT id, name FROM li_logistics WHERE delete_flag = 0 AND (name LIKE '%顺丰%' OR disabled = 'OPEN') LIMIT 1;");
      const sfId = logisticsRows[0]?.id || 'LOG-SF';
      const sfName = logisticsRows[0]?.name || '顺丰速运';
      await mgrApi.post(`/manager/liroam/cards/${targetPhysical.id}/shipment`, {
        logisticsId: String(sfId),
        logisticsName: sfName,
        logisticsNo: 'SF168800202601',
      });
      await waitForCardsOfOrder(mainUser.client, targetOrderSn, ['DELIVERED', 'IN_USE']);
    }

    // 8. 待支付订单 + 主动取消订单
    const existingOrders = await mainUser.client.get('/buyer/order/order', { pageNumber: 1, pageSize: 50 });
    const orderRecords = existingOrders?.records || [];
    if (!orderRecords.some((o) => o.orderStatus === 'UNPAID')) {
      await createBuyerOrder(mainUser.client, skuUnpaid.shell_sku_id);
    }
    if (!orderRecords.some((o) => o.orderStatus === 'CANCELLED')) {
      const ordCancel = await createBuyerOrder(mainUser.client, skuCancelled.shell_sku_id);
      await mainUser.client.postForm(`/buyer/order/order/${encodeURIComponent(ordCancel.orderSn)}/cancel`, {
        reason: '行程调整改买多国通用套餐',
      });
    }

    // 9. 京东与小红书外部渠道拉单开卡回传 + 主体验账号认领（并预留 1 单供现场手工认领）
    if ((beforeCards || []).filter((c) => c.fromChannel).length < 2) {
      const jdSim1 = await mgrApi.post('/manager/liroam/dev/channel-mock/mock-jd/orders', {
        skuId: 'JD-EXP-KR-5G',
        qty: 1,
        unitPriceYuan: '39.90',
        mobile: opts.mobile,
      });
      const jdSim2 = await mgrApi.post('/manager/liroam/dev/channel-mock/mock-jd/orders', {
        skuId: 'JD-EXP-KR-5G',
        qty: 1,
        unitPriceYuan: '39.90',
        mobile: opts.mobile,
      });
      unClaimedJdOrderNo = jdSim2.orderId;
      const xhsSim1 = await mgrApi.post('/manager/liroam/dev/channel-mock/mock-xhs/orders', {
        skuId: 'XHS-EXP-TH-5G',
        qty: 1,
        unitPriceYuan: '35.90',
        mobile: opts.mobile,
      });
      await mgrApi.post(`/manager/liroam/channels/${jdChannel.id}/pull`);
      await mgrApi.post(`/manager/liroam/channels/${xhsChannel.id}/pull`);
      await sleep(2500);
      await mainUser.client.post('/buyer/liroam/channel-orders/claim', {
        orderNo: jdSim1.orderId,
        phone: opts.mobile,
      });
      await mainUser.client.post('/buyer/liroam/channel-orders/claim', {
        orderNo: xhsSim1.orderId,
        phone: opts.mobile,
      });
    }

    // 10. 主体验账号未激活卡原路全额秒退
    if (!hasCard((c) => c.status === 'TERMINATED')) {
      const ord10 = await buyAndPay(mainUser.client, skuRefundSelf.shell_sku_id);
      const [card10] = await waitForCardsOfOrder(mainUser.client, ord10.orderSn, ['DELIVERED', 'IN_USE']);
      const refundCaseSelf = await mainUser.client.post(`/buyer/liroam/cards/${card10.id}/refund`, {
        reason: '出发日期延后，申请未激活退卡',
      });
      await mgrApi.post(`/manager/liroam/refunds/${refundCaseSelf.id}/approve`);
    }

    // --- 第二部分：6 步分销与佣金三端同源闭环 ---
    // Step 1: 主体验账号成为正式一级分销员；辅助二级分销员挂在主体验账号名下
    const mainDist = await ensurePrimaryAgent(mgrApi, mainUser.client);
    const subDist = await ensureSubAgent(mgrApi, subAgentUser.client, '13800138803', opts.mobile);

    // 先将历史履约行全部判定完，防止影响下面 4 笔精确策略版本
    await mgrApi.post('/manager/liroam/dev/commission/accrue?limit=500');

    // Step 2: DEFAULT 策略 T+0（poolRate=0.20, directRate=0.80, inviteRate=0.20, settleDays=0）
    await mgrApi.post('/manager/liroam/commission/policies', {
      code: 'DEFAULT',
      mode: 'PAID_RATE',
      scopeType: 'GLOBAL',
      poolRate: 0.2,
      directRate: 0.8,
      inviteRate: 0.2,
      includeChannelOrders: false,
      settleDays: 0,
      settleAnchor: 'DELIVERED',
      withdrawApproval: true,
    });

    await subBuyer1.client.get(`/buyer/distribution/distribution/bindingDistribution/${encodeURIComponent(mainDist.id)}`);
    const commOrd1 = await buyAndPay(subBuyer1.client, skuCommEu20290.shell_sku_id);
    await waitForCardsOfOrder(subBuyer1.client, commOrd1.orderSn, ['DELIVERED', 'IN_USE']);

    const commOrd2 = await buyAndPay(subBuyer1.client, skuCommJp5290.shell_sku_id);
    const [commCard2] = await waitForCardsOfOrder(subBuyer1.client, commOrd2.orderSn, ['DELIVERED', 'IN_USE']);

    // 立即触发 T+0 佣金入账：产出 +3246 分与 +846 分 SETTLEABLE
    await mgrApi.post('/manager/liroam/dev/commission/accrue?limit=200');

    // Step 3: 下级买家 1 号对第 2 单（¥52.90）申请退卡，管理端批准原路秒退，真实触发 -846 分 REVERSE 冲正
    const commRefund = await subBuyer1.client.post(`/buyer/liroam/cards/${commCard2.id}/refund`, {
      reason: '改选多国套餐，退订日本单国卡',
    });
    await mgrApi.post(`/manager/liroam/refunds/${commRefund.id}/approve`);

    // Step 4: 切回标准 DEFAULT 策略 T+7（settleDays=7），产出 +2174 分一级待结算与 +412 分二级待结算
    await mgrApi.post('/manager/liroam/commission/policies', {
      code: 'DEFAULT',
      mode: 'PAID_RATE',
      scopeType: 'GLOBAL',
      poolRate: 0.2,
      directRate: 0.8,
      inviteRate: 0.2,
      includeChannelOrders: false,
      settleDays: 7,
      settleAnchor: 'DELIVERED',
      withdrawApproval: true,
    });

    await subBuyer2.client.get(`/buyer/distribution/distribution/bindingDistribution/${encodeURIComponent(mainDist.id)}`);
    const commOrd3 = await buyAndPay(subBuyer2.client, skuCommUs13590.shell_sku_id);
    await waitForCardsOfOrder(subBuyer2.client, commOrd3.orderSn, ['DELIVERED', 'IN_USE']);

    await subBuyer3.client.get(`/buyer/distribution/distribution/bindingDistribution/${encodeURIComponent(subDist.id)}`);
    const commOrd4 = await buyAndPay(subBuyer3.client, skuCommJp10290.shell_sku_id);
    await waitForCardsOfOrder(subBuyer3.client, commOrd4.orderSn, ['DELIVERED', 'IN_USE']);

    await mgrApi.post('/manager/liroam/dev/commission/accrue?limit=200');

    // Step 5: 主体验账号申请提现 15.00 元（1500 分）并由后台审核打款 PAID
    const w1 = await mainUser.client.post('/buyer/liroam/agent/withdrawals', {
      amountFen: 1500,
      method: 'ALIPAY',
      name: '轻游体验官',
      account: opts.mobile,
    });
    await mgrApi.get(`/manager/liroam/commission/withdrawals/${w1.id}/payee`);
    await mgrApi.post(`/manager/liroam/commission/withdrawals/${w1.id}/approve`);
    await mgrApi.post(`/manager/liroam/commission/withdrawals/${w1.id}/paid`, {
      voucher: 'MOCK_PAYOUT_20261130_01',
      note: '体验账号首笔佣金打款完成',
    });

    // Step 6: 主体验账号申请第 2 笔提现 5.00 元（500 分）保留 APPLIED 在途待审核
    await mainUser.client.post('/buyer/liroam/agent/withdrawals', {
      amountFen: 500,
      method: 'ALIPAY',
      name: '轻游体验官',
      account: opts.mobile,
    });
  });

  // 触发一次当日支付与渠道日对账，丰富运营后台对账批次演示数据
  const today = new Intl.DateTimeFormat('en-CA', { timeZone: 'Asia/Shanghai' }).format(new Date());
  const mockAttempts = queryReadOnlyTsv(`
    SELECT attempt_no, channel_trade_no, amount_fen
      FROM lr_payment_attempt
     WHERE channel_code = 'MOCK' AND status = 'SUCCEEDED'
       AND DATE(CONVERT_TZ(created_at, '+00:00', '+08:00')) = '${today}';
  `);
  const paymentCsv = [
    'order_sn,trade_no,amount',
    ...mockAttempts.map((a) => `${a.attempt_no},${a.channel_trade_no || 'MOCK'},${(Number(a.amount_fen) / 100).toFixed(2)}`),
  ].join('\n');
  await mgrApi.post('/manager/liroam/recon/payment', { day: today, channelCode: 'MOCK', csv: paymentCsv });
  await mgrApi.post(`/manager/liroam/channels/${jdChannel.id}/recon?day=${today}`);
  await mgrApi.post(`/manager/liroam/channels/${xhsChannel.id}/recon?day=${today}`);

  // 终态三端对账核验
  const finalCards = await mainUser.client.get('/buyer/liroam/cards');
  const finalInbox = await mainUser.client.get('/buyer/liroam/notifications');
  const buyerSummary = await mainUser.client.get('/buyer/liroam/agent/summary');
  const buyerEntries = await mainUser.client.get('/buyer/liroam/agent/entries', { pageNumber: 1, pageSize: 50 });
  const buyerWithdrawals = await mainUser.client.get('/buyer/liroam/agent/withdrawals');

  const mpClient = createBuyerClient(config.buyerApiUrl, 'WECHAT_MP');
  await mpClient.loginPassword(opts.username, opts.password);
  const mpSummary = await mpClient.get('/buyer/liroam/agent/summary');

  const mainDist = await mainUser.client.get('/buyer/distribution/distribution');
  const balances = await mgrApi.get('/manager/liroam/commission/balances?pageNumber=1&pageSize=100');
  const mgrBalance = (balances.records || []).find((b) => String(b.agentRef) === String(mainDist.id));

  verifyCommissionTriadAlignment(buyerSummary, mpSummary, mgrBalance);
  if (!evaluateExperienceCompletion({
    cardsCount: finalCards.length,
    entriesCount: buyerEntries.total,
    withdrawalsCount: buyerWithdrawals.length,
    summary: buyerSummary,
  })) {
    throw new Error(`终态数据未满足预期闭合：cards=${finalCards.length}, entries=${buyerEntries.total}, summary=${JSON.stringify(buyerSummary)}`);
  }

  const report = {
    idempotentSkipped: false,
    credentialsEnvFile: '.env.experience.local',
    username: opts.username,
    mobile: opts.mobile,
    memberId: mainUser.member.id,
    distributionId: mainDist.id,
    unClaimedJdOrderNo,
    cardsCount: finalCards.length,
    unreadNotifications: finalInbox.unread,
    commissionSummary: buyerSummary,
    entriesTotal: buyerEntries.total,
    withdrawalsCount: buyerWithdrawals.length,
  };
  console.log('\n[seed-experience-user] 固定体验账号与三端分销佣金全链路种子执行完毕：');
  console.log(JSON.stringify(report, null, 2));
  return report;
}

const isDirectRun = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isDirectRun) {
  runSeedExperienceUser().catch((err) => {
    console.error(`[seed-experience-user] 失败：${err.message}`);
    process.exitCode = 1;
  });
}
