import { describe, expect, it } from 'vitest'
import {
  CONTINENT_FILTERS,
  continentFilterOptions,
  continentGroups,
  coverHint,
  destinationSubtitle,
  regionCoverText,
  hotDestinations,
  multiDestinations,
  planData,
  planTags,
  planDetailBadges,
} from '../../app/services/destinations'
import { destinations, japanPlans } from '../fixtures/k3'

const plans = japanPlans.plans
const byCode = (code: string) => destinations.find((d) => d.code === code)!

describe('首页分区', () => {
  it('热门目的地只取单个国家和地区且 hot，保持接口顺序', () => {
    expect(hotDestinations(destinations).map((d) => d.code)).toEqual(['JP', 'KR'])
  })

  it('多国与全球：区域组与全球，接口顺序', () => {
    expect(multiDestinations(destinations).map((d) => d.code)).toEqual(['EU33', 'AS14', 'GLOBAL'])
  })
})

describe('全部目的地', () => {
  it('按洲分组，中东与非洲合一组，无洲的归其它；只出有数据的洲，按固定顺序', () => {
    const countries = destinations.filter((d) => d.kind === 'COUNTRY')
    expect(continentGroups([...countries, { ...byCode('JP'), code: 'XX', continent: null }]).map((g) => [g.label, g.items.map((d) => d.code)])).toEqual([
      ['亚洲', ['JP', 'KR']],
      ['欧洲', ['GB']],
      ['中东与非洲', ['EG', 'AE']],
      ['其它', ['XX']],
    ])
  })

  it('搜索命中国家时，多国与全球结果写「含」第一个命中的国家', () => {
    const results = [byCode('JP'), byCode('AS14'), byCode('GLOBAL')]
    expect(coverHint(results)).toBe('含日本')
    expect(coverHint([byCode('AS14')])).toBeNull()
  })

  it('大洲筛选固定给出五大洲选项（即使在售国家只分布在一个洲），有其它组时追加其它', () => {
    expect(CONTINENT_FILTERS).toEqual(['亚洲', '欧洲', '美洲', '大洋洲', '中东与非洲'])
    const asiaOnly = continentGroups([byCode('JP'), byCode('KR')])
    expect(asiaOnly).toHaveLength(1)
    expect(continentFilterOptions(asiaOnly)).toEqual(['亚洲', '欧洲', '美洲', '大洋洲', '中东与非洲'])
    const withOther = continentGroups([byCode('JP'), { ...byCode('JP'), code: 'XX', continent: null }])
    expect(continentFilterOptions(withOther)).toEqual(['亚洲', '欧洲', '美洲', '大洋洲', '中东与非洲', '其它'])
  })
})

describe('目的地页套餐', () => {
  it('流量：GB、小于 1GB 写 MB、不限流量', () => {
    expect(planData(plans[0]!)).toEqual({ value: '1', unit: 'GB' })
    expect(planData(plans[2]!)).toEqual({ value: '不限', unit: '流量' })
    expect(planData({ ...plans[0]!, dataBytes: 512 * 1024 ** 2 })).toEqual({ value: '512', unit: 'MB' })
    expect(planData({ ...plans[0]!, dataBytes: 1.5 * 1024 ** 3 })).toEqual({ value: '1.5', unit: 'GB' })
  })

  it('卡片标签：形态、含通话短信、需实名', () => {
    expect(planTags(plans[1]!)).toEqual(['eSIM'])
    expect(planTags(plans[3]!)).toEqual(['实体卡', '含通话短信', '需实名'])
    expect(planTags({ ...plans[1]!, form: 'SOFT' })).toEqual(['软卡'])
  })

  it('详情徽标：形态、仅数据 / 含通话短信、免实名 / 需实名', () => {
    expect(planDetailBadges(plans[1]!)).toEqual(['eSIM', '仅数据', '免实名'])
    expect(planDetailBadges(plans[3]!)).toEqual(['实体卡', '含通话短信', '需实名'])
  })
})

describe('目的地页头部摘要', () => {
  it('用逗号分隔，不用分隔点：覆盖范围、网络、款数与起价', () => {
    expect(destinationSubtitle(byCode('JP'), ['4G', '5G'])).toBe('日本全境可用，4G / 5G，4 款套餐 ¥19 起')
    expect(destinationSubtitle(byCode('JP'), [])).toBe('日本全境可用，4 款套餐 ¥19 起')
    expect(destinationSubtitle(byCode('EU33'), [])).toBe('欧洲多国可用，3 款套餐 ¥39 起')
  })
})

describe('目的地页多国通用套餐', () => {
  it('组副文写覆盖国家和地区数', () => {
    expect(regionCoverText(14)).toBe('覆盖 14 个国家和地区')
  })
})
