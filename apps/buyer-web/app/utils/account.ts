// 账户页纯函数：认领渠道订单与提现的输入检查（最终以后端为准）、推广链接、页签数量标签
import { formatFen } from './money'

/** 页签名后跟数量，没有才只写名字 */
export function countLabel(label: string, count: number | undefined): string {
  return count ? `${label} ${count}` : label
}

/** 与后端 Phones.normalize 同口径：去空格、横线、括号与 +86 */
export function normalizePhone(raw: string): string {
  return String(raw ?? '').trim().replace(/[\s\-()]/g, '').replace(/^\+?(0086|86)(?=\d{11}$)/, '')
}

export function claimInputError(orderNo: string, phone: string): string | null {
  if (!String(orderNo ?? '').trim()) return '请填写渠道订单号'
  if (!String(phone ?? '').trim()) return '请填写下单手机号'
  return /^\d{11}$/.test(normalizePhone(phone)) ? null : '请填写 11 位下单手机号'
}

export function yuanToFen(yuan: string): number {
  return Math.round(Number((Number(yuan) * 100).toFixed(6)))
}

export interface WithdrawForm {
  amountYuan: string
  method: string
  name: string
  account: string
}

export const WITHDRAW_METHODS = [
  { value: 'ALIPAY', label: '支付宝' },
  { value: 'WECHAT', label: '微信' },
  { value: 'BANK', label: '银行卡' },
]

/** 空串为可提交 */
export function withdrawFormError(form: WithdrawForm, summary: { availableFen: number, minWithdrawFen: number }): string {
  const raw = String(form.amountYuan ?? '').trim()
  if (!raw) return '请填写提现金额'
  if (!/^\d+(\.\d{1,2})?$/.test(raw)) return Number.isFinite(Number(raw)) ? '金额最多两位小数' : '请填写正确的金额'
  const fen = yuanToFen(raw)
  if (fen < summary.minWithdrawFen) return `最低提现 ${formatFen(summary.minWithdrawFen).slice(1)} 元`
  if (fen > summary.availableFen) return `最多可提 ${formatFen(summary.availableFen).slice(1)} 元`
  if (!form.method) return '请选择收款方式'
  if (!String(form.name ?? '').trim()) return '请填写收款人姓名'
  if (!String(form.account ?? '').trim()) return '请填写收款账号'
  return ''
}

/** 壳分销：访客带 distributionId 进站（无问号纯路径 /r/:id，避免社交与短信渠道从 ? 处断链），登录后绑定到该分销员 */
export function promotionLink(siteOrigin: string, distributionId: string): string {
  return `${siteOrigin.replace(/\/$/, '')}/r/${encodeURIComponent(distributionId)}`
}

/** 从路由参数 /r/:distributionId 或旧查询参数 ?distributionId= 提取分销员 ID */
export function extractDistributionIdFromRoute(route: {
  params?: Record<string, unknown>
  query?: Record<string, unknown>
}): string | null {
  const fromParam = route?.params?.distributionId
  if (typeof fromParam === 'string' && fromParam.trim()) return fromParam.trim()
  const fromQuery = route?.query?.distributionId
  if (typeof fromQuery === 'string' && fromQuery.trim()) return fromQuery.trim()
  return null
}

/** 登录页初始页签：仅 ?tab=password 切到密码登录，其余一律默认验证码登录 */
export function resolveLoginTab(tab: unknown): 'sms' | 'password' {
  return tab === 'password' ? 'password' : 'sms'
}

export const MOBILE_RE = /^1\d{10}$/
export const EMAIL_RE = /^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$/

export function isValidMobile(raw: string): boolean {
  return MOBILE_RE.test(String(raw ?? '').trim())
}

export function isValidEmail(raw: string): boolean {
  return EMAIL_RE.test(String(raw ?? '').trim())
}

export type LoginTarget = { kind: 'mobile', value: string } | { kind: 'email', value: string }

/** 自动识别验证码登录输入：11 位手机号走短信，合法邮箱走小写邮箱，其余返回 null */
export function detectLoginTarget(raw: string): LoginTarget | null {
  const trimmed = String(raw ?? '').trim()
  if (MOBILE_RE.test(trimmed)) return { kind: 'mobile', value: trimmed }
  if (EMAIL_RE.test(trimmed)) return { kind: 'email', value: trimmed.toLowerCase() }
  return null
}

export function maskMobile(mobile?: string | null): string {
  const v = String(mobile ?? '').trim()
  if (!v) return ''
  return MOBILE_RE.test(v) ? `${v.slice(0, 3)}****${v.slice(7)}` : v
}

export function maskEmail(email?: string | null): string {
  const v = String(email ?? '').trim()
  if (!v) return ''
  const at = v.indexOf('@')
  if (at <= 0 || v.includes('*')) return v
  const local = v.slice(0, at)
  const domain = v.slice(at)
  const prefix = local.length <= 2 ? local.slice(0, 1) : local.slice(0, 2)
  return `${prefix}****${domain}`
}

export interface DeliveryEmailHint {
  bound: boolean
  title: string
  actionLabel?: string
  actionTo?: string
}

export function deliveryEmailHint(email?: string | null): DeliveryEmailHint {
  const masked = maskEmail(email)
  if (masked) {
    return {
      bound: true,
      title: `eSIM 安装二维码已同步发送至绑定邮箱 ${masked}`,
    }
  }
  return {
    bound: false,
    title: '绑定电子邮箱后，eSIM 安装二维码将同步发送至邮箱备查',
    actionLabel: '绑定邮箱',
    actionTo: '/account/security',
  }
}

