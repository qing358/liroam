import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { describe, expect, it } from 'vitest'
import { deliveryEmailHint, detectLoginTarget, isValidEmail, isValidMobile, maskEmail, maskMobile, resolveLoginTab } from '../../app/utils/account'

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

describe('登录与绑定：手机号/邮箱智能分流、脱敏与交码提示', () => {
  it('detectLoginTarget：11 位手机号走 mobile，合法邮箱走小写 email，其余返回 null', () => {
    expect(detectLoginTarget(' 13800138000 ')).toEqual({ kind: 'mobile', value: '13800138000' })
    expect(detectLoginTarget(' User.Name+1@Example.COM ')).toEqual({ kind: 'email', value: 'user.name+1@example.com' })
    expect(detectLoginTarget('12345')).toBeNull()
    expect(detectLoginTarget('not-an-email')).toBeNull()
    expect(detectLoginTarget('')).toBeNull()
  })

  it('maskMobile 与 maskEmail：未脱敏值脱敏，已脱敏值原样保留，空值回空串', () => {
    expect(maskMobile('13800138000')).toBe('138****8000')
    expect(maskMobile('138****8000')).toBe('138****8000')
    expect(maskMobile(null)).toBe('')
    expect(maskEmail('alice@example.com')).toBe('al****@example.com')
    expect(maskEmail('a@example.com')).toBe('a****@example.com')
    expect(maskEmail('a****@example.com')).toBe('a****@example.com')
    expect(maskEmail('')).toBe('')
  })

  it('deliveryEmailHint：已绑邮箱提示已同步发送，未绑邮箱引导去账号与安全绑定且无禁用符号', () => {
    const bound = deliveryEmailHint('alice@example.com')
    expect(bound.bound).toBe(true)
    expect(bound.title).toContain('al****@example.com')
    expect(bound.actionTo).toBeUndefined()

    const unbound = deliveryEmailHint(null)
    expect(unbound.bound).toBe(false)
    expect(unbound.actionLabel).toBe('绑定邮箱')
    expect(unbound.actionTo).toBe('/account/security')
    expect(bound.title + unbound.title + (unbound.actionLabel ?? '')).not.toMatch(/[·—「」『』]|\p{Extended_Pictographic}/u)
  })

  it('login.vue：验证码登录支持手机号或邮箱自动分流，密码登录支持手机号 / 邮箱 / 用户名', () => {
    const src = readFileSync(join(pagesDir, 'login.vue'), 'utf8')
    expect(src).toContain('手机号或邮箱')
    expect(src).toContain('手机号 / 邮箱 / 用户名')
    expect(src).toContain('sendLoginEmail')
    expect(src).toContain('emailLogin')
    expect(src).toContain('detectLoginTarget')
  })

  it('account/security.vue 与 account/index.vue：同时展示手机号与邮箱状态并支持滑块发码绑定', () => {
    const security = readFileSync(join(pagesDir, 'account/security.vue'), 'utf8')
    expect(security).toContain('电子邮箱')
    expect(security).toContain('绑定邮箱')
    expect(security).toContain('绑定手机号')
    expect(security).toContain('sendBindEmail')
    expect(security).toContain('bindEmail')
    expect(security).toContain('sendBindSms')
    expect(security).toContain('bindMobile')
    expect(security).toContain('SliderVerify')

    const index = readFileSync(join(pagesDir, 'account/index.vue'), 'utf8')
    expect(index).toContain('maskEmail')
    expect(index).toContain('maskMobile')

    const payResult = readFileSync(join(pagesDir, 'pay/result.vue'), 'utf8')
    const cardInstall = readFileSync(join(pagesDir, '../components/CardInstall.vue'), 'utf8')
    expect(payResult).toContain('deliveryEmailHint')
    expect(cardInstall).toContain('deliveryEmailHint')
  })

  it('isValidMobile 与 isValidEmail 边界校验，且改动文件不含禁用符号', () => {
    expect(isValidMobile('13800138000')).toBe(true)
    expect(isValidMobile('23800138000')).toBe(false)
    expect(isValidEmail('user@domain.co.jp')).toBe(true)
    expect(isValidEmail('bad@domain')).toBe(false)

    const checkedFiles = [
      join(pagesDir, 'login.vue'),
      join(pagesDir, 'account/security.vue'),
      join(pagesDir, 'account/index.vue'),
      join(pagesDir, 'pay/result.vue'),
      join(pagesDir, '../components/CardInstall.vue'),
      join(pagesDir, '../components/SliderVerify.vue'),
      join(pagesDir, '../layouts/default.vue'),
      join(pagesDir, '../utils/account.ts'),
      join(pagesDir, '../utils/site.ts'),
      join(pagesDir, '../services/passport.ts'),
    ]
    for (const file of checkedFiles) {
      const codeOnly = readFileSync(file, 'utf8')
        .split('\n')
        .filter((line) => !/^\s*(\/\/|\/\*|\*|<!--)/.test(line))
        .join('\n')
        .replace(/©/g, '')
      expect(codeOnly, file).not.toMatch(/[·—「」『』]|\p{Extended_Pictographic}/u)
    }
  })
})
