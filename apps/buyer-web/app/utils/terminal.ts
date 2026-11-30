// 终端类型与前台支付方式的唯一定义处：买家终端标识传给后端收银路由，具体通道与调起动作完全由后端动态路由决定。

export type Terminal = 'PC' | 'H5' | 'WECHAT'

/** 壳 `ClientTypeEnum`（登录与建交易接口仅认 PC / H5，微信内置浏览器归入 H5） */
export type ShellClientType = 'PC' | 'H5'

/** 动态收银路由终端枚举（与后端 `PaymentTerminal` 对齐） */
export type CashierTerminal = 'PC' | 'H5' | 'WECHAT_H5'

/** 前台支付方式枚举（与后端 `PaymentMethod` 对齐，严禁掺入底层收单通道标识） */
export type PaymentMethod = 'WECHAT' | 'ALIPAY' | 'UNIONPAY' | 'WALLET'

/** 动态收银返回动作类型（与后端 `PaymentActionType` 对齐） */
export type PaymentAction = 'qrcode' | 'redirect' | 'form' | 'jsapi' | 'direct'

export interface CashierMethodOption {
  method: string
  label?: string
  sortOrder?: number
}

export const PAYMENT_METHOD_LABEL: Record<PaymentMethod, string> = {
  WECHAT: '微信支付',
  ALIPAY: '支付宝',
  UNIONPAY: '云闪付',
  WALLET: '账户余额',
}

export const PAYMENT_LABELS = PAYMENT_METHOD_LABEL

export const PAYMENT_MARKS: Record<PaymentMethod, string> = {
  WECHAT: '微',
  ALIPAY: '支',
  UNIONPAY: '云',
  WALLET: '余',
}

export const PAYMENT_QR_HINTS: Record<Exclude<PaymentMethod, 'WALLET'>, string> = {
  WECHAT: '打开微信扫一扫，扫码完成支付',
  ALIPAY: '请使用支付宝扫一扫完成支付',
  UNIONPAY: '请使用云闪付 App 扫一扫完成支付',
}

export function detectTerminal(userAgent: string | undefined): Terminal {
  const ua = userAgent ?? ''
  if (/MicroMessenger/i.test(ua)) return 'WECHAT'
  if (/Android|iPhone|iPad|iPod|Mobile|HarmonyOS/i.test(ua)) return 'H5'
  return 'PC'
}

export function shellClientType(terminal: Terminal): ShellClientType {
  return terminal === 'PC' ? 'PC' : 'H5'
}

export function cashierTerminal(terminal: Terminal): CashierTerminal {
  if (terminal === 'PC') return 'PC'
  if (terminal === 'WECHAT') return 'WECHAT_H5'
  return 'H5'
}

export function isKnownPaymentMethod(value: string): value is PaymentMethod {
  return Object.hasOwn(PAYMENT_METHOD_LABEL, value)
}

/** 按后端 `tradeDetail` 下发的可用列表与排序渲染前台支付方式，过滤未知项并去重 */
export function visibleMethods(
  support: readonly string[],
  _terminal?: Terminal,
  methods?: readonly CashierMethodOption[],
): PaymentMethod[] {
  const rawList = methods && methods.length > 0
    ? [...methods]
        .sort((a, b) => (a.sortOrder ?? 0) - (b.sortOrder ?? 0))
        .map(item => item.method)
    : support

  const seen = new Set<PaymentMethod>()
  const result: PaymentMethod[] = []
  for (const item of rawList) {
    if (isKnownPaymentMethod(item) && !seen.has(item)) {
      seen.add(item)
      result.push(item)
    }
  }
  return result
}

const CHECKOUT_CHOICES: Record<Terminal, PaymentMethod[]> = {
  PC: ['WECHAT', 'ALIPAY', 'UNIONPAY', 'WALLET'],
  H5: ['WECHAT', 'ALIPAY', 'UNIONPAY', 'WALLET'],
  WECHAT: ['WECHAT', 'UNIONPAY', 'WALLET'],
}

/** 确认订单页（建交易前尚无交易单号）的预选方式；最终可用列表以收银台 `tradeDetail.support` 为准 */
export function paymentChoices(terminal: Terminal): PaymentMethod[] {
  return [...CHECKOUT_CHOICES[terminal]]
}

export function preferredMethod(available: readonly PaymentMethod[], candidate: string | undefined): PaymentMethod | null {
  if (!candidate || !isKnownPaymentMethod(candidate)) return null
  return available.includes(candidate) ? candidate : null
}

export function paymentHint(terminal: Terminal, method: PaymentMethod): string | undefined {
  if (method === 'WECHAT') return terminal === 'PC' ? '支持微信扫码完成付款' : '调起微信完成付款'
  if (method === 'UNIONPAY') return terminal === 'PC' ? '支持云闪付 App 扫码付款' : '支持云闪付 App 或银联在线付款'
  return undefined
}
