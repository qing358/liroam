// K3 目的地聚合接口的测试替身（计划 §4 K3 字段原样）；单测与 SSR 测试的假 buyer-api 共用
import type { Destination, DestinationPlans, Plan, RegionPlans } from '../../app/services/destinations'

const GB = 1024 ** 3

export const destinations: Destination[] = [
  { code: 'JP', nameZh: '日本', nameEn: 'Japan', aliases: ['riben'], kind: 'COUNTRY', continent: '亚洲', fromPriceFen: 1900, planCount: 4, regionCount: 1, hot: true },
  { code: 'KR', nameZh: '韩国', nameEn: 'Korea', aliases: [], kind: 'COUNTRY', continent: '亚洲', fromPriceFen: 1700, planCount: 2, hot: true },
  { code: 'GB', nameZh: '英国', nameEn: 'United Kingdom', aliases: [], kind: 'COUNTRY', continent: '欧洲', fromPriceFen: 2500, planCount: 1, hot: false },
  { code: 'EG', nameZh: '埃及', nameEn: 'Egypt', aliases: [], kind: 'COUNTRY', continent: '非洲', fromPriceFen: 3000, planCount: 1, hot: false },
  { code: 'AE', nameZh: '阿联酋', nameEn: 'United Arab Emirates', aliases: [], kind: 'COUNTRY', continent: '中东', fromPriceFen: 3500, planCount: 1, hot: false },
  { code: 'EU33', nameZh: '欧洲多国', nameEn: 'Europe', aliases: [], kind: 'REGION_GROUP', continent: '欧洲', fromPriceFen: 3900, planCount: 3, hot: true },
  { code: 'AS14', nameZh: '亚洲多国', nameEn: 'Asia', aliases: [], kind: 'REGION_GROUP', continent: '亚洲', fromPriceFen: 2900, planCount: 2, hot: false, regionCount: 14 },
  { code: 'GLOBAL', nameZh: '全球通用', nameEn: 'Global', aliases: [], kind: 'GLOBAL', continent: null, fromPriceFen: 5900, planCount: 1, hot: false },
]

const plan = (p: Partial<Plan> & Pick<Plan, 'skuId' | 'days' | 'priceFen'>): Plan => ({
  goodsId: `g-${p.skuId}`,
  title: `日本 eSIM ${p.days} 天`,
  dataBytes: 5 * GB,
  unlimited: false,
  form: 'ESIM',
  voice: false,
  sms: false,
  kycRequired: false,
  hasNumber: false,
  networks: ['4G', '5G'],
  usageRegionNote: '适用于日本（共 1 个国家/地区）',
  ...p,
})

export const japanPlans: DestinationPlans = {
  destination: destinations[0]!,
  plans: [
    plan({ skuId: '1001', title: '日本 eSIM 3 天 1GB', days: 3, dataBytes: GB, priceFen: 1900 }),
    plan({ skuId: '1002', title: '日本 eSIM 7 天 5GB', days: 7, priceFen: 3900 }),
    plan({ skuId: '1003', title: '日本 eSIM 7 天不限流量', days: 7, dataBytes: null, unlimited: true, priceFen: 6900 }),
    plan({ skuId: '1004', title: '日本实体卡 30 天 20GB', days: 30, dataBytes: 20 * GB, form: 'PHYSICAL', voice: true, sms: true, kycRequired: true, hasNumber: true, priceFen: 9950 }),
  ],
  regionPlans: [
    {
      code: 'AS14', nameZh: '亚洲多国', nameEn: 'Asia', kind: 'REGION_GROUP', regionCount: 14,
      plans: [
        plan({ skuId: '2001', title: '亚洲多国 eSIM 7 天 3GB', days: 7, dataBytes: 3 * GB, priceFen: 2900, usageRegionNote: '适用于亚洲 14 个国家/地区' }),
        plan({ skuId: '2002', title: '亚洲多国 eSIM 15 天 10GB', days: 15, dataBytes: 10 * GB, priceFen: 5900, usageRegionNote: '适用于亚洲 14 个国家/地区' }),
      ],
    },
    {
      code: 'GLOBAL', nameZh: '全球通用', nameEn: 'Global', kind: 'GLOBAL', regionCount: 120,
      plans: [plan({ skuId: '3001', title: '全球通用 eSIM 30 天不限流量', days: 30, dataBytes: null, unlimited: true, priceFen: 12900, usageRegionNote: '适用于全球 120 个国家/地区' })],
    },
  ] satisfies RegionPlans[],
}

