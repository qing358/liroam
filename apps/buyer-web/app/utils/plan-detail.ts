// 套餐详情页的纯函数与说明文案：同目的地规格切换、适用范围一行、使用区域说明分行、使用须知与售后。
// 套餐字段与金额取 services/destinations（K3），使用区域说明正文取接口 fullText（供应商码由服务端清洗），这里不重算。
import {
  cleanCarrierList,
  formatCarrierSummary,
  formatCoveredRegions,
  planDataText,
  type Destination,
  type DestinationScopeTarget,
  type Plan,
  type UsageRegion,
} from '~/services/destinations'
import { HELP_CATEGORY, categoryPath } from '~/services/help'
import { planPath } from '~/utils/seo'

export interface PlanOption {
  skuId: string
  label: string
  priceFen: number
  to: string
  current: boolean
}

export interface RegionCarrierItem {
  code: string
  name: string
  networksText: string
}

/** 同目的地同形态的全部规格：天数升序，同天数按流量升序（不限流量最后），再按价格 */
export function planSiblings(plans: Plan[], current: Plan, code: string): PlanOption[] {
  const data = (p: Plan) => (p.unlimited || p.dataBytes === null ? Infinity : p.dataBytes)
  return plans
    .filter((p) => p.form === current.form)
    .sort((a, b) => a.days - b.days || (data(a) === data(b) ? 0 : data(a) < data(b) ? -1 : 1) || a.priceFen - b.priceFen)
    .map((p) => ({
      skuId: p.skuId,
      label: `${p.days} 天 ${planDataText(p)}`,
      priceFen: p.priceFen,
      to: planPath(code, p.skuId),
      current: p.skuId === current.skuId,
    }))
}

/** 购买框里的适用范围一行：单国写全境与收敛后当地网络；多国与全球写中文覆盖地区摘要与自动择优 */
export function planScopeText(d: DestinationScopeTarget, networks: string[]): string {
  if (d.kind === 'COUNTRY') {
    const carrierSummary = formatCarrierSummary(networks, 3)
    return [`${d.nameZh}全境可用`, ...(carrierSummary ? [carrierSummary] : [])].join('，')
  }
  return `${formatCoveredRegions(d, 4)}，当地 4G/5G 自动择优`
}

/** 详情页完整中文覆盖国家/地区列表：优先取按热门度排序的 coveredRegions，兜底取 usage.regions */
export function resolveCoveredRegionNames(
  destination: Pick<Destination, 'kind' | 'nameZh' | 'coveredRegions'>,
  usage: UsageRegion | null | undefined,
): string[] {
  const fromDest = (destination.coveredRegions ?? []).map((n) => n.trim()).filter(Boolean)
  if (destination.kind !== 'COUNTRY' && fromDest.length > 0) return fromDest
  const fromUsage = (usage?.regions ?? []).map((r) => r.name.trim()).filter(Boolean)
  if (fromUsage.length > 0) return [...new Set(fromUsage)]
  return destination.kind === 'COUNTRY' ? [destination.nameZh] : fromDest
}

/** 详情页「使用区域说明」内的各国合作运营商清单（均已清洗批发后缀） */
export function resolveRegionCarriers(
  destination: Pick<Destination, 'code' | 'kind' | 'nameZh' | 'coveredRegions'>,
  usage: UsageRegion | null | undefined,
  plan: Pick<Plan, 'networks'>,
): RegionCarrierItem[] {
  const order = resolveCoveredRegionNames(destination, usage)
  const rank = new Map(order.map((name, idx) => [name, idx]))
  if (usage?.regions?.length) {
    const singleRegion = usage.regions.length === 1
    const items = usage.regions
      .map((r) => {
        const cleaned = cleanCarrierList(r.networks?.length ? r.networks : (singleRegion ? plan.networks : []))
        return cleaned.length > 0 ? { code: r.code, name: r.name, networksText: cleaned.join(' / ') } : null
      })
      .filter((item): item is RegionCarrierItem => item !== null)
    if (items.length > 0) {
      return items.sort((a, b) => (rank.get(a.name) ?? Number.MAX_SAFE_INTEGER) - (rank.get(b.name) ?? Number.MAX_SAFE_INTEGER))
    }
  }
  const fallback = cleanCarrierList(plan.networks)
  if (!fallback.length) return []
  return [{
    code: destination.code,
    name: destination.kind === 'COUNTRY' ? destination.nameZh : '合作网络',
    networksText: fallback.join(' / '),
  }]
}

/** 使用区域说明正文按行拆开，并防御性剥离可能残留在旧缓存里的 (& ALL) 标记 */
export const usageLines = (text: string | null | undefined): string[] =>
  (text ?? '')
    .split('\n')
    .map((l) => l.replace(/\s*\(\s*&\s*all\s*\)/gi, '').trim())
    .filter(Boolean)

/** 使用须知里随形态变化的提醒 */
export const planNotes = (plan: Plan): string[] =>
  plan.form === 'PHYSICAL'
    ? ['实体卡需要寄送，请预留配送时间。']
    : ['出发前连上 Wi-Fi 安装，到达后开启这张卡的数据漫游即可上网。']

export const INSTALL_STEPS = [
  { title: '付款后获取激活码', text: '在支付结果页或我的卡查看二维码' },
  { title: '扫码或手动添加 eSIM', text: 'iPhone 与安卓手机均有分步指引' },
  { title: '落地开启数据漫游', text: '在我的卡随时查看剩余流量与到期时间' },
]

export const AFTERSALE_LINES = [
  '在我的卡选择整张卡或加包提交退款申请。',
  '审核通过后原路退回，到账时间以支付渠道为准。',
]

export const AFTERSALE_HELP = { label: '退款与售后说明', to: categoryPath(HELP_CATEGORY.refund) }

export const PLAN_SECTIONS = [
  { key: 'intro', title: '套餐说明' },
  { key: 'notice', title: '使用须知' },
  { key: 'after', title: '售后' },
] as const

export type PlanSectionKey = (typeof PLAN_SECTIONS)[number]['key']
