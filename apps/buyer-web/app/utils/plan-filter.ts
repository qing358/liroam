// 目的地页套餐的筛选、排序与 URL 往返：唯一口径。页面只存 URL query，条件由这里解析与写回，
// 服务端首屏与浏览器里的筛选读同一份。组内是「或」，组间是「且」；多国通用套餐按同一条件处理。
import { FORM_LABEL, planHasTalk, type Plan, type PlanForm, type RegionPlans } from '~/services/destinations'

const GB = 1024 ** 3

export type PlanSort = 'default' | 'price' | 'price-desc' | 'days' | 'days-desc' | 'data' | 'data-desc'
export type PlanFeature = 'VOICE' | 'NO_KYC' | 'UNLIMITED'
export type PlanGroup = 'form' | 'days' | 'data' | 'feat'

export interface PlanSelection {
  forms: PlanForm[]
  /** 天数档：`7` 单日、`4-7` 区间、`31+` 超过 30 天 */
  days: string[]
  /** 流量档：上界 GB，`20+` 为 20GB 以上；不限流量不落档 */
  data: string[]
  features: PlanFeature[]
  sort: PlanSort
}

export const EMPTY_SELECTION: PlanSelection = { forms: [], days: [], data: [], features: [], sort: 'default' }

export interface FacetOption<K extends string = string> {
  key: K
  label: string
}

export interface SelectionChip {
  group: PlanGroup
  key: string
  label: string
}

// ---- 词表 ----

const FORMS: { key: PlanForm, token: string }[] = [
  { key: 'ESIM', token: 'esim' },
  { key: 'PHYSICAL', token: 'physical' },
  { key: 'SOFT', token: 'soft' },
]

const FEATURES: { key: PlanFeature, token: string, label: string, test: (p: Plan) => boolean }[] = [
  { key: 'VOICE', token: 'voice', label: '含通话短信', test: planHasTalk },
  { key: 'NO_KYC', token: 'nokyc', label: '免实名', test: (p) => !p.kycRequired },
  { key: 'UNLIMITED', token: 'unlimited', label: '不限流量', test: (p) => p.unlimited },
]

/** 上界含、下界不含 */
const DATA_TIERS: { key: string, label: string, min: number, max: number }[] = [
  { key: '1', label: '1GB 以内', min: -Infinity, max: 1 },
  { key: '3', label: '1 至 3GB', min: 1, max: 3 },
  { key: '10', label: '3 至 10GB', min: 3, max: 10 },
  { key: '20', label: '10 至 20GB', min: 10, max: 20 },
  { key: '20+', label: '20GB 以上', min: 20, max: Infinity },
]

export const SORT_OPTIONS: FacetOption<PlanSort>[] = [
  { key: 'default', label: '综合' },
  { key: 'price', label: '价格从低到高' },
  { key: 'price-desc', label: '价格从高到低' },
  { key: 'days', label: '天数从短到长' },
  { key: 'days-desc', label: '天数从长到短' },
  { key: 'data', label: '流量从少到多' },
  { key: 'data-desc', label: '流量从多到少' },
]

export const SORT_FIELDS = [
  { field: 'price', label: '价格' },
  { field: 'days', label: '天数' },
  { field: 'data', label: '流量' },
] as const

type SortField = (typeof SORT_FIELDS)[number]['field']

/** 排序条上点一个字段：不在该字段上先升序，已在该字段上升降切换 */
export function toggleSort(current: PlanSort, field: SortField): PlanSort {
  return current === field ? `${field}-desc` : field
}

/** 当前排序落在哪个字段、是否降序；综合没有字段 */
export function sortState(sort: PlanSort): { field: SortField | null, desc: boolean } {
  if (sort === 'default') return { field: null, desc: false }
  return { field: sort.replace('-desc', '') as SortField, desc: sort.endsWith('-desc') }
}

// ---- 天数档 ----

const DAY_RANGES: [number, number][] = [[1, 3], [4, 7], [8, 15], [16, 30], [31, Infinity]]

function parseDays(token: string): { key: string, min: number, max: number } | null {
  const one = /^(\d+)$/.exec(token)
  if (one) {
    const d = Number(one[1])
    return { key: `${d}`, min: d, max: d }
  }
  const range = /^(\d+)-(\d+)$/.exec(token)
  if (range && Number(range[1]) <= Number(range[2])) return { key: `${Number(range[1])}-${Number(range[2])}`, min: Number(range[1]), max: Number(range[2]) }
  const open = /^(\d+)\+$/.exec(token)
  if (open) return { key: `${Number(open[1])}+`, min: Number(open[1]), max: Infinity }
  return null
}

