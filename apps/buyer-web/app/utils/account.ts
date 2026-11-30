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

/** 壳分销：访客带 distributionId 进站，登录后绑定到该分销员 */
export function promotionLink(siteOrigin: string, distributionId: string): string {
  return `${siteOrigin.replace(/\/$/, '')}/?distributionId=${encodeURIComponent(distributionId)}`
}

/** 登录页初始页签：仅 ?tab=password 切到密码登录，其余一律默认验证码登录 */
export function resolveLoginTab(tab: unknown): 'sms' | 'password' {
  return tab === 'password' ? 'password' : 'sms'
}

