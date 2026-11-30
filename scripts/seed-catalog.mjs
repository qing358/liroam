#!/usr/bin/env node
// 白牌旅行卡货架幂等种子脚本：全流程经管理端与店铺端 HTTP 接口创建跨国区域组、热门目的地、套餐模板、套餐映射与多洲在售商品。
// 用法：node scripts/seed-catalog.mjs [--supplier-code <CODE>] [--margin-rate 0.35] [--rounding TAIL_9|YUAN|FEN] [--mode LISTED|DRAFT]
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

import { buildConfig, parseEnv } from './lib/config.mjs';

const rootDir = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const portsPath = path.join(rootDir, 'deploy/ports.env');
const secretsPath = path.join(rootDir, '.env');
const composeFile = path.join(rootDir, 'deploy/compose.yaml');
const TARIFF_XLSX = 'docs/media/202611-资费报价-想象智能-202611(20261117）.xlsx';
const GB_BYTES = 1024 * 1024 * 1024;

const FORBIDDEN_WHITE_LABEL_RE = /quadcell|45412|45407|45400|sup_a|sup_b|lilishop|pickmall|拉卡拉|lakala/i;

export function parseArgs(argv) {
  let supplierCode = null;
  let marginRate = 0.35;
  let rounding = 'TAIL_9';
  let mode = 'LISTED';

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i];
    const next = () => {
      if (i + 1 >= argv.length) throw new Error(`参数 ${arg} 缺少取值`);
      i += 1;
      return argv[i];
    };
    if (arg === '--supplier-code') supplierCode = next().trim();
    else if (arg.startsWith('--supplier-code=')) supplierCode = arg.slice('--supplier-code='.length).trim();
    else if (arg === '--margin-rate') marginRate = Number(next());
    else if (arg.startsWith('--margin-rate=')) marginRate = Number(arg.slice('--margin-rate='.length));
    else if (arg === '--rounding') rounding = next().trim().toUpperCase();
    else if (arg.startsWith('--rounding=')) rounding = arg.slice('--rounding='.length).trim().toUpperCase();
    else if (arg === '--mode') mode = next().trim().toUpperCase();
    else if (arg.startsWith('--mode=')) mode = arg.slice('--mode='.length).trim().toUpperCase();
    else throw new Error(`未知参数：${arg}`);
  }

  if (!Number.isFinite(marginRate) || marginRate < 0 || marginRate >= 0.9) {
    throw new Error(`--margin-rate 须在 0（含）与 0.9 之间，当前：${marginRate}`);
  }
  if (!['TAIL_9', 'YUAN', 'FEN'].includes(rounding)) {
    throw new Error(`--rounding 仅支持 TAIL_9、YUAN、FEN，当前：${rounding}`);
  }
  if (!['LISTED', 'DRAFT'].includes(mode)) {
    throw new Error(`--mode 仅支持 LISTED、DRAFT，当前：${mode}`);
  }
  return { supplierCode: supplierCode || null, marginRate, rounding, mode };
}

export function applyRounding(rawFen, rounding = 'TAIL_9') {
  if (rounding === 'FEN') return Math.max(100, Math.round(rawFen));
  if (rounding === 'YUAN') return Math.max(100, Math.ceil(rawFen / 100) * 100);
  const yuan = Math.max(2, Math.ceil(rawFen / 100));
  const candidate = yuan * 100 - 10;
  return candidate >= rawFen ? candidate : (yuan + 1) * 100 - 10;
}

export function computeRetailPriceFen({
  unitCostHkd,
  dataGb,
  cardFeeHkd = 4,
  extraWholesaleHkd = 0,
  fxHkdToCny = 0.92,
  marginRate = 0.35,
  rounding = 'TAIL_9',
}) {
  const wholesaleHkd = Number(unitCostHkd) * Number(dataGb) + Number(cardFeeHkd) + Number(extraWholesaleHkd);
  const costCnyFen = wholesaleHkd * Number(fxHkdToCny) * 100;
  const targetFen = costCnyFen / (1 - marginRate);
  const rounded = applyRounding(targetFen, rounding);
  const floorFen = Math.ceil(costCnyFen * 1.15);
  return Math.max(rounded, applyRounding(floorFen, rounding));
}

export function formatUpstreamPackageCode({ dataGb, validityDays, voiceMinutes = null, smsCount = null }) {
  let code = `${dataGb}GB-${validityDays}D`;
  if (voiceMinutes && voiceMinutes > 0) code += `-${voiceMinutes}MIN`;
  if (smsCount && smsCount > 0) code += `-${smsCount}SMS`;
  return code;
}

export function assertWhiteLabelText(text) {
  if (FORBIDDEN_WHITE_LABEL_RE.test(String(text ?? ''))) {
    throw new Error(`商品白牌文案检测到上游或违禁词：${text}`);
  }
}

