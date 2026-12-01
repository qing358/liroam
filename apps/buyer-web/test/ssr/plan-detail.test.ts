// 套餐详情服务端渲染：左大封面、右购买框（规格切换、数量、立即购买）、下方分区说明都在 HTML 源码里。
// 跑构建产物 .output（先 npm run build），K3 接口用假 buyer-api（test/ssr/server.ts）
import { afterAll, beforeAll, describe, expect, it } from 'vitest'
import { startSsrServer, type SsrServer } from './server'

let ssr: SsrServer
beforeAll(async () => { ssr = await startSsrServer() }, 30_000)
afterAll(() => ssr?.stop())

const main = async (path: string) => {
  const { status, text } = await ssr.html(path)
  return { status, text, body: text.match(/<main[\s\S]*<\/main>/)?.[0] ?? text }
}

describe('套餐详情页', () => {
  it('主图是站内无字封面，名称与价格在源码里', async () => {
    const { body } = await main('/esim/jp/1002')
    expect(body).toMatch(/<img[^>]*src="\/decorate\/goods-jp\.svg"/)
    expect(body).toContain('日本 eSIM 7 天 5GB')
    expect(body).toContain('¥39')
    for (const s of ['高速流量', '有效天数', '仅数据', '免实名', '立即购买']) expect(body).toContain(s)
  })

  it('规格切换：同目的地同形态的规格各链到自己的详情，当前项有标记，实体卡不混入', async () => {
    const { body } = await main('/esim/jp/1002')
    for (const href of ['/esim/jp/1001', '/esim/jp/1002', '/esim/jp/1003']) expect(body).toContain(`href="${href}"`)
    expect(body).not.toContain('href="/esim/jp/1004"')
    expect(body.match(/aria-current="page"/g)).toHaveLength(1)
    expect(body).toContain('3 天 1GB')
    expect(body).toContain('7 天 不限流量')
  })

  it('下方三个分区标题与内容都在源码里，购买前确认提示条不再出现', async () => {
    const { body } = await main('/esim/jp/1002')
    for (const s of ['套餐说明', '使用须知', '售后', '可在日本全境使用，包括北海道、冲绳等离岛。', '付款后获取激活码', '原路退回']) expect(body).toContain(s)
    expect(body).not.toContain('购买前确认')
    expect(body).toContain('手机需支持 eSIM 且未锁网')
    expect(body).toContain('href="/help/devices"')
  })

  it('立即购买仍跳 /checkout，契约不变', async () => {
    const { text } = await ssr.html('/esim/jp/1002')
    expect(text).toContain('href="/checkout?skuId=1002&amp;num=1&amp;code=JP"')
  })

  it('实体卡不写 eSIM 机型提示，改提醒预留配送时间', async () => {
    const { body } = await main('/esim/jp/1004')
    expect(body).not.toContain('手机需支持 eSIM')
    expect(body).toContain('实体卡需要寄送，请预留配送时间。')
  })

  it('多国套餐详情页（ASIA12）：购买框写中文覆盖摘要，说明区展示完整中文地区标签与可折叠各国合作运营商', async () => {
    const { status, body } = await main('/esim/asia12/5001')
    expect(status).toBe(200)
    expect(body).toContain('覆盖日本、韩国、泰国、新加坡等 12 个国家和地区，当地 4G/5G 自动择优')
    expect(body).toContain('覆盖 12 个国家和地区')
    for (const r of ['日本', '韩国', '泰国', '新加坡', '柬埔寨']) expect(body).toContain(r)
    expect(body).toContain('查看各国合作运营商（5 个国家/地区）')
    expect(body).toContain('TRUE (DTAC)')
    expect(body).not.toContain('通用可用')
    expect(body).not.toContain('&amp; ALL')
    expect(body).not.toContain('& ALL')
    expect(body).not.toMatch(/[·—]/)
  })

  it('正文没有间隔点、破折号', async () => {
    const { body } = await main('/esim/jp/1002')
    expect(body).not.toMatch(/[·—]/)
  })
})