function dayLabel({ min, max }: { min: number, max: number }) {
  if (max === Infinity) return `${min - 1} 天以上`
  return min === max ? `${min} 天` : `${min} 至 ${max} 天`
}

/** 天数档按在售天数生成：不多于 5 种逐个列出，否则按区间合并，只出有套餐的区间 */
export function dayOptions(plans: Plan[]): (FacetOption & { min: number, max: number })[] {
  const days = [...new Set(plans.map((p) => p.days))].sort((a, b) => a - b)
  const ranges: [number, number][] = days.length <= 5
    ? days.map((d) => [d, d])
    : DAY_RANGES.filter(([min, max]) => days.some((d) => d >= min && d <= max))
  return ranges.map(([min, max]) => ({ key: max === Infinity ? `${min}+` : min === max ? `${min}` : `${min}-${max}`, label: dayLabel({ min, max }), min, max }))
}

// ---- URL query ----

export const PLAN_QUERY_KEYS = ['form', 'days', 'data', 'feat', 'sort'] as const

/** vue-router 的 query 值可能是字符串、数组或 null */
function tokens(raw: unknown): string[] {
  const list = Array.isArray(raw) ? raw : [raw]
  return list.flatMap((v) => (typeof v === 'string' ? v.split(',') : [])).map((t) => t.trim().toLowerCase()).filter(Boolean)
}

const pickInOrder = <T extends { key: string }>(vocab: T[], wanted: Set<string>, tokenOf: (v: T) => string) =>
  vocab.filter((v) => wanted.has(tokenOf(v))).map((v) => v.key)

export function parsePlanQuery(query: Record<string, unknown>): PlanSelection {
  const forms = new Set(tokens(query.form))
  const feats = new Set(tokens(query.feat))
  const data = new Set(tokens(query.data))
  const days = tokens(query.days)
    .map(parseDays)
    .filter((d): d is NonNullable<typeof d> => d !== null)
    .sort((a, b) => a.min - b.min || a.max - b.max)
    .map((d) => d.key)
  const sort = tokens(Array.isArray(query.sort) ? query.sort[0] : query.sort)[0]
  return {
    forms: pickInOrder(FORMS, forms, (f) => f.token) as PlanForm[],
    days: [...new Set(days)],
    data: pickInOrder(DATA_TIERS, data, (t) => t.key),
    features: pickInOrder(FEATURES, feats, (f) => f.token) as PlanFeature[],
    sort: SORT_OPTIONS.some((o) => o.key === sort) ? sort as PlanSort : 'default',
  }
}

export function planQuery(sel: PlanSelection): Record<string, string> {
  const out: Record<string, string> = {}
  if (sel.forms.length) out.form = sel.forms.map((k) => FORMS.find((f) => f.key === k)!.token).join(',')
  if (sel.days.length) out.days = sel.days.join(',')
  if (sel.data.length) out.data = sel.data.join(',')
  if (sel.features.length) out.feat = sel.features.map((k) => FEATURES.find((f) => f.key === k)!.token).join(',')
  if (sel.sort !== 'default') out.sort = sel.sort
  return out
}

/** 把条件写进当前 query：只换自己的键，别的参数原样保留 */
export function mergeQuery(query: Record<string, unknown>, sel: PlanSelection): Record<string, unknown> {
  const rest = Object.fromEntries(Object.entries(query).filter(([k]) => !(PLAN_QUERY_KEYS as readonly string[]).includes(k)))
  return { ...rest, ...planQuery(sel) }
}

// ---- 筛选与排序 ----

const gbOf = (p: Plan) => (p.unlimited || p.dataBytes === null ? null : p.dataBytes / GB)

const inTier = (p: Plan, tier: { min: number, max: number }) => {
  const gb = gbOf(p)
  return gb !== null && gb > tier.min && gb <= tier.max
}

export function filterPlans(plans: Plan[], sel: PlanSelection): Plan[] {
  const dayRanges = sel.days.map((d) => parseDays(d)).filter((d) => d !== null)
  const tiers = DATA_TIERS.filter((t) => sel.data.includes(t.key))
  const feats = FEATURES.filter((f) => sel.features.includes(f.key))
  return plans.filter((p) =>
    (!sel.forms.length || sel.forms.includes(p.form))
    && (!dayRanges.length || dayRanges.some((r) => p.days >= r.min && p.days <= r.max))
    && (!tiers.length || tiers.some((t) => inTier(p, t)))
    && feats.every((f) => f.test(p)))
}

const SORT_VALUE: Record<SortField, (p: Plan) => number> = {
  price: (p) => p.priceFen,
  days: (p) => p.days,
  data: (p) => gbOf(p) ?? Infinity,
}

