// 目的地与套餐（计划 K3，匿名可读）：接口与页面展示口径的唯一出处；金额为分，不含任何供应商字段
import type { BuyerApi } from '~/utils/buyer-api'
import { formatPrice } from '~/utils/money'

export type DestinationKind = 'COUNTRY' | 'REGION_GROUP' | 'GLOBAL'
export type PlanForm = 'ESIM' | 'PHYSICAL' | 'SOFT'

export interface Destination {
  code: string
  nameZh: string
  nameEn: string | null
  aliases: string[]
  kind: DestinationKind
  /** 资费表「区域」列（亚洲、欧洲、美洲、大洋洲、中东、非洲） */
  continent: string | null
  fromPriceFen: number
  planCount: number
  hot: boolean
  /** 区域组成员数（K3 可选字段，WS10 补齐前可能缺省） */
  regionCount?: number
  /** 多国 / 全球目的地按热门度排序的中文成员名称列表；单国为空数组或缺省 */
  coveredRegions?: string[]
}

export interface Plan {
  skuId: string
  goodsId: string
  title: string
  days: number
  /** 不限流量为 null */
  dataBytes: number | null
  unlimited: boolean
  form: PlanForm
  voice: boolean
  sms: boolean
  kycRequired: boolean
  hasNumber: boolean
  priceFen: number
  networks: string[]
  usageRegionNote: string
}

/** 覆盖该国家 / 地区的区域组或全球套餐（K3 regionPlans）：只在国家 / 地区页非空，先区域组后全球、同类按覆盖数升序 */
export interface RegionPlans {
  code: string
  nameZh: string
  nameEn: string | null
  kind: Exclude<DestinationKind, 'COUNTRY'>
  regionCount: number
  coveredRegions?: string[]
  plans: Plan[]
}

export interface DestinationPlans {
  destination: Destination
  /** 只含绑在该目的地本身的套餐 */
  plans: Plan[]
  regionPlans: RegionPlans[]
}

/** 使用区域说明（/buyer/goods/liroam/usage-region）；fullText 是下单快照存的原文 */
export interface UsageRegion {
  headline: string
  regions: { code: string, name: string, continent: string | null, kycRequired: boolean, networks?: string[], note: string | null }[]
  fullText: string
}

export const listDestinations = (api: BuyerApi, q?: string) =>
  api.get<Destination[]>('/buyer/liroam/destinations', { query: { q: q?.trim() || undefined } })

export const destinationPlans = (api: BuyerApi, code: string) =>
  api.get<DestinationPlans>(`/buyer/liroam/destinations/${encodeURIComponent(code)}/plans`)

export const usageRegion = (api: BuyerApi, skuId: string) =>
  api.get<UsageRegion | null>('/buyer/goods/liroam/usage-region', { query: { skuId } })

// ---- 首页与全部目的地 ----

export const hotDestinations = (list: Destination[]) => list.filter((d) => d.kind === 'COUNTRY' && d.hot)

export const multiDestinations = (list: Destination[]) => list.filter((d) => d.kind !== 'COUNTRY')

export const destinationFrom = (d: Destination) => `${formatPrice(d.fromPriceFen)} 起`

export const regionCoverText = (regionCount: number) => `覆盖 ${regionCount} 个国家和地区`

/** 目的地圆标文字：国家用两字母代码，多国与全球取代码前两位 */
export const destinationBadge = (d: Pick<Destination, 'code'>) => d.code.slice(0, 2).toUpperCase()

export const CONTINENT_FILTERS = ['亚洲', '欧洲', '美洲', '大洋洲', '中东与非洲'] as const
const CONTINENT_ORDER = [...CONTINENT_FILTERS, '其它'] as const
const CONTINENT_LABEL: Record<string, string> = { 中东: '中东与非洲', 非洲: '中东与非洲' }

export const continentLabel = (continent: string | null) =>
  !continent ? '其它' : CONTINENT_LABEL[continent] ?? (CONTINENT_ORDER.includes(continent as never) ? continent : '其它')

/** 按洲分组，只出有目的地的洲，顺序固定 */
export function continentGroups(list: Destination[]): { label: string, items: Destination[] }[] {
  return CONTINENT_ORDER
    .map((label) => ({ label, items: list.filter((d) => continentLabel(d.continent) === label) }))
    .filter((g) => g.items.length > 0)
}

/** 全部目的地第二层大洲筛选选项：固定给出五大洲，数据中存在「其它」分组时追加「其它」 */
export function continentFilterOptions(groups: { label: string, items: Destination[] }[]): string[] {
  return groups.some((g) => g.label === '其它') ? [...CONTINENT_FILTERS, '其它'] : [...CONTINENT_FILTERS]
}

/** 搜索结果里多国与全球的副文：命中国家时写「含{第一个命中的国家}」 */
export function coverHint(results: Destination[]): string | null {
  const country = results.find((d) => d.kind === 'COUNTRY')
  return country ? `含${country.nameZh}` : null
}

// ---- 目的地页与套餐 ----

const GB = 1024 ** 3
const MB = 1024 ** 2
const trim = (n: number) => String(Number(n.toFixed(2)))

export function planData(plan: Plan): { value: string, unit: string } {
  if (plan.unlimited || plan.dataBytes === null) return { value: '不限', unit: '流量' }
  if (plan.dataBytes < GB) return { value: trim(plan.dataBytes / MB), unit: 'MB' }
  return { value: trim(plan.dataBytes / GB), unit: 'GB' }
}

