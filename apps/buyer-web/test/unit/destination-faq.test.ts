import { describe, expect, it } from 'vitest'
import { DESTINATION_FAQ, DEVICE_CHECK } from '../../app/utils/destination-faq'
import { HELP_CATEGORY, categoryPath } from '../../app/services/help'

describe('目的地页右栏链接', () => {
  it('常见问题三条各指向不同的帮助分类，目标都是已登记的分类页', () => {
    expect(DESTINATION_FAQ.map((f) => f.question)).toEqual(['什么时候安装最合适？', '流量用完了怎么办？', '可以和国内手机号同时使用吗？'])
    const known = Object.values(HELP_CATEGORY).map((id) => categoryPath(id))
    for (const f of DESTINATION_FAQ) expect(known, f.question).toContain(f.to)
    expect(new Set(DESTINATION_FAQ.map((f) => f.to)).size).toBe(DESTINATION_FAQ.length)
  })

  it('手机是否支持 eSIM 的入口是设备兼容页', () => {
    expect(DEVICE_CHECK.to).toBe(categoryPath(HELP_CATEGORY.devices))
    expect(DEVICE_CHECK.label).toBe('查看我的手机是否支持 eSIM')
  })
})
