// 目的地 → 站内封面（档 A）：唯一映射；素材在 public/decorate/（自 logo/tools/assets.py 拷贝）
import type { DestinationKind } from '~/services/destinations'

export const COVER_PLACEHOLDER = '/decorate/goods-placeholder.svg'
export const HOME_BANNER = '/decorate/banner-1.svg'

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

/** 无专属封面时归东南亚图的国家码 */
const SEA_COUNTRIES = new Set(['SG', 'MY', 'VN', 'ID', 'PH', 'KH', 'LA', 'MM', 'BN'])

const goods = (key: string) => `/decorate/goods-${key}.svg`

export type CoverInput = {
  code: string
  kind: DestinationKind
  nameZh?: string | null
}

/** 目的地封面路径；未映射一律 placeholder（用户拍板档 A） */
export function destinationCover(d: CoverInput): string {
  const code = d.code.trim().toUpperCase()
  if (d.kind === 'GLOBAL') return goods('global')
  const exact = EXACT[code]
  if (exact) return goods(exact)
  if (code.startsWith('EU') || (d.nameZh ?? '').includes('欧洲')) return goods('eu')
  if (code.startsWith('SEA') || SEA_COUNTRIES.has(code) || (d.nameZh ?? '').includes('东南亚')) return goods('sea')
  return COVER_PLACEHOLDER
}
