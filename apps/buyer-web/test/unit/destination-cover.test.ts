import { readdirSync, readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  COVER_PLACEHOLDER,
  FLOOR_BANNER,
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

  it('无专属封面的国家按大洲兜底：亚洲、中东归亚洲，欧洲，美洲，大洋洲，非洲归全球', () => {
    expect(destinationCover(byCode('GB'))).toBe('/decorate/goods-eu.svg')
    expect(destinationCover(byCode('AS14'))).toBe('/decorate/goods-asia.svg')
    expect(destinationCover(byCode('AE'))).toBe('/decorate/goods-asia.svg')
    expect(destinationCover(byCode('EG'))).toBe('/decorate/goods-global.svg')
    expect(destinationCover({ code: 'CA', kind: 'COUNTRY', nameZh: '加拿大', continent: '美洲' })).toBe('/decorate/goods-america.svg')
    expect(destinationCover({ code: 'FJ', kind: 'COUNTRY', nameZh: '斐济', continent: '大洋洲' })).toBe('/decorate/goods-anz.svg')
  })

  it('专属封面优先于大洲兜底', () => {
    expect(destinationCover({ code: 'US', kind: 'COUNTRY', nameZh: '美国', continent: '美洲' })).toBe('/decorate/goods-us.svg')
    expect(destinationCover({ code: 'SG', kind: 'COUNTRY', nameZh: '新加坡', continent: '亚洲' })).toBe('/decorate/goods-sea.svg')
  })

  it('没有大洲、也不在任何规则里才走 placeholder', () => {
    expect(destinationCover({ code: 'CN', kind: 'COUNTRY', nameZh: '中国大陆' })).toBe(COVER_PLACEHOLDER)
    expect(destinationCover({ code: 'CN', kind: 'COUNTRY', nameZh: '中国大陆', continent: null })).toBe(COVER_PLACEHOLDER)
    expect(destinationCover({ code: 'XX', kind: 'COUNTRY', nameZh: '未知', continent: '南极洲' })).toBe(COVER_PLACEHOLDER)
  })

  it('首页横幅路径固定', () => {
    expect(HOME_BANNER).toBe('/decorate/banner-1.svg')
    expect(COVER_PLACEHOLDER).toBe('/decorate/goods-placeholder.svg')
    expect(FLOOR_BANNER).toBe('/decorate/floor-banner.svg')
  })
})

describe('站内封面素材（public/decorate）', () => {
  const dir = join(import.meta.dirname, '../../public/decorate')
  const files = readdirSync(dir).filter((f) => f.endsWith('.svg'))

  it('映射用到的每个路径都有文件', () => {
    const used = [
      ...['jp', 'kr', 'th', 'hk', 'us', 'anz', 'eu', 'sea', 'global', 'asia', 'america'].map((k) => `goods-${k}.svg`),
      COVER_PLACEHOLDER,
      HOME_BANNER,
      FLOOR_BANNER,
    ].map((p) => p.replace('/decorate/', ''))
    expect(used.filter((f) => !files.includes(f))).toEqual([])
  })

  it('封面不烤字：没有 text 元素，也没有圆点分隔', () => {
    const baked = files.filter((f) => /<text[\s>]/.test(readFileSync(join(dir, f), 'utf8')) || readFileSync(join(dir, f), 'utf8').includes('·'))
    expect(baked).toEqual([])
  })
})
