import { describe, expect, it } from 'vitest'
import {
  CONTINENT_FILTERS,
  cleanCarrierList,
  cleanCarrierName,
  continentFilterOptions,
  continentGroups,
  coverHint,
  destinationSubtitle,
  formatCarrierSummary,
  formatCoveredRegions,
  planCardCaption,
  regionCoverText,
  hotDestinations,
  multiDestinations,
  planData,
  planTags,
  planDetailBadges,
} from '../../app/services/destinations'
import { asia12Destination, asia12Plans, destinations, japanPlans } from '../fixtures/k3'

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
  it('单国：保留清洗后的当地网络，超过 3 家时收敛为等 N 家当地网络', () => {
    expect(destinationSubtitle(byCode('JP'), ['4G', '5G'])).toBe('日本全境可用，4G / 5G，4 款套餐 ¥19 起')
    expect(destinationSubtitle(byCode('JP'), [])).toBe('日本全境可用，4 款套餐 ¥19 起')
    expect(destinationSubtitle(byCode('JP'), ['KDDI (& ALL)', 'SoftBank (&ALL)', 'NTT Docomo', 'Rakuten'])).toBe(
      '日本全境可用，KDDI / SoftBank / NTT Docomo 等 4 家当地网络，4 款套餐 ¥19 起',
    )
  })

  it('多国与全球：展示中文覆盖国家/地区摘要与起售价，不拼英文运营商串，且消除「通用可用」叠词', () => {
    expect(destinationSubtitle(asia12Destination, asia12Plans.plans[0]!.networks)).toBe(
      '覆盖日本、韩国、泰国、新加坡等 12 个国家和地区，2 款套餐 ¥64.90 起',
    )
    expect(destinationSubtitle({
      ...asia12Destination,
      code: 'OCEANIA2',
      nameZh: '澳新通用',
      regionCount: 2,
      coveredRegions: ['澳大利亚', '新西兰'],
    }, ['Telstra (& ALL)', 'Optus'])).toBe('覆盖澳大利亚、新西兰，2 款套餐 ¥64.90 起')
    expect(destinationSubtitle(byCode('EU33'), [])).toBe('欧洲多国可用，3 款套餐 ¥39 起')
    expect(destinationSubtitle(byCode('GLOBAL'), ['AT&T (& ALL)'])).toBe('全球可用，1 款套餐 ¥59 起')
  })
})

describe('目的地页多国通用套餐', () => {
  it('组副文写覆盖国家和地区数，有中文成员列表时按 ≤5 全列、>5 前 N 等 M 输出', () => {
    expect(regionCoverText(14)).toBe('覆盖 14 个国家和地区')
    expect(formatCoveredRegions(asia12Destination, 4)).toBe('覆盖日本、韩国、泰国、新加坡等 12 个国家和地区')
    expect(formatCoveredRegions({ kind: 'REGION_GROUP', nameZh: '中东四地', regionCount: 4, coveredRegions: ['阿联酋', '土耳其', '沙特阿拉伯', '埃及'] })).toBe(
      '覆盖阿联酋、土耳其、沙特阿拉伯、埃及',
    )
  })

  it('运营商清洗与套餐卡底栏：剥离 (& ALL) 并去重，多国卡展示中文覆盖摘要，单国超 3 家收敛', () => {
    expect(cleanCarrierName('TRUE(DTAC) (& ALL)')).toBe('TRUE (DTAC)')
    expect(cleanCarrierName('life:) (Belarusian Telecom)')).toBe('life:) (Belarusian Telecom)')
    expect(cleanCarrierList(['CTM (& ALL)', 'CTM', 'Mobicom', 'MobiCom (& ALL)', '-'])).toEqual(['CTM', 'MobiCom'])
    expect(formatCarrierSummary(['KDDI', 'SoftBank', 'NTT Docomo', 'Rakuten'])).toBe('KDDI / SoftBank / NTT Docomo 等 4 家当地网络')
    expect(planCardCaption(asia12Plans.plans[0]!, asia12Destination)).toBe('覆盖日本、韩国、泰国等 12 个国家和地区，当地 4G/5G 自动择优')
    expect(planCardCaption({ networks: ['KDDI (& ALL)', 'SoftBank', 'NTT Docomo', 'Rakuten'] }, byCode('JP'))).toBe(
      'KDDI / SoftBank / NTT Docomo 等 4 家当地网络',
    )
  })
})
