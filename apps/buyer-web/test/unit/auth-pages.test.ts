import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { describe, expect, it } from 'vitest'
import { resolveLoginTab } from '../../app/utils/account'

const pagesDir = join(import.meta.dirname, '../../app/pages')

function walk(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const p = join(dir, name)
    return statSync(p).isDirectory() ? walk(p) : [p]
  })
}

// 账户类页面依赖本地会话：必须走 auth 中间件，且只在浏览器渲染（routeRules 里 ssr: false）
describe('需登录页面', () => {
  it('我的卡、订单、账户下的每个页面都声明 auth 中间件', () => {
    const pages = ['cards', 'orders', 'account'].flatMap((d) => walk(join(pagesDir, d)))
    expect(pages.length).toBeGreaterThan(10)
    const missing = pages.filter((f) => !/middleware:\s*'auth'/.test(readFileSync(f, 'utf8'))).map((f) => relative(pagesDir, f))
    expect(missing).toEqual([])
  })
})

// 用户中心入壳：页面声明 account 才会被 default 布局包进 AccountShell，标题走壳的右侧面板标题
describe('用户中心页面入壳', () => {
  const FLOW_PAGES = new Set(['cards/[id]/topup.vue', 'cards/[id]/refund.vue'])
  const MOBILE_ONLY = 'account/index.vue'
  const all = ['cards', 'orders', 'account'].flatMap((d) => walk(join(pagesDir, d))).map((f) => [relative(pagesDir, f), readFileSync(f, 'utf8')] as const)
  const shelled = all.filter(([name]) => !FLOW_PAGES.has(name) && name !== MOBILE_ONLY)

  it('我的卡、订单、账户各页声明 account，流程页与手机菜单页不入壳', () => {
    expect(shelled.map(([n]) => n).sort()).toEqual([
      'account/addresses.vue', 'account/claim.vue', 'account/commission.vue', 'account/messages.vue', 'account/security.vue',
      'cards/[id]/index.vue', 'cards/index.vue', 'orders/[sn].vue', 'orders/index.vue',
    ])
    expect(shelled.filter(([, src]) => !/account:\s*true/.test(src)).map(([n]) => n)).toEqual([])
    for (const [name, src] of all.filter(([n]) => FLOW_PAGES.has(n) || n === MOBILE_ONLY)) expect(src, name).not.toMatch(/account:\s*true/)
  })

  it('列表与账户页给壳标题；详情页自带标题，不给', () => {
    const title = (name: string) => /accountTitle:\s*'([^']+)'/.exec(shelled.find(([n]) => n === name)![1])?.[1]
    expect({
      cards: title('cards/index.vue'),
      orders: title('orders/index.vue'),
      messages: title('account/messages.vue'),
      addresses: title('account/addresses.vue'),
      security: title('account/security.vue'),
      claim: title('account/claim.vue'),
      commission: title('account/commission.vue'),
    }).toEqual({ cards: '我的卡', orders: '我的订单', messages: '消息', addresses: '收货地址', security: '账号与安全', claim: '认领渠道订单', commission: '我的佣金' })
    expect(title('cards/[id]/index.vue')).toBeUndefined()
    expect(title('orders/[sn].vue')).toBeUndefined()
  })

  it('入壳页不再自带 UContainer 与仅 PC 显示的标题（壳右侧已给）', () => {
    for (const [name, src] of shelled) {
      const template = src.slice(src.indexOf('<template>'))
      expect(template, name).not.toContain('<UContainer')
      expect(template, name).not.toMatch(/<h1[^>]*max-md:hidden/)
    }
  })

  it('手机 /account 只剩计数、菜单与退出：没有消息面板，计数走 useAccountOverview', () => {
    const src = all.find(([n]) => n === MOBILE_ONLY)![1]
    expect(src).not.toContain('NoticeList')
    expect(src).not.toMatch(/max-md:hidden|md:grid-cols/)
    expect(src).toContain('useAccountOverview')
    expect(src).toContain('<AccountMenu')
  })
})

describe('登录页 ?tab=password 查询参数支持', () => {
  it('resolveLoginTab 仅在 tab=password 时返回 password，其余默认 sms', () => {
    expect(resolveLoginTab('password')).toBe('password')
    expect(resolveLoginTab('sms')).toBe('sms')
    expect(resolveLoginTab(undefined)).toBe('sms')
    expect(resolveLoginTab(null)).toBe('sms')
    expect(resolveLoginTab('magic')).toBe('sms')
    expect(resolveLoginTab(['password'])).toBe('sms')
  })

  it('login.vue 使用 resolveLoginTab(route.query.tab) 初始化并监听参数切换', () => {
    const src = readFileSync(join(pagesDir, 'login.vue'), 'utf8')
    expect(src).toContain('resolveLoginTab(route.query.tab)')
    expect(src).toMatch(/watch\(\s*\(\)\s*=>\s*route\.query\.tab/)
  })
})
