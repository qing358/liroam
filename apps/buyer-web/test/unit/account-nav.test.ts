import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  ACCOUNT_HOME,
  accountCounts,
  accountHomeRedirect,
  accountNav,
  accountNavActive,
} from '../../app/utils/account-nav'

const labels = (agent: boolean, unread = 0) => accountNav({ agent, unread }).map((i) => i.label)

describe('accountNav 菜单项', () => {
  it('非分销员：我的卡、订单、认领、消息、地址、安全、帮助，没有佣金', () => {
    expect(labels(false)).toEqual(['我的卡', '我的订单', '认领渠道订单', '消息', '收货地址', '账号与安全', '帮助与客服'])
  })

  it('分销员：佣金排在认领之后', () => {
    expect(labels(true)).toEqual(['我的卡', '我的订单', '认领渠道订单', '我的佣金', '消息', '收货地址', '账号与安全', '帮助与客服'])
  })

  it('路径与现有 URL 一致，不新增路由', () => {
    const to = Object.fromEntries(accountNav({ agent: true }).map((i) => [i.label, i.to]))
    expect(to).toMatchObject({
      我的卡: '/cards',
      我的订单: '/orders',
      认领渠道订单: '/account/claim',
      我的佣金: '/account/commission',
      消息: '/account/messages',
      收货地址: '/account/addresses',
      账号与安全: '/account/security',
      帮助与客服: '/help',
    })
  })

  it('未读数大于 0 才给消息加角标', () => {
    const badge = (unread: number) => accountNav({ agent: false, unread }).find((i) => i.label === '消息')!.badge
    expect(badge(0)).toBeUndefined()
    expect(badge(3)).toBe(3)
    expect(accountNav({ agent: false, unread: 3 }).filter((i) => i.badge !== undefined)).toHaveLength(1)
  })
})

describe('accountNavActive 当前项', () => {
  it('列表与详情都高亮所属项', () => {
    expect(accountNavActive('/cards')).toBe('cards')
    expect(accountNavActive('/cards/123')).toBe('cards')
    expect(accountNavActive('/orders')).toBe('orders')
    expect(accountNavActive('/orders/SN001')).toBe('orders')
    expect(accountNavActive('/account/claim')).toBe('claim')
    expect(accountNavActive('/account/commission')).toBe('commission')
    expect(accountNavActive('/account/messages')).toBe('messages')
    expect(accountNavActive('/account/addresses')).toBe('addresses')
    expect(accountNavActive('/account/security')).toBe('security')
  })

  it('按路径段匹配，不被前缀相同的路径误中；壳外路径无高亮', () => {
    expect(accountNavActive('/cardsx')).toBeNull()
    expect(accountNavActive('/orders-old')).toBeNull()
    expect(accountNavActive('/account')).toBeNull()
    expect(accountNavActive('/esim/jp')).toBeNull()
  })
})

describe('accountHomeRedirect', () => {
  it('PC 的 /account 去我的卡，手机留在菜单列表页', () => {
    expect(ACCOUNT_HOME).toBe('/cards')
    expect(accountHomeRedirect('/account', true)).toBe('/cards')
    expect(accountHomeRedirect('/account/', true)).toBe('/cards')
    expect(accountHomeRedirect('/account', false)).toBeNull()
  })

  it('子页与其它路径不跳转', () => {
    for (const p of ['/account/messages', '/account/claim', '/cards', '/', '/accounting']) {
      expect(accountHomeRedirect(p, true)).toBeNull()
    }
  })
})

describe('accountCounts 三个计数', () => {
  it('我的卡、待付款、未读消息，链接沿用现有入口；缺数据时为 undefined', () => {
    expect(accountCounts({ cards: 4, unpaid: 1, unread: 2 })).toEqual([
      { label: '我的卡', value: 4, to: '/cards' },
      { label: '待付款', value: 1, to: '/orders?tab=1' },
      { label: '未读消息', value: 2, to: '/account/messages' },
    ])
    expect(accountCounts({}).map((c) => c.value)).toEqual([undefined, undefined, undefined])
  })
})

describe('同源：壳左菜单与手机列表都读 accountNav', () => {
  const component = (name: string) => readFileSync(join(import.meta.dirname, '../../app/components', name), 'utf8')

  it('AccountShell 与 AccountMenu 引用 accountNav，自己不再写路径', () => {
    for (const name of ['AccountShell.vue', 'AccountMenu.vue']) {
      const src = component(name)
      expect(src, name).toMatch(/accountNav\(/)
      expect(src, name).not.toMatch(/['"]\/account\/(claim|messages|addresses|security|commission)['"]/)
    }
  })
})
