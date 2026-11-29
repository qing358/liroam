import { describe, expect, it } from 'vitest'
import {
  COVER_PLACEHOLDER,
  HOME_BANNER,
  destinationCover,
} from '../../app/utils/destination-cover'
import { destinations } from '../fixtures/k3'

const byCode = (code: string) => destinations.find((d) => d.code === code)!

describe('destinationCover', () => {
  it('九地区精确码与 GLOBAL 落到对应 goods 图', () => {
    expect(destinationCover(byCode('JP'))).toBe('/decorate/goods-jp.svg')
    expect(destinationCover(byCode('KR'))).toBe('/decorate/goods-kr.svg')
    expect(destinationCover({ code: 'TH', kind: 'COUNTRY', nameZh: '泰国' })).toBe('/decorate/goods-th.svg')
    expect(destinationCover({ code: 'HK', kind: 'COUNTRY', nameZh: '中国香港' })).toBe('/decorate/goods-hk.svg')
    expect(destinationCover({ code: 'US', kind: 'COUNTRY', nameZh: '美国' })).toBe('/decorate/goods-us.svg')
    expect(destinationCover({ code: 'AU', kind: 'COUNTRY', nameZh: '澳大利亚' })).toBe('/decorate/goods-anz.svg')
    expect(destinationCover({ code: 'NZ', kind: 'COUNTRY', nameZh: '新西兰' })).toBe('/decorate/goods-anz.svg')
    expect(destinationCover(byCode('EU33'))).toBe('/decorate/goods-eu.svg')
    expect(destinationCover({ code: 'SEA', kind: 'REGION_GROUP', nameZh: '东南亚' })).toBe('/decorate/goods-sea.svg')
    expect(destinationCover(byCode('GLOBAL'))).toBe('/decorate/goods-global.svg')
  })

  it('kind=GLOBAL 即使代码不是 GLOBAL 也用全球图', () => {
    expect(destinationCover({ code: 'WW', kind: 'GLOBAL', nameZh: '全球' })).toBe('/decorate/goods-global.svg')
  })

  it('欧盟前缀与名称含欧洲归 eu；东南亚国与 SEA 前缀归 sea', () => {
    expect(destinationCover({ code: 'EU42', kind: 'REGION_GROUP', nameZh: '欧洲扩展' })).toBe('/decorate/goods-eu.svg')
    expect(destinationCover({ code: 'XX', kind: 'REGION_GROUP', nameZh: '欧洲多国通' })).toBe('/decorate/goods-eu.svg')
    expect(destinationCover({ code: 'SG', kind: 'COUNTRY', nameZh: '新加坡' })).toBe('/decorate/goods-sea.svg')
    expect(destinationCover({ code: 'VN', kind: 'COUNTRY', nameZh: '越南' })).toBe('/decorate/goods-sea.svg')
    expect(destinationCover({ code: 'SEA9', kind: 'REGION_GROUP', nameZh: '东南亚九国' })).toBe('/decorate/goods-sea.svg')
  })

  it('未映射国家走 placeholder', () => {
    expect(destinationCover(byCode('GB'))).toBe(COVER_PLACEHOLDER)
    expect(destinationCover(byCode('EG'))).toBe(COVER_PLACEHOLDER)
    expect(destinationCover(byCode('AS14'))).toBe(COVER_PLACEHOLDER)
    expect(destinationCover({ code: 'CN', kind: 'COUNTRY', nameZh: '中国大陆' })).toBe(COVER_PLACEHOLDER)
  })

  it('首页横幅路径固定', () => {
    expect(HOME_BANNER).toBe('/decorate/banner-1.svg')
    expect(COVER_PLACEHOLDER).toBe('/decorate/goods-placeholder.svg')
  })
})
