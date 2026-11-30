import { describe, expect, it } from 'vitest'
import {
  EMPTY_SELECTION,
  PLAN_QUERY_KEYS,
  dayOptions,
  limitRegionPlans,
  mergeQuery,
  parsePlanQuery,
  planFacets,
  planQuery,
  selectionChips,
  sortPlans,
  sortState,
  toggleOption,
  toggleSort,
  viewPlans,
  viewRegionPlans,
  withoutChip,
  type PlanSelection,
} from '../../app/utils/plan-filter'
import { japanPlans } from '../fixtures/k3'

const local = japanPlans.plans
const regions = japanPlans.regionPlans
const all = [...local, ...regions.flatMap((g) => g.plans)]
const ids = (plans: { skuId: string }[]) => plans.map((p) => p.skuId)
const sel = (patch: Partial<PlanSelection>): PlanSelection => ({ ...EMPTY_SELECTION, ...patch })

describe('筛选条件与 URL query 往返', () => {
  it('没有条件时 query 为空，解析空 query 得到空条件', () => {
    expect(planQuery(EMPTY_SELECTION)).toEqual({})
    expect(parsePlanQuery({})).toEqual(EMPTY_SELECTION)
  })

  it('各组写成逗号列表，综合排序不写', () => {
    expect(planQuery(sel({ forms: ['ESIM'], days: ['7'], sort: 'price' }))).toEqual({ form: 'esim', days: '7', sort: 'price' })
    expect(planQuery(sel({ forms: ['ESIM', 'PHYSICAL'], days: ['3', '7'], data: ['1', '10'], features: ['VOICE', 'NO_KYC'], sort: 'data-desc' })))
      .toEqual({ form: 'esim,physical', days: '3,7', data: '1,10', feat: 'voice,nokyc', sort: 'data-desc' })
  })

  it('方案示例 ?form=esim&days=7&sort=price 能解析', () => {
    expect(parsePlanQuery({ form: 'esim', days: '7', sort: 'price' })).toEqual(sel({ forms: ['ESIM'], days: ['7'], sort: 'price' }))
  })

  it('往返不变：写出再解析得到同一条件', () => {
    const full = sel({ forms: ['ESIM', 'PHYSICAL'], days: ['3', '4-7', '31+'], data: ['3', '20+'], features: ['UNLIMITED'], sort: 'days-desc' })
    expect(parsePlanQuery(planQuery(full))).toEqual(full)
  })

  it('不认识的值、重复与乱序被收敛：未知丢弃，重复去掉，按固定顺序', () => {
    expect(parsePlanQuery({ form: 'physical,esim,esim,tv', days: '7,x,3,7', data: '99,10,1', feat: 'nokyc,voice,zz', sort: 'cheap' }))
      .toEqual(sel({ forms: ['ESIM', 'PHYSICAL'], days: ['3', '7'], data: ['1', '10'], features: ['VOICE', 'NO_KYC'] }))
  })

  it('vue-router 的数组与空值写法也能解析', () => {
    expect(parsePlanQuery({ form: ['esim', 'physical'], days: null, sort: ['price', 'days'] }))
      .toEqual(sel({ forms: ['ESIM', 'PHYSICAL'], sort: 'price' }))
  })

  it('合并到当前 query：只换自己的键，其它参数保留，空条件把自己的键删掉', () => {
    expect(mergeQuery({ q: 'jp', form: 'esim', utm: 'a' }, sel({ days: ['7'] }))).toEqual({ q: 'jp', utm: 'a', days: '7' })
    expect(mergeQuery({ form: 'esim', days: '7', sort: 'price' }, EMPTY_SELECTION)).toEqual({})
    expect([...PLAN_QUERY_KEYS]).toEqual(['form', 'days', 'data', 'feat', 'sort'])
  })
})

