// 账户相关接口：站内消息、认领渠道订单、我的佣金（自研 /buyer/liroam/**）；分销关系与密码（壳）
import { md5 } from 'js-md5'
import type { BuyerApi } from '~/utils/buyer-api'
import { normalizePhone, yuanToFen, type WithdrawForm } from '../utils/account'
import type { Inbox } from '~/utils/cards'

export const notifications = (api: BuyerApi) =>
  api.get<Inbox>('/buyer/liroam/notifications', { auth: 'required' })

export const markNotificationsRead = (api: BuyerApi) =>
  api.post<Inbox>('/buyer/liroam/notifications/read', { json: {}, auth: 'required' })

/** 手机号须是当前账号绑定的手机号；认领后整单的卡进「我的卡」 */
export const claimChannelOrder = (api: BuyerApi, orderNo: string, phone: string) =>
  api.post<{ externalOrderId: string, cardCount: number }>('/buyer/liroam/channel-orders/claim', {
    json: { orderNo: orderNo.trim(), phone: normalizePhone(phone) },
    auth: 'required',
  })

/** 非分销员只有 agent = false */
export interface AgentSummary {
  agent: boolean
  agentName: string | null
  pendingFen: number
  settleableFen: number
  withdrawnFen: number
  inFlightFen: number
  availableFen: number
  minWithdrawFen: number
  approvalRequired: boolean
}

export interface CommissionEntry {
  id: number
  sourceLineRef: string
  type: string
  typeText: string
  amountFen: number
  status: string
  statusText: string
  createdAt: string
}

export interface Withdrawal {
  id: number
  amountFen: number
  status: string
  statusText: string
  payeeMasked: string
  note: string | null
  createdAt: string
  paidAt: string | null
}

export const agentSummary = (api: BuyerApi) =>
  api.get<AgentSummary>('/buyer/liroam/agent/summary', { auth: 'required' })

export const commissionEntries = (api: BuyerApi, pageNumber = 1) =>
  api.get<{ records: CommissionEntry[], total: number }>('/buyer/liroam/agent/entries', { query: { pageNumber, pageSize: 20 }, auth: 'required' })

export const myWithdrawals = (api: BuyerApi) =>
  api.get<Withdrawal[]>('/buyer/liroam/agent/withdrawals', { auth: 'required' })

export const applyWithdrawal = (api: BuyerApi, form: WithdrawForm) =>
  api.post<Withdrawal>('/buyer/liroam/agent/withdrawals', {
    json: { amountFen: yuanToFen(form.amountYuan), method: form.method, name: form.name.trim(), account: form.account.trim() },
    auth: 'required',
  })

/** 当前买家的壳分销员记录；id 即推广链接里的 distributionId */
export const myDistribution = (api: BuyerApi) =>
  api.get<{ id: string } | null>('/buyer/distribution/distribution', { auth: 'required' })

export const bindDistribution = (api: BuyerApi, distributionId: string) =>
  api.get<unknown>(`/buyer/distribution/distribution/bindingDistribution/${encodeURIComponent(distributionId)}`, { auth: 'required' })

/** 壳密码一律 md5 后提交（与密码登录同口径） */
export const modifyPassword = (api: BuyerApi, oldPassword: string, newPassword: string) =>
  api.put<unknown>('/buyer/passport/member/modifyPass', { form: { password: md5(oldPassword), newPassword: md5(newPassword) }, auth: 'required' })

/** 验证码注册的账号还没有密码时可直接设置 */
export const canInitPassword = (api: BuyerApi) =>
  api.put<boolean>('/buyer/passport/member/canInitPassword', { auth: 'required' })

export const initPassword = (api: BuyerApi, password: string) =>
  api.put<unknown>('/buyer/passport/member/initPassword', { form: { password: md5(password) }, auth: 'required' })

export {
  VERIFICATION_BIND_EMAIL,
  VERIFICATION_BIND_MOBILE,
  bindEmail,
  bindMobile,
  sendBindEmail,
  sendBindSms,
} from './passport'