export function buildGoodsCopy({ destinationName, isGroup, form, skuKind, hasVoiceSms, kycBlocked }) {
  let goodsName;
  let sellingPoint;
  if (skuKind === 'TOP_UP') {
    goodsName = `${destinationName} 旅行卡流量加油包`;
    sellingPoint = '原卡直充续流量，无需换卡重扫二维码';
  } else if (form === 'PHYSICAL') {
    goodsName = `${destinationName} 境外流量实体 SIM 卡`;
    sellingPoint = '顺丰包邮寄送到家，落地插卡开机即连当地高速网络';
  } else if (hasVoiceSms) {
    goodsName = `${destinationName} 含通话短信旅行 eSIM`;
    sellingPoint = '高速上网叠加语音通话与短信收发，商务出行与注册收码一卡搞定';
  } else if (kycBlocked) {
    goodsName = `${destinationName} 境外高速 eSIM（需实名登记）`;
    sellingPoint = '线上提交实名登记后即刻解锁二维码，合规顺畅通信';
  } else if (isGroup) {
    goodsName = `${destinationName} 出境多国通用 eSIM`;
    sellingPoint = '一码跨多国自动切换当地合作运营商网络，联程出游免换卡';
  } else {
    goodsName = `${destinationName} 出境高速旅行 eSIM`;
    sellingPoint = '付款即发专属二维码，出发前扫码预装，落地开启数据漫游即刻上网';
  }
  const intro = [
    `<p>轻游（Liroam）为您提供覆盖<strong>${destinationName}</strong>的境外通信服务。详细可用地区、本地合作网络及使用须知以商品页说明为准。</p>`,
    '<ul>',
    '<li>激活起算：自抵达目的地首次连接当地网络起计算套餐有效天数。</li>',
    '<li>自助管理：随时在「我的卡」查看实时剩余流量与有效期，支持在线续费加包。</li>',
    '<li>售后保障：未安装未激活的旅行卡支持在线申请原路全额退订。</li>',
    '</ul>',
  ].join('');

  assertWhiteLabelText(goodsName);
  assertWhiteLabelText(sellingPoint);
  assertWhiteLabelText(intro);
  return { goodsName, sellingPoint, intro };
}

export function filterUnboundPlans(plans, existingBoundSkus, form) {
  const boundSet = new Set(
    existingBoundSkus
      .filter((s) => s.form === form)
      .map((s) => Number(s.offeringId)),
  );
  return plans.filter((p) => !boundSet.has(Number(p.offeringId)));
}

export function deterministicRequestKey(prefix, supplierCode, cardProductId, targetTag, form, kind, offeringIds) {
  const sorted = [...offeringIds].map(Number).sort((a, b) => a - b).join(',');
  const raw = `${prefix}|${supplierCode}|${cardProductId}|${targetTag}|${form}|${kind}|${sorted}`;
  const hash = crypto.createHash('sha256').update(raw).digest('hex').slice(0, 24);
  return `${prefix}-${supplierCode}-${cardProductId}-${form}-${hash}`.slice(0, 64);
}

export const PLAN_TEMPLATES = [
  { key: 'D3_3G', name: '3 天 3GB', dataGb: 3, voiceMinutes: null, smsCount: null, validityDays: 3 },
  { key: 'D5_5G', name: '5 天 5GB', dataGb: 5, voiceMinutes: null, smsCount: null, validityDays: 5 },
  { key: 'D7_5G', name: '7 天 5GB', dataGb: 5, voiceMinutes: null, smsCount: null, validityDays: 7 },
  { key: 'D10_10G', name: '10 天 10GB', dataGb: 10, voiceMinutes: null, smsCount: null, validityDays: 10 },
  { key: 'D15_15G', name: '15 天 15GB', dataGb: 15, voiceMinutes: null, smsCount: null, validityDays: 15 },
  { key: 'D30_20G', name: '30 天 20GB', dataGb: 20, voiceMinutes: null, smsCount: null, validityDays: 30 },
  { key: 'V3_3G', name: '3 天 3GB 含 60 分钟通话 30 条短信', dataGb: 3, voiceMinutes: 60, smsCount: 30, validityDays: 3 },
  { key: 'V7_5G', name: '7 天 5GB 含 100 分钟通话 50 条短信', dataGb: 5, voiceMinutes: 100, smsCount: 50, validityDays: 7 },
  { key: 'TOP_1D_1G', name: '1 天 1GB 加油包', dataGb: 1, voiceMinutes: null, smsCount: null, validityDays: 1 },
  { key: 'TOP_3D_3G', name: '3 天 3GB 加油包', dataGb: 3, voiceMinutes: null, smsCount: null, validityDays: 3 },
  { key: 'TOP_7D_5G', name: '7 天 5GB 加油包', dataGb: 5, voiceMinutes: null, smsCount: null, validityDays: 7 },
];

const HOT_CODES = ['JP', 'KR', 'TH', 'HK', 'SG', 'MY', 'US', 'GB'];

// 固定锚定售价（分），使体验账号与分销佣金三端账本分毫不差闭合，且均符合 30%~45% 正常零售毛利带
const ANCHOR_PRICES_FEN = {
  'GROUP:EUROPE32:ESIM:BASE:D10_10G': 20290,
  'REGION:JP:45412_H:ESIM:BASE:D7_5G': 5290,
  'REGION:JP:45412_H:ESIM:BASE:D10_10G': 10290,
  'REGION:US:45412_H:ESIM:BASE:D10_10G': 13590,
};

function loadEnv() {
  const ports = parseEnv(fs.readFileSync(portsPath, 'utf8'));
  const secrets = fs.existsSync(secretsPath) ? parseEnv(fs.readFileSync(secretsPath, 'utf8')) : {};
  return { ...ports, ...secrets };
}