describe('筛选：组内是或，组间是且', () => {
  it('没有条件时保持接口顺序', () => {
    expect(ids(viewPlans(local, EMPTY_SELECTION))).toEqual(['1001', '1002', '1003', '1004'])
  })

  it('形态：多选是或', () => {
    expect(ids(viewPlans(local, sel({ forms: ['ESIM'] })))).toEqual(['1001', '1002', '1003'])
    expect(ids(viewPlans(local, sel({ forms: ['PHYSICAL'] })))).toEqual(['1004'])
    expect(ids(viewPlans(local, sel({ forms: ['ESIM', 'PHYSICAL'] })))).toEqual(['1001', '1002', '1003', '1004'])
  })

  it('天数：单日、区间、开区间，多选是或', () => {
    expect(ids(viewPlans(all, sel({ days: ['7'] })))).toEqual(['1002', '1003', '2001'])
    expect(ids(viewPlans(all, sel({ days: ['3', '15'] })))).toEqual(['1001', '2002'])
    expect(ids(viewPlans(all, sel({ days: ['1-3'] })))).toEqual(['1001'])
    expect(ids(viewPlans(all, sel({ days: ['8-15'] })))).toEqual(['2002'])
    expect(ids(viewPlans(all, sel({ days: ['31+'] })))).toEqual([])
    expect(ids(viewPlans(all, sel({ days: ['16-30', '31+'] })))).toEqual(['1004', '3001'])
  })

  it('流量档：上界含，不限流量不落任何档', () => {
    expect(ids(viewPlans(all, sel({ data: ['1'] })))).toEqual(['1001'])
    expect(ids(viewPlans(all, sel({ data: ['3'] })))).toEqual(['2001'])
    expect(ids(viewPlans(all, sel({ data: ['10'] })))).toEqual(['1002', '2002'])
    expect(ids(viewPlans(all, sel({ data: ['20+'] })))).toEqual([])
    expect(ids(viewPlans(all, sel({ data: ['20'] })))).toEqual(['1004'])
    expect(ids(viewPlans(all, sel({ data: ['1', '20'] })))).toEqual(['1001', '1004'])
  })

  it('特性：含通话短信、免实名、不限流量，多选是且', () => {
    expect(ids(viewPlans(local, sel({ features: ['VOICE'] })))).toEqual(['1004'])
    expect(ids(viewPlans(local, sel({ features: ['NO_KYC'] })))).toEqual(['1001', '1002', '1003'])
    expect(ids(viewPlans(local, sel({ features: ['UNLIMITED'] })))).toEqual(['1003'])
    expect(ids(viewPlans(local, sel({ features: ['VOICE', 'NO_KYC'] })))).toEqual([])
  })

  it('组间且：天数加形态加特性同时生效', () => {
    expect(ids(viewPlans(local, sel({ days: ['7'], forms: ['ESIM'], features: ['UNLIMITED'] })))).toEqual(['1003'])
    expect(ids(viewPlans(local, sel({ days: ['30'], forms: ['ESIM'] })))).toEqual([])
  })

  it('空结果是空数组，不抛错', () => {
    expect(viewPlans(local, sel({ days: ['90'] }))).toEqual([])
    expect(viewPlans([], EMPTY_SELECTION)).toEqual([])
  })
})

describe('排序', () => {
  const order = (sort: PlanSelection['sort'], plans = all) => ids(sortPlans(plans, sort))

  it('综合保持接口顺序，不改原数组', () => {
    const copy = [...all]
    expect(order('default')).toEqual(ids(all))
    expect(all).toEqual(copy)
  })

  it('价格升降', () => {
    expect(order('price')).toEqual(['1001', '2001', '1002', '2002', '1003', '1004', '3001'])
    expect(order('price-desc')).toEqual(['3001', '1004', '1003', '2002', '1002', '2001', '1001'])
  })

  it('天数升降，同天数保持接口顺序', () => {
    expect(order('days')).toEqual(['1001', '1002', '1003', '2001', '2002', '1004', '3001'])
    expect(order('days-desc')).toEqual(['1004', '3001', '2002', '1002', '1003', '2001', '1001'])
  })

  it('流量升降，不限流量排最大', () => {
    expect(order('data')).toEqual(['1001', '2001', '1002', '2002', '1004', '1003', '3001'])
    expect(order('data-desc')).toEqual(['1003', '3001', '1004', '2002', '1002', '2001', '1001'])
  })

  it('先筛后排', () => {
    expect(ids(viewPlans(local, sel({ forms: ['ESIM'], sort: 'price-desc' })))).toEqual(['1003', '1002', '1001'])
  })
})

describe('多国通用套餐按同一条件处理', () => {
  const view = (s: PlanSelection) => viewRegionPlans(regions, s).map((g) => [g.code, ids(g.plans)])

  it('没有条件时保持组与套餐顺序', () => {
    expect(view(EMPTY_SELECTION)).toEqual([['AS14', ['2001', '2002']], ['GLOBAL', ['3001']]])
  })

  it('筛完为空的组不出现', () => {
    expect(view(sel({ features: ['UNLIMITED'] }))).toEqual([['GLOBAL', ['3001']]])
    expect(view(sel({ forms: ['PHYSICAL'] }))).toEqual([])
  })

  it('排序在组内，组顺序不变', () => {
    expect(view(sel({ sort: 'price-desc' }))).toEqual([['AS14', ['2002', '2001']], ['GLOBAL', ['3001']]])
  })

  it('折叠：先展示前 N 条（按组顺序），其余折叠，返回被折叠的条数', () => {
    const groups = viewRegionPlans(regions, EMPTY_SELECTION)
    const cut = limitRegionPlans(groups, 2)
    expect(cut.groups.map((g) => [g.code, ids(g.plans)])).toEqual([['AS14', ['2001', '2002']]])
    expect(cut.hidden).toBe(1)
    const full = limitRegionPlans(groups, 3)
    expect(full.groups.map((g) => ids(g.plans))).toEqual([['2001', '2002'], ['3001']])
    expect(full.hidden).toBe(0)
  })

  it('折叠把一组切成两截时，那组只留前几条', () => {
    const cut = limitRegionPlans(viewRegionPlans(regions, EMPTY_SELECTION), 1)
    expect(cut.groups.map((g) => [g.code, ids(g.plans)])).toEqual([['AS14', ['2001']]])
    expect(cut.hidden).toBe(2)
  })
})

