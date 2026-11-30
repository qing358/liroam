import { describe, expect, it } from 'vitest'
import {
  AFTERSALE_LINES,
  PLAN_SECTIONS,
  planNotes,
  planScopeText,
  planSiblings,
  usageLines,
} from '../../app/utils/plan-detail'
import { japanPlans } from '../fixtures/k3'

const plans = japanPlans.plans
const byId = (id: string) => plans.find((p) => p.skuId === id)!

describe('同目的地规格切换', () => {
  it('只列同形态规格，按天数再按流量升序，不限流量排在同天数最后', () => {
    expect(planSiblings(plans, byId('1002'), 'jp').map((o) => o.skuId)).toEqual(['1001', '1002', '1003'])
  })

  it('当前规格有标记，其余没有', () => {
    expect(planSiblings(plans, byId('1002'), 'jp').map((o) => o.current)).toEqual([false, true, false])
  })

  it('每项带规格名、价格与详情路径', () => {
    const [first, , last] = planSiblings(plans, byId('1002'), 'jp')
    expect(first).toMatchObject({ label: '3 天 1GB', priceFen: 1900, to: '/esim/jp/1001' })
    expect(last).toMatchObject({ label: '7 天 不限流量', priceFen: 6900, to: '/esim/jp/1003' })
  })

  it('另一形态不混进来：实体卡只剩自己', () => {
    expect(planSiblings(plans, byId('1004'), 'jp').map((o) => o.skuId)).toEqual(['1004'])
  })

  it('同天数同流量按价格升序', () => {
    const twin = { ...byId('1002'), skuId: '1009', priceFen: 3000 }
    expect(planSiblings([...plans, twin], byId('1002'), 'jp').map((o) => o.skuId)).toEqual(['1001', '1009', '1002', '1003'])
  })

  it('多国套餐只在所在组内切换，路径用该组的码', () => {
    const group = japanPlans.regionPlans[0]!
    const options = planSiblings(group.plans, group.plans[0]!, group.code)
    expect(options.map((o) => o.to)).toEqual(['/esim/as14/2001', '/esim/as14/2002'])
  })

  it('码大小写不影响路径', () => {
    expect(planSiblings(plans, byId('1001'), 'JP')[0]!.to).toBe('/esim/jp/1001')
  })
})

describe('适用范围一行', () => {
  const country = { nameZh: '日本', kind: 'COUNTRY' } as const
  const group = { nameZh: '欧洲多国', kind: 'REGION_GROUP' } as const

  it('国家写全境，多国写可用，后接网络，不用间隔点', () => {
    expect(planScopeText(country, ['4G', '5G'])).toBe('日本全境可用，4G / 5G')
    expect(planScopeText(group, ['4G'])).toBe('欧洲多国可用，4G')
    expect(planScopeText(group, [])).toBe('欧洲多国可用')
    expect(planScopeText({ nameZh: '全球通用', kind: 'GLOBAL' }, [])).toBe('全球通用可用')
  })
})

describe('使用区域说明', () => {
  it('按行拆开，去空行与首尾空白', () => {
    expect(usageLines('适用国家/地区：日本\n\n  实名要求：无需实名认证 \n')).toEqual(['适用国家/地区：日本', '实名要求：无需实名认证'])
  })

  it('没有内容时给空数组', () => {
    expect(usageLines('')).toEqual([])
    expect(usageLines(null)).toEqual([])
    expect(usageLines(undefined)).toEqual([])
  })
})

describe('使用须知', () => {
  it('eSIM 与软卡提醒出发前装好，实体卡提醒预留配送时间', () => {
    expect(planNotes(byId('1002'))).toEqual(['出发前连上 Wi-Fi 安装，到达后开启这张卡的数据漫游即可上网。'])
    expect(planNotes({ ...byId('1002'), form: 'SOFT' })).toHaveLength(1)
    expect(planNotes(byId('1004'))).toEqual(['实体卡需要寄送，请预留配送时间。'])
  })
})

describe('说明分区', () => {
  it('三个分区，顺序固定', () => {
    expect(PLAN_SECTIONS.map((s) => [s.key, s.title])).toEqual([['intro', '套餐说明'], ['notice', '使用须知'], ['after', '售后']])
  })

  it('售后写退款去向，不写实现词与间隔点', () => {
    expect(AFTERSALE_LINES.join('')).toContain('原路退回')
    expect(AFTERSALE_LINES.join('')).not.toMatch(/[·—]/)
  })
})