function createApiClient(baseUrl) {
  let token = '';
  const call = async (method, url, body) => {
    const headers = {};
    if (token) headers.accessToken = token;
    let payload = body;
    if (body !== undefined && body !== null && !(body instanceof FormData)) {
      headers['Content-Type'] = 'application/json';
      payload = JSON.stringify(body);
    }
    const res = await fetch(`${baseUrl}${url}`, { method, headers, body: payload });
    const json = await res.json().catch(() => ({}));
    if (!json.success) {
      throw new Error(`${method} ${url} 失败：${json.message ?? res.status}`);
    }
    return json.result;
  };
  return {
    async loginManager() {
      const form = new FormData();
      form.append('username', process.env.LIROAM_DEMO_ADMIN_USER || 'admin');
      form.append('password', crypto.createHash('md5').update(process.env.LIROAM_DEMO_ADMIN_PASSWORD || '123456').digest('hex'));
      const res = await fetch(`${baseUrl}/manager/passport/user/login`, {
        method: 'POST',
        headers: { uuid: `seed-mgr-${Date.now()}` },
        body: form,
      });
      const json = await res.json();
      if (!json.success) throw new Error(`管理端登录失败：${json.message}`);
      token = json.result.accessToken;
    },
    async loginStore(username, rawPassword) {
      const params = new URLSearchParams({
        username,
        password: crypto.createHash('md5').update(rawPassword).digest('hex'),
      });
      const res = await fetch(`${baseUrl}/store/passport/login/userLogin?${params}`, {
        method: 'POST',
        headers: { uuid: `seed-store-${Date.now()}` },
      });
      const json = await res.json();
      if (!json.success) throw new Error(`商家端登录失败：${json.message}`);
      token = json.result.accessToken;
    },
    get: (url) => call('GET', url),
    post: (url, body) => call('POST', url, body),
    put: (url, body) => call('PUT', url, body),
  };
}

function flushGoodsRedisCache() {
  if (!fs.existsSync(secretsPath)) return;
  spawnSync('docker', [
    'compose', '--env-file', portsPath, '--env-file', secretsPath, '-f', composeFile,
    'exec', '-T', 'redis', 'sh', '-c', 'redis-cli --scan --pattern "*GOODS*" | xargs -r redis-cli DEL',
  ], { cwd: rootDir, stdio: 'ignore' });
}

async function ensureStoreCategoryAndFreight(mgrApi, managerApiUrl) {
  let options = await mgrApi.get('/manager/liroam/catalog/listing/options');
  if (!options.selfStore) {
    if (!options.selfOperatedStores?.length) {
      throw new Error('当前库尚无营业中的自营店铺，请先执行 node scripts/dev.mjs demo 初始化基础自营店');
    }
    await mgrApi.put('/manager/liroam/catalog/listing/self-store', { storeId: options.selfOperatedStores[0].id });
    options = await mgrApi.get('/manager/liroam/catalog/listing/options');
  }

  let freightTemplateId = options.freightTemplates?.[0]?.id ?? null;
  if (!freightTemplateId) {
    const storeApi = createApiClient(managerApiUrl);
    await storeApi.loginStore(
      process.env.LIROAM_DEMO_SELLER_USER || 'liroam_demo_seller',
      process.env.LIROAM_DEMO_SELLER_PASSWORD || '111111',
    );
    const list = await storeApi.get('/store/setting/freightTemplate');
    if (list?.length) {
      freightTemplateId = list[0].id;
    } else {
      const created = await storeApi.post('/store/setting/freightTemplate', {
        name: '轻游全国顺丰包邮',
        pricingMethod: 'FREE',
        freightTemplateChildList: [
          { area: '全国', areaId: '0', firstCompany: 1, firstPrice: 0, continuedCompany: 1, continuedPrice: 0 },
        ],
      });
      freightTemplateId = created?.id ?? (await storeApi.get('/store/setting/freightTemplate'))?.[0]?.id;
    }
  }
  if (!freightTemplateId) throw new Error('未能获取或创建实物卡包邮运费模板');

  // 获取三级分类路径
  const tree = await mgrApi.get('/manager/goods/category/allChildren');
  let categoryPath = null;
  for (const l1 of tree || []) {
    for (const l2 of l1.children || []) {
      for (const l3 of l2.children || []) {
        if (l3.name.includes('旅行卡') || !categoryPath) {
          categoryPath = `${l1.id},${l2.id},${l3.id}`;
        }
      }
    }
  }
  if (!categoryPath) throw new Error('未找到三级商品分类，请先初始化旅行卡分类');
  return { freightTemplateId, categoryPath };
}