describe('可选条件按在售数据生成', () => {
  it('天数：不多于 5 种逐个列出，否则按区间合并，只出有套餐的区间', () => {
    expect(dayOptions(all).map((o) => [o.key, o.label])).toEqual([['3', '3 天'], ['7', '7 天'], ['15', '15 天'], ['30', '30 天']])
    const many = [1, 2, 5, 7, 10, 15, 30, 90].map((days, i) => ({ ...local[0]!, skuId: String(i), days }))
    expect(dayOptions(many).map((o) => [o.key, o.label])).toEqual([
      ['1-3', '1 至 3 天'], ['4-7', '4 至 7 天'], ['8-15', '8 至 15 天'], ['16-30', '16 至 30 天'], ['31+', '30 天以上'],
    ])
  })

  it('各组只列有区分度的项：形态至少两种才出，特性全有或全无不出', () => {
    const facets = planFacets(all)
    expect(facets.forms.map((o) => o.key)).toEqual(['ESIM', 'PHYSICAL'])
    expect(facets.days.map((o) => o.key)).toEqual(['3', '7', '15', '30'])
    expect(facets.data.map((o) => [o.key, o.label])).toEqual([['1', '1GB 以内'], ['3', '1 至 3GB'], ['10', '3 至 10GB'], ['20', '10 至 20GB']])
    expect(facets.features.map((o) => o.key)).toEqual(['VOICE', 'NO_KYC', 'UNLIMITED'])
  })

  it('只有一种形态、一种天数时对应组为空；全是免实名时不出免实名', () => {
    const one = planFacets([local[1]!])
    expect(one.forms).toEqual([])
    expect(one.days).toEqual([])
    expect(one.data).toEqual([])
    expect(one.features).toEqual([])
    const esims = planFacets(local.slice(0, 3))
    expect(esims.forms).toEqual([])
    expect(esims.features.map((o) => o.key)).toEqual(['UNLIMITED'])
  })

  it('没有套餐时各组为空', () => {
    expect(planFacets([])).toEqual({ forms: [], days: [], data: [], features: [] })
  })
})

describe('已选条件', () => {
  it('按组顺序列出可清除的条件，带中文名', () => {
    const chips = selectionChips(sel({ forms: ['PHYSICAL'], days: ['4-7', '7', '31+'], data: ['3', '20+'], features: ['NO_KYC'], sort: 'price' }))
    expect(chips.map((c) => `${c.group}:${c.key}:${c.label}`)).toEqual([
      'form:PHYSICAL:实体卡',
      'days:4-7:4 至 7 天',
      'days:7:7 天',
      'days:31+:30 天以上',
      'data:3:1 至 3GB',
      'data:20+:20GB 以上',
      'feat:NO_KYC:免实名',
    ])
  })

  it('排序不算已选条件', () => {
    expect(selectionChips(sel({ sort: 'data' }))).toEqual([])
  })

  it('去掉一个条件，其它保持不变', () => {
    const base = sel({ forms: ['ESIM'], days: ['3', '7'], sort: 'price' })
    expect(withoutChip(base, { group: 'days', key: '3', label: '3 天' })).toEqual(sel({ forms: ['ESIM'], days: ['7'], sort: 'price' }))
    expect(withoutChip(base, { group: 'form', key: 'ESIM', label: 'eSIM' })).toEqual(sel({ days: ['3', '7'], sort: 'price' }))
  })
})

describe('排序条与选项切换', () => {
  it('点排序字段：不在该字段先升序，已在则升降切换；综合没有字段', () => {
    expect(toggleSort('default', 'price')).toBe('price')
    expect(toggleSort('price', 'price')).toBe('price-desc')
    expect(toggleSort('price-desc', 'price')).toBe('price')
    expect(toggleSort('days-desc', 'price')).toBe('price')
    expect(sortState('default')).toEqual({ field: null, desc: false })
    expect(sortState('data-desc')).toEqual({ field: 'data', desc: true })
  })

  it('切换选项：没选就加上，选了就去掉，其它组与排序不动', () => {
    const on = toggleOption(sel({ sort: 'price' }), 'form', 'ESIM')
    expect(on).toEqual(sel({ forms: ['ESIM'], sort: 'price' }))
    expect(toggleOption(on, 'days', '7')).toEqual(sel({ forms: ['ESIM'], days: ['7'], sort: 'price' }))
    expect(toggleOption(on, 'form', 'ESIM')).toEqual(sel({ sort: 'price' }))
  })
})