/** 国家页但没有覆盖它的多国套餐：regionPlans 为空数组 */
export const koreaPlans: DestinationPlans = {
  destination: destinations[1]!,
  plans: [plan({ skuId: '1101', title: '韩国 eSIM 5 天 3GB', days: 5, dataBytes: 3 * GB, priceFen: 1700, usageRegionNote: '适用于韩国（共 1 个国家/地区）' })],
  regionPlans: [],
}

export const usageRegion = {
  headline: '适用于日本（共 1 个国家/地区）',
  regions: [{ code: 'JP', name: '日本', continent: '亚洲', kycRequired: false, note: null }],
  fullText: '可在日本全境使用，包括北海道、冲绳等离岛。',
}

/** 多国目的地夹具（模拟真实 ASIA12：名称带「通用」、含中文成员列表与未清洗/已清洗多国运营商） */
export const asia12Destination: Destination = {
  code: 'ASIA12',
  nameZh: '亚洲 12 地通用',
  nameEn: 'Asia 12',
  aliases: ['亚洲通用'],
  kind: 'REGION_GROUP',
  continent: '亚洲',
  fromPriceFen: 6490,
  planCount: 2,
  regionCount: 12,
  hot: false,
  coveredRegions: ['日本', '韩国', '泰国', '新加坡', '马来西亚', '越南', '印度尼西亚', '菲律宾', '香港', '澳门', '台湾', '柬埔寨'],
}

export const asia12Plans: DestinationPlans = {
  destination: asia12Destination,
  plans: [
    plan({
      skuId: '5001',
      title: '亚洲 12 地通用 eSIM 5 天 5GB',
      days: 5,
      dataBytes: 5 * GB,
      priceFen: 6490,
      networks: ['CelcomDigi', 'China Mobile HK', 'Chunghwa', 'CTM', 'Globe', 'KDDI', 'LG Uplus', 'SingTel', 'SK Telecom', 'SoftBank', 'TRUE (DTAC)', 'Viettel', 'XL (Excelcom)'],
      usageRegionNote: '适用于日本、韩国、泰国等（共 12 个国家/地区）；香港、台湾需实名认证',
    }),
    plan({
      skuId: '5002',
      title: '亚洲 12 地通用 eSIM 7 天 10GB',
      days: 7,
      dataBytes: 10 * GB,
      priceFen: 8990,
      networks: ['CelcomDigi', 'CTM', 'KDDI', 'LG Uplus', 'SingTel', 'SoftBank', 'TRUE (DTAC)'],
      usageRegionNote: '适用于日本、韩国、泰国等（共 12 个国家/地区）；香港、台湾需实名认证',
    }),
  ],
  regionPlans: [],
}

export const asia12UsageRegion = {
  headline: '适用于日本、韩国、泰国等（共 12 个国家/地区）；香港、台湾需实名认证',
  regions: [
    { code: 'JP', name: '日本', continent: '亚洲', kycRequired: false, networks: ['KDDI', 'SoftBank'], note: null },
    { code: 'KR', name: '韩国', continent: '亚洲', kycRequired: false, networks: ['LG Uplus', 'SK Telecom'], note: null },
    { code: 'TH', name: '泰国', continent: '亚洲', kycRequired: false, networks: ['TRUE (DTAC)'], note: null },
    { code: 'SG', name: '新加坡', continent: '亚洲', kycRequired: false, networks: ['SingTel'], note: null },
    { code: 'HK', name: '香港', continent: '亚洲', kycRequired: true, networks: ['China Mobile HK'], note: '需实名认证' },
  ],
  fullText: '适用国家/地区：日本、韩国、泰国、新加坡、香港\n需实名认证：香港',
}

/** 多国通用套餐很多的国家页（只能直达 /esim/many，不在目的地列表里）：验证折叠 */
export const manyPlans: DestinationPlans = {
  destination: { code: 'MANY', nameZh: '多套餐国', nameEn: null, aliases: [], kind: 'COUNTRY', continent: '亚洲', fromPriceFen: 1000, planCount: 1, hot: false },
  plans: [plan({ skuId: '4000', title: '多套餐国 eSIM 7 天 5GB', days: 7, priceFen: 1000 })],
  regionPlans: [
    {
      code: 'AS14', nameZh: '亚洲多国', nameEn: 'Asia', kind: 'REGION_GROUP', regionCount: 14,
      plans: [1, 2, 3, 4, 5].map((n) => plan({ skuId: `400${n}`, title: `亚洲多国 eSIM ${n} 天`, days: n, priceFen: 2000 + n * 100 })),
    },
  ],
}
