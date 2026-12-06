// 全站布局的服务端渲染：页脚四列、导航进度条挂载点。跑构建产物 .output（先 npm run build）
import { afterAll, beforeAll, describe, expect, it } from 'vitest'
import { startSsrServer, type SsrServer } from './server'

let ssr: SsrServer
beforeAll(async () => { ssr = await startSsrServer() }, 30_000)
afterAll(() => ssr?.stop())

describe('默认布局', () => {
  it('页脚：简介、四列链接与公司信息在源码里，链接指向帮助分类与站内页', async () => {
    const { text } = await ssr.html('/')
    for (const s of ['选购指南', '开卡与使用', '续费与加包', '售后服务', '设备兼容', '安装与开卡', '用量与加包', '退款与售后', '想象智能（济南）有限公司', '鲁ICP备2026053558号-2']) {
      expect(text).toContain(s)
    }
    expect(text).toContain('href="https://beian.miit.gov.cn/"')
    for (const href of ['/esim', '/help/devices', '/help?category=9100000000000003009', '/help?category=9100000000000003002', '/cards', '/orders']) {
      expect(text).toContain(`href="${href}"`)
    }
    expect(text.match(/<footer[\s\S]*<\/footer>/)?.[0]).not.toMatch(/[·—]/)
  })

  it('页脚在帮助中心页也有，导航进度条随根组件渲染', async () => {
    const { text } = await ssr.html('/help')
    expect(text).toContain('选购指南')
    expect(text).toContain('nuxt-loading-indicator')
  })

  it('顶栏：主导航紧跟品牌 Logo 在左侧槽位渲染，未登录首屏直接输出「登录 / 注册」入口', async () => {
    const { text } = await ssr.html('/')
    const header = text.match(/<header[\s\S]*?<\/header>/)?.[0] ?? ''
    expect(header).toContain('data-slot="left"')
    const left = header.slice(header.indexOf('data-slot="left"'), header.indexOf('data-slot="center"'))
    expect(left).toContain('/brand/liroam-horizontal-ink.svg')
    for (const navLabel of ['选目的地', '我的卡', '订单', '帮助中心']) {
      expect(left).toContain(navLabel)
    }
    expect(header).toContain('登录 / 注册')
    expect(header).toContain('href="/login"')
  })
})
