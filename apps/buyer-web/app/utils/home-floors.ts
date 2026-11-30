// 首页楼层：大洲页签与每个页签下的目的地，分组沿用目的地列表（continentGroups / continentLabel），不另起口径
import {
  continentGroups,
  continentLabel,
  hotDestinations,
  multiDestinations,
  regionCoverText,
  type Destination,
} from '~/services/destinations'

export const HOT_TAB = 'hot'
export const MULTI_TAB = 'multi'
export const FLOOR_LIMIT = 8

export interface HomeTab {
  key: string
  label: string
  /** 楼层标题 */
  title: string
  /** 「全部目的地」入口，查询键与 /esim 页一致 */
  to: { path: string, query: Record<string, string> }
}

/** 热门、有在售国家的洲、多国与全球；没有内容的页签不出 */
export function homeTabs(list: Destination[]): HomeTab[] {
  const tabs: HomeTab[] = []
  if (hotDestinations(list).length) tabs.push({ key: HOT_TAB, label: '热门', title: '热门目的地', to: { path: '/esim', query: {} } })
  for (const g of continentGroups(list.filter((d) => d.kind === 'COUNTRY'))) {
    tabs.push({ key: g.label, label: g.label, title: `${g.label}目的地`, to: { path: '/esim', query: { continent: g.label } } })
  }
  if (multiDestinations(list).length) tabs.push({ key: MULTI_TAB, label: '多国与全球', title: '多国与全球', to: { path: '/esim', query: { tab: 'REGION_GROUP' } } })
  return tabs
}

export const defaultHomeTab = (list: Destination[]) => homeTabs(list)[0]?.key ?? HOT_TAB

/** 页签下的目的地：热门最多 8 格，洲内热门排前，多国与全球全列 */
export function floorDestinations(list: Destination[], key: string): Destination[] {
  if (key === HOT_TAB) return hotDestinations(list).slice(0, FLOOR_LIMIT)
  if (key === MULTI_TAB) return multiDestinations(list)
  const inContinent = list.filter((d) => d.kind === 'COUNTRY' && continentLabel(d.continent) === key)
  return [...inContinent.filter((d) => d.hot), ...inContinent.filter((d) => !d.hot)].slice(0, FLOOR_LIMIT)
}

/** 多国与全球块副文：多国/全球有成员数写覆盖数，单个国家和地区或未给成员数写款数；价格由块自己另行展示 */
export const multiScope = (d: Destination) => (d.kind !== 'COUNTRY' && d.regionCount ? regionCoverText(d.regionCount) : `${d.planCount} 款套餐`)
