import { describe, expect, it } from 'vitest'
import type { Destination } from '../../app/services/destinations'
import { FLOOR_LIMIT, defaultHomeTab, floorDestinations, homeTabs, multiScope } from '../../app/utils/home-floors'
import { suggestDestinations } from '../../app/utils/destination-suggest'
import { destinations } from '../fixtures/k3'

const byCode = (code: string) => destinations.find((d) => d.code === code)!
const codes = (list: Destination[]) => list.map((d) => d.code)

const country = (code: string, continent: string | null, extra: Partial<Destination> = {}): Destination => ({
  code, nameZh: code, nameEn: null, aliases: [], kind: 'COUNTRY', continent, fromPriceFen: 1000, planCount: 1, hot: false, ...extra,
})

describe('首页大洲页签', () => {
  it('热门、有在售国家的洲（沿用目的地列表分组与顺序）、多国与全球', () => {
    expect(homeTabs(destinations).map((t) => [t.key, t.label])).toEqual([
      ['hot', '热门'],
      ['亚洲', '亚洲'],
      ['欧洲', '欧洲'],
      ['中东与非洲', '中东与非洲'],
      ['multi', '多国与全球'],
    ])
  })

  it('没有热门国家时不出热门页签，没有多国与全球时不出该页签；多国的洲不单独成页签', () => {
    const onlyCountries = destinations.filter((d) => d.kind === 'COUNTRY').map((d) => ({ ...d, hot: false }))
    expect(homeTabs(onlyCountries).map((t) => t.key)).toEqual(['亚洲', '欧洲', '中东与非洲'])
    expect(homeTabs([country('CA', '美洲', { hot: true })]).map((t) => t.key)).toEqual(['hot', '美洲'])
    expect(homeTabs([])).toEqual([])
  })

  it('默认页签：有热门先热门，否则第一个洲，没有国家时落到多国与全球', () => {
    expect(defaultHomeTab(destinations)).toBe('hot')
    expect(defaultHomeTab(destinations.map((d) => ({ ...d, hot: false })))).toBe('亚洲')
    expect(defaultHomeTab(destinations.filter((d) => d.kind !== 'COUNTRY'))).toBe('multi')
    expect(defaultHomeTab([])).toBe('hot')
  })

  it('每个页签带楼层标题与全部目的地入口', () => {
    const tabs = Object.fromEntries(homeTabs(destinations).map((t) => [t.key, t]))
    expect(tabs.hot).toMatchObject({ title: '热门目的地', to: { path: '/esim', query: {} } })
    expect(tabs['亚洲']).toMatchObject({ title: '亚洲目的地', to: { path: '/esim', query: { continent: '亚洲' } } })
    expect(tabs.multi).toMatchObject({ title: '多国与全球', to: { path: '/esim', query: { tab: 'REGION_GROUP' } } })
  })
})

describe('首页楼层内容', () => {
  it('热门页签只出热门国家，格数随数据', () => {
    expect(codes(floorDestinations(destinations, 'hot'))).toEqual(['JP', 'KR'])
  })

  it('热门最多 8 格', () => {
    const many = Array.from({ length: 12 }, (_, i) => country(`H${i}`, '亚洲', { hot: true }))
    expect(floorDestinations(many, 'hot')).toHaveLength(FLOOR_LIMIT)
    expect(FLOOR_LIMIT).toBe(8)
  })

  it('洲页签只出该洲国家，热门排前；中东与非洲合一组', () => {
    const asia = [country('A', '亚洲'), country('B', '亚洲', { hot: true }), country('C', '欧洲')]
    expect(codes(floorDestinations(asia, '亚洲'))).toEqual(['B', 'A'])
    expect(codes(floorDestinations(destinations, '中东与非洲'))).toEqual(['EG', 'AE'])
  })

  it('多国与全球页签出全部多国与全球', () => {
    expect(codes(floorDestinations(destinations, 'multi'))).toEqual(['EU33', 'AS14', 'GLOBAL'])
  })

  it('未知页签为空', () => {
    expect(floorDestinations(destinations, '火星')).toEqual([])
  })
})

describe('目的地副文', () => {
  it('多国与全球：有成员数写覆盖数，没有写款数，不带价格与分隔符', () => {
    expect(multiScope(byCode('AS14'))).toBe('覆盖 14 个国家和地区')
    expect(multiScope(byCode('EU33'))).toBe('3 款套餐')
  })

  it('单个国家和地区：即使接口返回 regionCount=1 也始终写套餐款数，不写覆盖 1 个国家和地区', () => {
    expect(multiScope(byCode('JP'))).toBe('4 款套餐')
    expect(multiScope({ ...byCode('KR'), regionCount: 1 })).toBe('2 款套餐')
  })
})

describe('首页搜索联想', () => {
  it('中文名、拼音别名、英文名、代码都能命中', () => {
    expect(codes(suggestDestinations(destinations, '日'))).toEqual(['JP'])
    expect(codes(suggestDestinations(destinations, 'riben'))).toEqual(['JP'])
    expect(codes(suggestDestinations(destinations, 'japan'))).toEqual(['JP'])
    expect(codes(suggestDestinations(destinations, 'jp'))).toEqual(['JP'])
  })

  it('不分大小写，忽略首尾空白', () => {
    expect(codes(suggestDestinations(destinations, '  KOREA '))).toEqual(['KR'])
  })

  it('前缀命中排在包含命中前，同级国家排在多国与全球前', () => {
    const list = [
      country('XA', '亚洲', { nameZh: '大亚湾' }),
      country('XB', '亚洲', { nameZh: '亚美尼亚' }),
      { ...country('AS14', '亚洲', { nameZh: '亚洲多国' }), kind: 'REGION_GROUP' as const },
    ]
    expect(codes(suggestDestinations(list, '亚'))).toEqual(['XB', 'AS14', 'XA'])
  })

  it('空关键词与无命中为空；最多给 6 条', () => {
    expect(suggestDestinations(destinations, '')).toEqual([])
    expect(suggestDestinations(destinations, '   ')).toEqual([])
    expect(suggestDestinations(destinations, 'zzz')).toEqual([])
    const many = Array.from({ length: 9 }, (_, i) => country(`K${i}`, '亚洲', { nameZh: `甲${i}` }))
    expect(suggestDestinations(many, '甲')).toHaveLength(6)
  })
})