/** 稳定排序：同值保持接口顺序（降序也一样） */
export function sortPlans(plans: Plan[], sort: PlanSort): Plan[] {
  const { field, desc } = sortState(sort)
  if (!field) return [...plans]
  const value = SORT_VALUE[field]
  const sign = desc ? -1 : 1
  return plans
    .map((p, i) => ({ p, i }))
    .sort((a, b) => {
      const x = value(a.p)
      const y = value(b.p)
      return (x === y ? 0 : x < y ? -1 : 1) * sign || a.i - b.i
    })
    .map((e) => e.p)
}

export const viewPlans = (plans: Plan[], sel: PlanSelection): Plan[] => sortPlans(filterPlans(plans, sel), sel.sort)

/** 多国通用套餐按组套用同一条件，筛完为空的组不出现，组顺序不变 */
export const viewRegionPlans = (groups: RegionPlans[], sel: PlanSelection): RegionPlans[] =>
  groups.map((g) => ({ ...g, plans: viewPlans(g.plans, sel) })).filter((g) => g.plans.length > 0)

/** 折叠：按组顺序只留前 limit 条，hidden 是被折叠的条数 */
export function limitRegionPlans(groups: RegionPlans[], limit: number): { groups: RegionPlans[], hidden: number } {
  let left = limit
  const kept: RegionPlans[] = []
  for (const g of groups) {
    const plans = g.plans.slice(0, left)
    if (plans.length) kept.push({ ...g, plans })
    left -= plans.length
  }
  const total = groups.reduce((n, g) => n + g.plans.length, 0)
  return { groups: kept, hidden: total - (limit - left) }
}

// ---- 可选条件与已选条件 ----

export interface PlanFacets {
  forms: FacetOption<PlanForm>[]
  days: FacetOption[]
  data: FacetOption[]
  features: FacetOption<PlanFeature>[]
}

/** 可选条件只列有区分度的项：一组只有一种取值、或某特性全有全无时不出，免得点了没变化 */
export function planFacets(plans: Plan[]): PlanFacets {
  const forms = FORMS.filter((f) => plans.some((p) => p.form === f.key)).map((f) => ({ key: f.key, label: FORM_LABEL[f.key] }))
  const days = dayOptions(plans).map(({ key, label }) => ({ key, label }))
  const data = DATA_TIERS.filter((t) => plans.some((p) => inTier(p, t))).map(({ key, label }) => ({ key, label }))
  const features = FEATURES
    .filter((f) => {
      const n = plans.filter(f.test).length
      return n > 0 && n < plans.length
    })
    .map(({ key, label }) => ({ key, label }))
  return {
    forms: forms.length > 1 ? forms : [],
    days: days.length > 1 ? days : [],
    data: data.length > 1 ? data : [],
    features,
  }
}

export const hasFacets = (f: PlanFacets) => Boolean(f.forms.length || f.days.length || f.data.length || f.features.length)

/** 已选条件（排序不算），顺序与筛选栏一致 */
export function selectionChips(sel: PlanSelection): SelectionChip[] {
  return [
    ...sel.forms.map((key) => ({ group: 'form' as const, key, label: FORM_LABEL[key] })),
    ...sel.days.map((key) => ({ group: 'days' as const, key, label: dayLabel(parseDays(key)!) })),
    ...sel.data.map((key) => ({ group: 'data' as const, key, label: DATA_TIERS.find((t) => t.key === key)!.label })),
    ...sel.features.map((key) => ({ group: 'feat' as const, key, label: FEATURES.find((f) => f.key === key)!.label })),
  ]
}

export function withoutChip(sel: PlanSelection, chip: Pick<SelectionChip, 'group' | 'key'>): PlanSelection {
  const drop = <T extends string>(list: T[]) => list.filter((k) => k !== chip.key)
  return {
    ...sel,
    forms: chip.group === 'form' ? drop(sel.forms) : sel.forms,
    days: chip.group === 'days' ? drop(sel.days) : sel.days,
    data: chip.group === 'data' ? drop(sel.data) : sel.data,
    features: chip.group === 'feat' ? drop(sel.features) : sel.features,
  }
}

/** 切换一个选项的选中状态；写进 URL 后由 parsePlanQuery 统一成固定顺序 */
export function toggleOption(sel: PlanSelection, group: PlanGroup, key: string): PlanSelection {
  if (selectionChips(sel).some((c) => c.group === group && c.key === key)) return withoutChip(sel, { group, key })
  return {
    ...sel,
    forms: group === 'form' ? [...sel.forms, key as PlanForm] : sel.forms,
    days: group === 'days' ? [...sel.days, key] : sel.days,
    data: group === 'data' ? [...sel.data, key] : sel.data,
    features: group === 'feat' ? [...sel.features, key as PlanFeature] : sel.features,
  }
}
