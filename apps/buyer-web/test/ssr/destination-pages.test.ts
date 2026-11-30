// 服务端渲染：首页、全部目的地、目的地页、套餐详情的内容直接出现在 HTML 源码里（关 JS 可见）。
// 跑构建产物 .output（先 npm run build），K3 接口用假 buyer-api（test/ssr/server.ts）
import { afterAll, beforeAll, describe, expect, it } from 'vitest'
import { startSsrServer, type SsrServer } from './server'

let ssr: SsrServer
beforeAll(async () => { ssr = await startSsrServer() }, 30_000)
afterAll(() => ssr?.stop())

const html = (path: string) => ssr.html(path)

describe('选卡页服务端渲染', () => {
  it('首页：热门楼层格是封面加名称加起价，没有圆标；多国与全球写覆盖数与起价', async () => {
    const { status, text } = await html('/')
    expect(status).toBe(200)
    expect(text).toContain('出境上网，出发前备好')
    expect(text).toContain('href="/esim/jp"')
    expect(text).toContain('src="/decorate/goods-jp.svg"')
    expect(text).toContain('¥19 起')
    expect(text).toContain('欧洲多国')
    expect(text).toContain('¥39 起')
    expect(text).toContain('3 款套餐')
    expect(text).toContain('覆盖 14 个国家和地区')
    expect(text).toContain('¥29 起')
    expect(text).not.toMatch(/aria-hidden="true"[^>]*>\s*(JP|KR|EU|AS|GL)\s*</)
  })

  it('首页：hero 右侧与楼层竖幅用无字图案，页面里没有 <text 烤字，主体里没有分隔点', async () => {
    const { text } = await html('/')
    expect(text).toContain('src="/decorate/banner-1.svg"')
    expect(text).toContain('src="/decorate/floor-banner.svg"')
    expect(text).not.toContain('<text')
    const main = text.slice(text.indexOf('<main'), text.indexOf('</main>'))
    expect(main.length).toBeGreaterThan(0)
    expect(main).not.toContain('·')
    expect(main).not.toContain('—')
  })

  it('首页：大洲页签条只列有在售国家的洲，加上热门与多国与全球', async () => {
    const { text } = await html('/')
    expect(text).toContain('role="tablist"')
    const labels = [...text.matchAll(/<button[^>]*role="tab"[^>]*>([\s\S]*?)<\/button>/g)].map((m) => m[1]!.replace(/<[^>]*>/g, '').trim())
    expect(labels).toEqual(['热门', '亚洲', '欧洲', '中东与非洲', '多国与全球'])
  })

  it('首页：搜索框与热门词在 hero 里，热门词来自热门目的地', async () => {
    const { text } = await html('/')
    expect(text).toContain('placeholder="搜索国家或地区"')
    expect(text).toContain('热门')
    expect(text).toContain('href="/esim/kr"')
  })

  it('首页：信任条三条单行，写付款发码、原路退款、客服', async () => {
    const { text } = await html('/')
    for (const s of ['付款后在线发码', '审核通过后原路退回', '随时联系客服']) expect(text).toContain(s)
  })

  it('全部目的地：按洲分组，中东与非洲合一组', async () => {
    const { text } = await html('/esim')
    for (const s of ['亚洲', '欧洲', '中东与非洲', '日本', '¥19 起 · 4 款', '埃及', '阿联酋']) expect(text).toContain(s)
    expect(text).not.toContain('欧洲多国')
  })

  it('搜索：拼音命中国家，多国与全球写「含」该国', async () => {
    const { text } = await html('/esim?q=riben')
    expect(text).toContain('日本')
    expect(text).toContain('含日本')
    expect(text).toContain('全球通用')
    const none = await html('/esim?q=zzz')
    expect(none.text).toContain('没有找到「zzz」')
  })

  it('目的地页：套餐卡片与价格在源码里，链接到套餐详情', async () => {
    const { status, text } = await html('/esim/jp')
    expect(status).toBe(200)
    expect(text).toContain('<title>日本 eSIM 与流量卡 | 轻游</title>')
    expect(text).toContain('日本全境可用 · 4G / 5G · 4 款套餐 ¥19 起')
    for (const price of ['¥19', '¥39', '¥69', '¥99.50']) expect(text).toContain(price)
    expect(text).toContain('不限')
    expect(text).toContain('需实名')
    expect(text).toContain('href="/esim/jp/1002"')
  })

  it('目的地页：覆盖该国的多国通用套餐按组分块，组写覆盖数，套餐链到所在组的详情', async () => {
    const { text } = await html('/esim/jp')
    expect(text).toContain('多国通用套餐')
    for (const s of ['亚洲多国', '覆盖 14 个国家和地区', '全球通用', '覆盖 120 个国家和地区', '¥29', '¥129']) expect(text).toContain(s)
    expect(text).toContain('href="/esim/as14/2001"')
    expect(text).toContain('href="/esim/global/3001"')
    expect(text.indexOf('亚洲多国')).toBeLessThan(text.indexOf('覆盖 120 个国家和地区'))
  })

  it('目的地页：没有覆盖该国的多国套餐时不出多国区块', async () => {
    const { status, text } = await html('/esim/kr')
    expect(status).toBe(200)
    expect(text).toContain('href="/esim/kr/1101"')
    expect(text).not.toContain('多国通用套餐')
  })

  it('套餐详情：指标、徽标、使用区域说明原文与立即购买入口', async () => {
    const { status, text } = await html('/esim/jp/1002')
    expect(status).toBe(200)
    expect(text).toContain('日本 eSIM 7 天 5GB')
    for (const s of ['仅数据', '免实名', '高速流量', '有效天数', '可在日本全境使用，包括北海道、冲绳等离岛。']) expect(text).toContain(s)
    expect(text).toContain('href="/checkout?skuId=1002&amp;num=1&amp;code=JP"')
  })

  it('不存在的目的地与已下架套餐返回 404', async () => {
    expect((await html('/esim/zz')).status).toBe(404)
    expect((await html('/esim/jp/9999')).status).toBe(404)
  })

  it('服务端取目的地数据不带登录态', () => {
    const k3 = ssr.api.requests.filter((r) => r.url.startsWith('/buyer/liroam/destinations'))
    expect(k3.length).toBeGreaterThan(0)
    expect(k3.every((r) => !r.headers.accesstoken)).toBe(true)
  })
})