async function ensureSuppliersAndTariffs(mgrApi, supplierCode) {
  let suppliers = await mgrApi.get('/manager/liroam/suppliers');
  if (supplierCode) {
    const target = suppliers.find((s) => s.code === supplierCode);
    if (!target) {
      throw new Error(`找不到编码为 ${supplierCode} 的供应商；请先在后台「旅行卡配置 › 供应商」创建`);
    }
    if (!target.enabled || !target.listingEnabled) {
      await mgrApi.put(`/manager/liroam/suppliers/${target.id}/status`, { enabled: true, listingEnabled: true });
    }
  } else {
    const adapters = await mgrApi.get('/manager/liroam/suppliers/adapters');
    const adapterKeys = new Set((adapters || []).map((a) => a.key));
    for (const [code, name, adapterKey] of [
      ['SUP_A', '模拟供应商 A（池卡）', 'mock-shape-a'],
      ['SUP_B', '模拟供应商 B（实时开卡）', 'mock-shape-b'],
    ]) {
      const found = suppliers.find((s) => s.code === code);
      if (!found && adapterKeys.has(adapterKey)) {
        await mgrApi.post('/manager/liroam/suppliers', { code, name, adapterKey, enabled: true, listingEnabled: true });
      } else if (found && (!found.enabled || !found.listingEnabled)) {
        await mgrApi.put(`/manager/liroam/suppliers/${found.id}/status`, { enabled: true, listingEnabled: true });
      }
    }
    suppliers = await mgrApi.get('/manager/liroam/suppliers');
  }

  const targetCodes = supplierCode ? [supplierCode] : ['SUP_B', 'SUP_A'];
  const targetSuppliers = targetCodes.map((code) => suppliers.find((s) => s.code === code)).filter(Boolean);
  if (!targetSuppliers.length) throw new Error('没有可用的目标供应商');

  // 检查是否有地区缺少 continent（如早期导入遗留的爱尔兰 IE）
  const beforeRegions = await mgrApi.get('/manager/liroam/destinations/regions');
  const hasBlankContinent = (beforeRegions || []).some((r) => !r.continent || !String(r.continent).trim());
  const xlsxPath = path.join(rootDir, TARIFF_XLSX);

  for (const sup of targetSuppliers) {
    const page = await mgrApi.get(`/manager/liroam/tariff-sheets?supplierId=${sup.id}&pageNumber=1&pageSize=20`);
    const active = (page.records || []).find((r) => r.status === 'ACTIVE');
    if (!active || hasBlankContinent) {
      if (!fs.existsSync(xlsxPath)) throw new Error(`缺少资费报价单文件：${TARIFF_XLSX}`);
      const form = new FormData();
      form.append('file', new Blob([fs.readFileSync(xlsxPath)]), path.basename(TARIFF_XLSX));
      const report = await mgrApi.post(`/manager/liroam/tariff-sheets?supplierId=${sup.id}`, form);
      if (report.status === 'DRAFT') {
        await mgrApi.post(`/manager/liroam/tariff-sheets/${report.sheetId}/activate`);
        console.log(`- 供应商 ${sup.code} 已导入并激活资费表 #${report.sheetId}`);
      } else {
        console.log(`- 供应商 ${sup.code} 资费表 #${report.sheetId} 已处于 ${report.status}（已同步回填区域大洲）`);
      }
    }
  }
  return {
    primary: targetSuppliers[0],
    pool: targetSuppliers[1] || targetSuppliers[0],
    all: targetSuppliers,
  };
}

async function ensureFxRate(mgrApi) {
  await mgrApi.post('/manager/liroam/fx/sync');
  const rates = await mgrApi.get('/manager/liroam/fx/rates?limit=10');
  const hkdRow = (rates || []).find((r) => r.baseCurrency === 'HKD' && r.quoteCurrency === 'CNY') || rates?.[0];
  return Number(hkdRow?.rate || 0.92);
}

async function ensurePlanTemplates(mgrApi) {
  const existing = await mgrApi.get('/manager/liroam/catalog/plan-templates');
  const map = new Map();
  for (const tpl of PLAN_TEMPLATES) {
    const expectedBytes = tpl.dataGb == null ? null : tpl.dataGb * GB_BYTES;
    const expectedSeconds = tpl.voiceMinutes == null ? null : tpl.voiceMinutes * 60;
    const hit = existing.find((e) => e.name === tpl.name
      && Number(e.validityDays) === tpl.validityDays
      && Number(e.dataQuotaBytes ?? 0) === Number(expectedBytes ?? 0)
      && Number(e.voiceSeconds ?? 0) === Number(expectedSeconds ?? 0)
      && Number(e.smsCount ?? 0) === Number(tpl.smsCount ?? 0));
    if (hit) {
      map.set(tpl.key, { ...tpl, id: hit.id });
    } else {
      const id = await mgrApi.post('/manager/liroam/catalog/plan-templates', {
        name: tpl.name,
        dataGb: tpl.dataGb,
        voiceMinutes: tpl.voiceMinutes,
        smsCount: tpl.smsCount,
        validityDays: tpl.validityDays,
      });
      map.set(tpl.key, { ...tpl, id });
    }
  }
  return map;
}

