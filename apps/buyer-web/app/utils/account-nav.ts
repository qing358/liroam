// 用户中心导航：壳左菜单、手机 /account 列表、AccountMenu 共用的唯一来源。URL 沿用现有路由，不新增
export const ACCOUNT_HOME = '/cards'

/** 与 Tailwind md 断点一致：从这个宽度起显示左菜单 */
export const ACCOUNT_DESKTOP_QUERY = '(min-width: 768px)'

export type AccountNavKey = 'cards' | 'orders' | 'claim' | 'commission' | 'messages' | 'addresses' | 'security' | 'help'

export interface AccountNavItem {
  key: AccountNavKey
  label: string
  icon: string
  to: string
  badge?: number
}

export interface AccountNavOptions {
  /** 「我的佣金」只给分销员 */
  agent: boolean
  unread?: number
}

export function accountNav({ agent, unread = 0 }: AccountNavOptions): AccountNavItem[] {
  return [
    { key: 'cards', label: '我的卡', icon: 'i-lucide-card-sim', to: '/cards' },
    { key: 'orders', label: '我的订单', icon: 'i-lucide-receipt-text', to: '/orders' },
    { key: 'claim', label: '认领渠道订单', icon: 'i-lucide-ticket-check', to: '/account/claim' },
    ...(agent ? [{ key: 'commission', label: '我的佣金', icon: 'i-lucide-hand-coins', to: '/account/commission' } satisfies AccountNavItem] : []),
    { key: 'messages', label: '消息', icon: 'i-lucide-bell', to: '/account/messages', ...(unread > 0 ? { badge: unread } : {}) },
    { key: 'addresses', label: '收货地址', icon: 'i-lucide-map-pin', to: '/account/addresses' },
    { key: 'security', label: '账号与安全', icon: 'i-lucide-shield-check', to: '/account/security' },
    { key: 'help', label: '帮助与客服', icon: 'i-lucide-life-buoy', to: '/help' },
  ]
}

/** 当前路径所属菜单项；按路径段匹配，壳外路径为 null */
export function accountNavActive(path: string): AccountNavKey | null {
  const all = accountNav({ agent: true })
  return all.find((i) => path === i.to || path.startsWith(`${i.to}/`))?.key ?? null
}

/** PC 上 /account 没有独立内容，直接进我的卡；手机保留菜单列表页。返回要跳转的路径或 null */
export function accountHomeRedirect(path: string, desktop: boolean): string | null {
  return desktop && path.replace(/\/+$/, '') === '/account' ? ACCOUNT_HOME : null
}

export interface AccountOverview {
  cards?: number
  unpaid?: number
  unread?: number
}

export function accountCounts(o: AccountOverview) {
  return [
    { label: '我的卡', value: o.cards, to: '/cards' },
    { label: '待付款', value: o.unpaid, to: '/orders?tab=1' },
    { label: '未读消息', value: o.unread, to: '/account/messages' },
  ]
}
