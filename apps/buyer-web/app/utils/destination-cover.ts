// 目的地 → 站内封面：唯一映射；素材是无字品牌图案，由 logo/tools/assets.py 生成到 public/decorate/，文案全由页面渲染
import type { DestinationKind } from '~/services/destinations'

export const COVER_PLACEHOLDER = '/decorate/goods-placeholder.svg'
export const HOME_BANNER = '/decorate/banner-1.svg'
export const FLOOR_BANNER = '/decorate/floor-banner.svg'

const EXACT: Record<string, string> = {
  JP: 'jp',
  KR: 'kr',
  TH: 'th',
  HK: 'hk',
  US: 'us',
  AU: 'anz',
  NZ: 'anz',
  GLOBAL: 'global',
}

/** 无专属封面时按资费表「区域」列兜底；中东并入亚洲，非洲与其它洲落到全球图 */
const CONTINENT: Record<string, string> = {
  亚洲: 'asia',
  中东: 'asia',
  欧洲: 'eu',
  美洲: 'america',
  大洋洲: 'anz',
  非洲: 'global',
}

/** 无专属封面时归东南亚图的国家码 */
const SEA_COUNTRIES = new Set(['SG', 'MY', 'VN', 'ID', 'PH', 'KH', 'LA', 'MM', 'BN'])

const goods = (key: string) => `/decorate/goods-${key}.svg`

export type CoverInput = {
  code: string
  kind: DestinationKind
  nameZh?: string | null
  continent?: string | null
}

/** 目的地封面路径：精确国家码，其次区域规则，再按大洲兜底；都没有才用 placeholder */
export function destinationCover(d: CoverInput): string {
  const code = d.code.trim().toUpperCase()
  if (d.kind === 'GLOBAL') return goods('global')
  const exact = EXACT[code]
  if (exact) return goods(exact)
  if (code.startsWith('EU') || (d.nameZh ?? '').includes('欧洲')) return goods('eu')
  if (code.startsWith('SEA') || SEA_COUNTRIES.has(code) || (d.nameZh ?? '').includes('东南亚')) return goods('sea')
  const byContinent = CONTINENT[d.continent ?? '']
  return byContinent ? goods(byContinent) : COVER_PLACEHOLDER
}