async function ensureRegionGroupsAndHot(mgrApi, regionsByProduct) {
  const regions45412C = regionsByProduct.get('45412_C') || [];
  const regions45412H = regionsByProduct.get('45412_H') || [];
  const byCodeC = new Map(regions45412C.map((r) => [r.code, r]));
  const byCodeH = new Map(regions45412H.map((r) => [r.code, r]));

  const pickCodes = (sourceMap, wanted) => wanted.filter((c) => sourceMap.has(c));

  const europeCodes = regions45412C
    .filter((r) => r.continent === '欧洲' && Number(r.unitCostHkd) <= 15)
    .sort((a, b) => Number(a.unitCostHkd) - Number(b.unitCostHkd) || a.code.localeCompare(b.code))
    .slice(0, 32)
    .map((r) => r.code);

  const globalCodes = regions45412C
    .filter((r) => Number(r.unitCostHkd) <= 20)
    .sort((a, b) => Number(a.unitCostHkd) - Number(b.unitCostHkd) || a.code.localeCompare(b.code))
    .slice(0, 63)
    .map((r) => r.code);

  const groupSpecs = [
    {
      code: 'ASIA12',
      nameZh: '亚洲 12 地通用',
      kind: 'REGION_GROUP',
      nameEn: 'Asia 12',
      aliases: ['东亚东南亚', '亚洲多国', '亚太通用'],
      continent: '亚洲',
      productName: '45412_C',
      regionCodes: pickCodes(byCodeC, ['JP', 'KR', 'TH', 'SG', 'MY', 'VN', 'ID', 'PH', 'CN', 'HK', 'MO', 'TW']),
    },
    {
      code: 'EUROPE32',
      nameZh: `欧洲 ${europeCodes.length} 国通用`,
      kind: 'REGION_GROUP',
      nameEn: `Europe ${europeCodes.length}`,
      aliases: ['申根通用', '欧洲多国', '欧铁漫游'],
      continent: '欧洲',
      productName: '45412_C',
      regionCodes: europeCodes,
    },
    {
      code: 'OCEANIA2',
      nameZh: '澳新 2 国通用',
      kind: 'REGION_GROUP',
      nameEn: 'Australia and New Zealand',
      aliases: ['澳大利亚新西兰', '澳新通用'],
      continent: '大洋洲',
      productName: '45412_H',
      regionCodes: pickCodes(byCodeH, ['AU', 'NZ']),
    },
    {
      code: 'AMERICAS7',
      nameZh: '美洲多国通用',
      kind: 'REGION_GROUP',
      nameEn: 'Americas Multi-Country',
      aliases: ['北美拉美', '美墨巴阿'],
      continent: '美洲',
      productName: '45412_H',
      regionCodes: pickCodes(byCodeH, ['US', 'MX', 'BR', 'AR', 'CL', 'CO', 'CR']),
    },
    {
      code: 'MIDEAST4',
      nameZh: '中东 4 国通用',
      kind: 'REGION_GROUP',
      nameEn: 'Middle East 4',
      aliases: ['阿联酋沙特卡塔尔', '海湾通用'],
      continent: '中东',
      productName: '45412_H',
      regionCodes: pickCodes(byCodeH, ['AE', 'SA', 'QA', 'KW']),
    },
    {
      code: 'GLOBAL63',
      nameZh: `全球 ${globalCodes.length} 国通用`,
      kind: 'GLOBAL',
      nameEn: `Global ${globalCodes.length}`,
      aliases: ['环球漫游', '全球通', '世界多国'],
      continent: null,
      productName: '45412_C',
      regionCodes: globalCodes,
    },
  ];

  const existingGroups = await mgrApi.get('/manager/liroam/destinations/groups');
  const byCode = new Map(existingGroups.map((g) => [g.code, g]));
  const result = new Map();

  for (const spec of groupSpecs) {
    if (spec.regionCodes.length < 2) continue;
    const payload = {
      code: spec.code,
      nameZh: spec.nameZh,
      kind: spec.kind,
      nameEn: spec.nameEn,
      aliases: spec.aliases,
      continent: spec.continent,
      regionCodes: spec.regionCodes,
    };
    const existing = byCode.get(spec.code);
    let saved;
    if (!existing) {
      saved = await mgrApi.post('/manager/liroam/destinations/groups', payload);
    } else {
      const sameMembers = existing.regionCodes.length === spec.regionCodes.length
        && existing.regionCodes.every((c) => spec.regionCodes.includes(c));
      if (!sameMembers || existing.nameZh !== spec.nameZh || existing.nameEn !== spec.nameEn) {
        saved = await mgrApi.put(`/manager/liroam/destinations/groups/${existing.id}`, payload);
      } else {
        saved = existing;
      }
    }
    const regionMap = spec.productName === '45412_H' ? byCodeH : byCodeC;
    const maxUnitCostHkd = Math.max(...spec.regionCodes.map((c) => Number(regionMap.get(c)?.unitCostHkd || 10)));
    result.set(spec.code, { ...spec, id: saved.id, maxUnitCostHkd });
  }

  await mgrApi.put('/manager/liroam/destinations/hot', { codes: HOT_CODES });
  return result;
}

async function ensurePoolStock(mgrApi, supplierId, cardProductIds, minAvailable = 60) {
  for (const productId of cardProductIds) {
    for (const [formName, digit] of [['ESIM', '9'], ['PHYSICAL', '8']]) {
      const csv = ['iccid'];
      for (let i = 1; i <= minAvailable; i += 1) {
        csv.push(`89852${String(productId).padStart(6, '0')}${digit}${String(i).padStart(7, '0')}`);
      }
      const form = new FormData();
      form.append('file', new Blob([csv.join('\n')]), `pool-${productId}-${formName}.csv`);
      await mgrApi.post(`/manager/liroam/cards/pool/import?supplierId=${supplierId}&cardProductId=${productId}&form=${formName}`, form);
    }
  }
}