export const planDataText = (plan: Plan) => {
  const { value, unit } = planData(plan)
  return plan.unlimited ? '不限流量' : `${value}${unit}`
}

export const FORM_LABEL: Record<PlanForm, string> = { ESIM: 'eSIM', PHYSICAL: '实体卡', SOFT: '软卡' }

export const planHasTalk = (plan: Plan) => plan.voice || plan.sms

export function planTags(plan: Plan): string[] {
  return [FORM_LABEL[plan.form], ...(planHasTalk(plan) ? ['含通话短信'] : []), ...(plan.kycRequired ? ['需实名'] : [])]
}

export function planDetailBadges(plan: Plan): string[] {
  return [FORM_LABEL[plan.form], planHasTalk(plan) ? '含通话短信' : '仅数据', plan.kycRequired ? '需实名' : '免实名']
}

/** 清洗单条运营商名称：剥离批发侧 (& ALL) / (&ALL) 内部后缀与首尾分隔符，规范化括号空白 */
export function cleanCarrierName(raw: string): string {
  const s = raw
    .replace(/\(\s*&\s*all\s*\)/gi, ' ')
    .replace(/(?:^|\s+)&\s*all(?=\s|$)/gi, ' ')
    .replace(/\(\s*\)/g, ' ')
    .replace(/\(\s*([^()]+?)\s*\)/g, '($1)')
    .replace(/([A-Za-z0-9\u4e00-\u9fff])\(/g, '$1 (')
    .replace(/^[\s/,;]+|[\s/,;]+$/g, '')
    .replace(/\s+/g, ' ')
    .trim()
  return s === '-' ? '' : s
}

const countUpper = (s: string) => [...s].filter((ch) => ch >= 'A' && ch <= 'Z').length

/** 清洗并按大小写不敏感去重运营商列表（保持首次出现顺序，大小写冲突时保留大写更完整的名称） */
export function cleanCarrierList(networks: string[]): string[] {
  const indexByLower = new Map<string, number>()
  const out: string[] = []
  for (const raw of networks) {
    const cleaned = cleanCarrierName(raw)
    if (!cleaned) continue
    const key = cleaned.toLowerCase()
    const idx = indexByLower.get(key)
    if (idx === undefined) {
      indexByLower.set(key, out.length)
      out.push(cleaned)
    }
    else if (countUpper(cleaned) > countUpper(out[idx]!)) {
      out[idx] = cleaned
    }
  }
  return out
}

/** 单国运营商展示摘要：不超过 maxShown 家原样用斜杠连接，超出收敛为「前 N 家 等 M 家当地网络」 */
export function formatCarrierSummary(networks: string[], maxShown = 3): string {
  const list = cleanCarrierList(networks)
  if (!list.length) return ''
  if (list.length <= maxShown) return list.join(' / ')
  return `${list.slice(0, maxShown).join(' / ')} 等 ${list.length} 家当地网络`
}

export type DestinationScopeTarget = Pick<Destination, 'kind' | 'nameZh'> & {
  regionCount?: number
  coveredRegions?: string[]
}

/** 多国 / 全球目的地中文覆盖地区摘要（≤5 个全列，>5 个列前 maxPreview 个加「等 N 个国家和地区」，消除「通用可用」叠词） */
export function formatCoveredRegions(d: DestinationScopeTarget, maxPreview = 4): string {
  const names = (d.coveredRegions ?? []).map((n) => n.trim()).filter(Boolean)
  const total = d.regionCount && d.regionCount > 0 ? d.regionCount : names.length
  if (names.length > 0) {
    if (total <= 5 && names.length >= total) return `覆盖${names.slice(0, total).join('、')}`
    return `覆盖${names.slice(0, maxPreview).join('、')}等 ${total} 个国家和地区`
  }
  if (total > 0) return regionCoverText(total)
  const base = d.nameZh.replace(/通用$/, '').trim() || d.nameZh
  return `${base}可用`
}

/** 套餐列表卡片底栏单行/两行适用说明：多国展示中文覆盖摘要与自动择优，单国展示收敛后当地网络 */
export function planCardCaption(plan: Pick<Plan, 'networks'>, target: DestinationScopeTarget): string {
  if (target.kind === 'COUNTRY') {
    return formatCarrierSummary(plan.networks, 3) || '当地 4G / 5G 网络'
  }
  return `${formatCoveredRegions(target, 3)}，当地 4G/5G 自动择优`
}

/** 目的地页标题与描述（title / description 口径见 brand-copy「新买家站」） */
export function destinationTitle(d: Destination) {
  return `${d.nameZh} eSIM 与流量卡`
}

export function destinationSubtitle(d: Destination, networks: string[]) {
  const priceText = `${d.planCount} 款套餐 ${formatPrice(d.fromPriceFen)} 起`
  if (d.kind === 'COUNTRY') {
    const carrierSummary = formatCarrierSummary(networks, 3)
    return [`${d.nameZh}全境可用`, ...(carrierSummary ? [carrierSummary] : []), priceText].join('，')
  }
  return [formatCoveredRegions(d, 4), priceText].join('，')
}

/** 目的地下全部套餐的网络（清洗去重，保持首次出现顺序） */
export const destinationNetworks = (plans: Plan[]) => cleanCarrierList(plans.flatMap((p) => p.networks))