export async function runSeedCatalog(argv = process.argv.slice(2)) {
  const opts = parseArgs(argv);
  const config = buildConfig(loadEnv());
  const mgrApi = createApiClient(config.managerApiUrl);
  await mgrApi.loginManager();

  const { freightTemplateId, categoryPath } = await ensureStoreCategoryAndFreight(mgrApi, config.managerApiUrl);
  const suppliers = await ensureSuppliersAndTariffs(mgrApi, opts.supplierCode);
  const fxHkdToCny = await ensureFxRate(mgrApi);
  const templates = await ensurePlanTemplates(mgrApi);

  const allCardProducts = await mgrApi.get('/manager/liroam/catalog/card-products');
  const primaryProducts = new Map(
    allCardProducts.filter((p) => p.supplierId === suppliers.primary.id).map((p) => [p.name, p]),
  );
  const poolProducts = new Map(
    allCardProducts.filter((p) => p.supplierId === suppliers.pool.id).map((p) => [p.name, p]),
  );

  // 45407 为含漫游语音短信的流量套餐卡（cap_voice/cap_sms 由资费表自动识别），不开启本地实名手机号门禁（保持 sell.numbered_sku_enabled 默认关闭）
  for (const p of allCardProducts.filter((row) => row.name === '45407' && row.hasNumber)) {
    await mgrApi.put(`/manager/liroam/catalog/card-products/${p.id}/has-number`, { hasNumber: false });
  }

  // 拉取主力供应商各卡产品的激活地区资费
  const regionsByProduct = new Map();
  for (const name of ['45412_C', '45412_H', '45407']) {
    const prod = primaryProducts.get(name);
    if (prod) {
      regionsByProduct.set(name, await mgrApi.get(`/manager/liroam/card-products/${prod.id}/regions`));
    }
  }
  const poolRegions45412H = poolProducts.get('45412_H')
    ? await mgrApi.get(`/manager/liroam/card-products/${poolProducts.get('45412_H').id}/regions`)
    : [];
  const poolRegionsMap = new Map(poolRegions45412H.map((r) => [r.code, r]));

  const groups = await ensureRegionGroupsAndHot(mgrApi, regionsByProduct);

  // 为池卡供应商预先导入充足 ICCID 池卡
  if (suppliers.pool.code === 'SUP_A') {
    await ensurePoolStock(mgrApi, suppliers.pool.id, [...poolProducts.values()].map((p) => p.id), 80);
  }

  // 构建覆盖全部六大洲的选品清单
  const mapC = new Map((regionsByProduct.get('45412_C') || []).map((r) => [r.code, r]));
  const mapH = new Map((regionsByProduct.get('45412_H') || []).map((r) => [r.code, r]));
  const mapV = new Map((regionsByProduct.get('45407') || []).map((r) => [r.code, r]));

  // 自动汇总六大洲主流国家（确保亚洲、欧洲、美洲、大洋洲、中东、非洲每洲均有充足在售套餐）
  const preferredSingleCodes = new Set([
    // 亚洲
    'JP', 'KR', 'TH', 'SG', 'MY', 'VN', 'ID', 'PH', 'HK', 'MO', 'TW', 'CN', 'IN', 'LK', 'KH', 'NP',
    // 欧洲
    'GB', 'FR', 'DE', 'IT', 'ES', 'CH', 'NL', 'AT', 'BE', 'PT', 'GR', 'SE', 'NO', 'DK', 'FI', 'IE', 'PL', 'CZ', 'HU',
    // 美洲
    'US', 'CA', 'MX', 'BR', 'AR', 'CL', 'PE', 'CO', 'CR',
    // 大洋洲
    'AU', 'NZ',
    // 中东
    'AE', 'SA', 'QA', 'KW', 'TR', 'IL', 'OM', 'BH', 'JO',
    // 非洲
    'EG', 'ZA', 'MA', 'KE', 'NG', 'TZ', 'MU', 'TN', 'DZ', 'GH',
  ]);
  // 补齐资费表里大洋洲、中东、非洲、美洲的所有低中价可用地区，确保每大洲绝不缺货
  for (const r of [...mapH.values(), ...mapC.values()]) {
    if (['大洋洲', '中东', '非洲', '美洲'].includes(r.continent) && Number(r.unitCostHkd) <= 45) {
      preferredSingleCodes.add(r.code);
    }
  }

  const listingJobs = [];

  // 1) 单国主力免实名/低成本流量 eSIM
  for (const code of preferredSingleCodes) {
    const rH = mapH.get(code);
    const rC = mapC.get(code);
    // 优先选免实名的 45412_H（如 HK/TW 免实名主力款，以及 JP/US 等），若无或 C 显著更低且免实名则选 C
    let chosenProductName = null;
    let regionRow = null;
    if (rH && (!rC || rC.kycRequired || Number(rH.unitCostHkd) <= Number(rC.unitCostHkd) + 1.5 || ['JP', 'US', 'HK', 'TW', 'MO'].includes(code))) {
      chosenProductName = '45412_H';
      regionRow = rH;
    } else if (rC) {
      chosenProductName = '45412_C';
      regionRow = rC;
    }
    if (!chosenProductName || !regionRow) continue;
    const prod = primaryProducts.get(chosenProductName);
    if (!prod) continue;

    const isHotOrCore = HOT_CODES.includes(code) || ['AU', 'NZ', 'FR', 'DE', 'IT', 'AE', 'EG', 'ZA', 'CA'].includes(code);
    const planKeys = isHotOrCore
      ? ['D3_3G', 'D5_5G', 'D7_5G', 'D10_10G', 'D15_15G']
      : ['D5_5G', 'D7_5G', 'D15_15G'];

    listingJobs.push({
      supplier: suppliers.primary,
      product: prod,
      regionId: regionRow.regionId,
      regionGroupId: null,
      targetCode: code,
      destinationName: regionRow.name,
      isGroup: false,
      form: 'ESIM',
      kind: 'BASE',
      planKeys,
      unitCostHkd: Number(regionRow.unitCostHkd),
      cardFeeHkd: 4,
      extraWholesaleHkd: 0,
      hasVoiceSms: false,
      kycGateOverride: null,
    });

    // 为核心热门国配套原卡续费加油包（TOP_UP）
    if (['JP', 'KR', 'TH', 'SG', 'US', 'GB', 'HK'].includes(code)) {
      listingJobs.push({
        supplier: suppliers.primary,
        product: prod,
        regionId: regionRow.regionId,
        regionGroupId: null,
        targetCode: code,
        destinationName: regionRow.name,
        isGroup: false,
        form: 'ESIM',
        kind: 'TOP_UP',
        planKeys: ['TOP_1D_1G', 'TOP_3D_3G'],
        unitCostHkd: Number(regionRow.unitCostHkd),
        cardFeeHkd: 0,
        extraWholesaleHkd: 0,
        hasVoiceSms: false,
        kycGateOverride: null,
      });
    }
  }

  // 2) 6 大跨国与全球区域组 eSIM（+ 欧洲加油包）
  for (const [, g] of groups) {
    const prod = primaryProducts.get(g.productName);
    if (!prod) continue;
    listingJobs.push({
      supplier: suppliers.primary,
      product: prod,
      regionId: null,
      regionGroupId: g.id,
      targetCode: g.code,
      destinationName: g.nameZh,
      isGroup: true,
      form: 'ESIM',
      kind: 'BASE',
      planKeys: ['D5_5G', 'D7_5G', 'D10_10G', 'D15_15G', 'D30_20G'],
      unitCostHkd: g.maxUnitCostHkd,
      cardFeeHkd: 4,
      extraWholesaleHkd: 0,
      hasVoiceSms: false,
      kycGateOverride: 'NONE',
    });
  }

  // 3) 热门国实体 SIM 卡（走池卡供应商 SUP_A 或目标供应商，绑顺丰包邮运费模板）
  for (const code of ['US', 'JP', 'KR', 'TH', 'GB', 'AU']) {
    const poolProd = poolProducts.get('45412_H');
    const r = poolRegionsMap.get(code);
    if (!poolProd || !r) continue;
    listingJobs.push({
      supplier: suppliers.pool,
      product: poolProd,
      regionId: r.regionId,
      regionGroupId: null,
      targetCode: code,
      destinationName: r.name,
      isGroup: false,
      form: 'PHYSICAL',
      kind: 'BASE',
      planKeys: ['D7_5G', 'D15_15G'],
      unitCostHkd: Number(r.unitCostHkd),
      cardFeeHkd: 10,
      extraWholesaleHkd: 0,
      hasVoiceSms: false,
      kycGateOverride: null,
    });
  }

  // 4) 45407 含通话短信 eSIM（含 3天3GB+60分+30条 供 72h 到期与三维用量体验）
  const voiceProd = primaryProducts.get('45407');
  if (voiceProd) {
    for (const code of ['GB', 'JP', 'KR', 'TH', 'AU', 'HK']) {
      const r = mapV.get(code);
      if (!r) continue;
      listingJobs.push({
        supplier: suppliers.primary,
        product: voiceProd,
        regionId: r.regionId,
        regionGroupId: null,
        targetCode: code,
        destinationName: r.name,
        isGroup: false,
        form: 'ESIM',
        kind: 'BASE',
        planKeys: ['V3_3G', 'V7_5G'],
        unitCostHkd: Number(r.unitCostHkd),
        cardFeeHkd: 6,
        extraWholesaleHkd: 18,
        hasVoiceSms: true,
        kycGateOverride: null,
      });
    }
  }

  // 5) 港澳台实名拦截套餐（45412_C BLOCK_DELIVERY，支撑实名拦截与自报解锁体验）
  const cProd = primaryProducts.get('45412_C');
  if (cProd) {
    for (const code of ['HK', 'TW']) {
      const r = mapC.get(code);
      if (!r) continue;
      listingJobs.push({
        supplier: suppliers.primary,
        product: cProd,
        regionId: r.regionId,
        regionGroupId: null,
        targetCode: code,
        destinationName: r.name,
        isGroup: false,
        form: 'ESIM',
        kind: 'BASE',
        planKeys: ['D5_5G', 'D10_10G'],
        unitCostHkd: Number(r.unitCostHkd),
        cardFeeHkd: 4,
        extraWholesaleHkd: 0,
        hasVoiceSms: false,
        kycGateOverride: 'BLOCK_DELIVERY',
      });
    }
  }

  const existingOfferings = await mgrApi.get('/manager/liroam/catalog/offerings');
  const findOffering = (supplierId, cardProductId, regionId, regionGroupId, planTemplateId, kind) => existingOfferings.find((o) =>
    Number(o.supplierId) === Number(supplierId)
    && Number(o.cardProductId) === Number(cardProductId)
    && Number(o.regionId ?? 0) === Number(regionId ?? 0)
    && Number(o.regionGroupId ?? 0) === Number(regionGroupId ?? 0)
    && Number(o.planTemplateId) === Number(planTemplateId)
    && o.kind === kind);

  let createdOfferings = 0;
  let publishedGoods = 0;
  let publishedSkus = 0;
  let skippedBoundSkus = 0;

  for (const job of listingJobs) {
    const planChoices = [];
    for (const pKey of job.planKeys) {
      const tpl = templates.get(pKey);
      if (!tpl) continue;
      let off = findOffering(job.supplier.id, job.product.id, job.regionId, job.regionGroupId, tpl.id, job.kind);
      if (!off) {
        const upstreamPackageCode = formatUpstreamPackageCode(tpl);
        const newId = await mgrApi.post('/manager/liroam/catalog/offerings', {
          supplierId: job.supplier.id,
          cardProductId: job.product.id,
          regionId: job.regionId,
          regionGroupId: job.regionGroupId,
          planTemplateId: tpl.id,
          kind: job.kind,
          upstreamPackageCode,
        });
        off = {
          id: newId,
          supplierId: job.supplier.id,
          cardProductId: job.product.id,
          regionId: job.regionId,
          regionGroupId: job.regionGroupId,
          planTemplateId: tpl.id,
          kind: job.kind,
        };
        existingOfferings.push(off);
        createdOfferings += 1;
      }

      const anchorKey = job.isGroup
        ? `GROUP:${job.targetCode}:${job.form}:${job.kind}:${pKey}`
        : `REGION:${job.targetCode}:${job.product.name}:${job.form}:${job.kind}:${pKey}`;
      const priceFen = ANCHOR_PRICES_FEN[anchorKey] ?? computeRetailPriceFen({
        unitCostHkd: job.unitCostHkd,
        dataGb: tpl.dataGb,
        cardFeeHkd: job.cardFeeHkd,
        extraWholesaleHkd: job.extraWholesaleHkd,
        fxHkdToCny,
        marginRate: opts.marginRate,
        rounding: opts.rounding,
      });
      planChoices.push({ offeringId: off.id, priceFen, tplKey: pKey });
    }

    // 查询当前卡产品 + 地区/区域组在该形态下已绑定的套餐映射
    const queryParam = job.regionId != null ? `regionId=${job.regionId}` : `regionGroupId=${job.regionGroupId}`;
    const currentPlanOptions = await mgrApi.get(
      `/manager/liroam/catalog/listing/plans?cardProductId=${job.product.id}&${queryParam}&form=${job.form}`,
    );
    const boundSkus = (currentPlanOptions || []).filter((p) => p.bound).map((p) => ({ offeringId: p.offeringId, form: job.form }));
    const unbound = filterUnboundPlans(planChoices, boundSkus, job.form);
    skippedBoundSkus += planChoices.length - unbound.length;
    if (!unbound.length) continue;

    const copy = buildGoodsCopy({
      destinationName: job.destinationName,
      isGroup: job.isGroup,
      form: job.form,
      skuKind: job.kind === 'TOP_UP' ? 'TOP_UP' : 'NEW_CARD',
      hasVoiceSms: job.hasVoiceSms,
      kycBlocked: job.kycGateOverride === 'BLOCK_DELIVERY',
    });
    const targetTag = job.regionId != null ? `R:${job.targetCode}` : `G:${job.targetCode}`;
    const requestKey = deterministicRequestKey(
      'seedcat',
      job.supplier.code,
      job.product.id,
      targetTag,
      job.form,
      job.kind,
      unbound.map((u) => u.offeringId),
    );

    const listed = await mgrApi.post('/manager/liroam/catalog/listing', {
      requestKey,
      supplierId: job.supplier.id,
      cardProductId: job.product.id,
      regionId: job.regionId,
      regionGroupId: job.regionGroupId,
      form: job.form,
      plans: unbound.map((u) => ({ offeringId: u.offeringId, priceFen: u.priceFen })),
      goodsName: copy.goodsName,
      categoryPath,
      sellingPoint: copy.sellingPoint,
      intro: copy.intro,
      images: [],
      freightTemplateId: job.form === 'PHYSICAL' ? freightTemplateId : null,
      listNow: opts.mode === 'LISTED',
    });

    if (job.kycGateOverride) {
      for (const s of listed.skus || []) {
        await mgrApi.put(`/manager/liroam/catalog/skus/${s.skuBindingId}/gates`, {
          kycGateMode: job.kycGateOverride,
          numberedGate: false,
        });
      }
    }
    publishedGoods += 1;
    publishedSkus += (listed.skus || []).length;
  }

  // 幂等下架早期名称带 HTML 实体转义（如 &#43;）的残留 SKU，并确保语音短信漫游卡不误挂 numberedGate
  const allSkus = await mgrApi.get('/manager/liroam/catalog/skus');
  for (const s of allSkus || []) {
    if (s.listingState === 'LISTED' && /&#\d+;|&amp;/.test(String(s.planName || ''))) {
      await mgrApi.post(`/manager/liroam/catalog/skus/${s.id}/delist`);
    } else if (s.cardProductName === '45407' && s.numberedGate) {
      await mgrApi.put(`/manager/liroam/catalog/skus/${s.id}/gates`, {
        kycGateMode: s.kycGateMode || 'NONE',
        numberedGate: false,
      });
    }
  }

  flushGoodsRedisCache();

  // 校验买家侧六大洲覆盖结果
  const destRes = await fetch(`${config.buyerApiUrl}/buyer/liroam/destinations`);
  const destJson = await destRes.json();
  const destinations = destJson.result || [];
  const byContinent = {};
  for (const d of destinations) {
    const key = d.kind === 'GLOBAL' ? '全球' : (d.continent || '未分类');
    byContinent[key] = (byContinent[key] || 0) + 1;
  }

  const summary = {
    mode: opts.mode,
    supplierPrimary: suppliers.primary.code,
    supplierPool: suppliers.pool.code,
    fxHkdToCny,
    createdOfferings,
    publishedGoods,
    publishedSkus,
    skippedBoundSkus,
    totalOnSaleDestinations: destinations.length,
    byContinent,
  };
  console.log('\n[seed-catalog] 白牌货架种子执行完毕：');
  console.log(JSON.stringify(summary, null, 2));
  return summary;
}

const isDirectRun = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isDirectRun) {
  runSeedCatalog().catch((err) => {
    console.error(`[seed-catalog] 失败：${err.message}`);
    process.exitCode = 1;
  });
}
