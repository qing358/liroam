// 我的卡页面的纯函数：分组、激活信息、iPhone 一键安装、退款内容与进度。卡的状态文案、余量、能否加包 / 退款都来自卡投影，这里不重算
import type { CardView, CredentialView, RefundCaseView } from '~/services/cards'

export type CardGroup = 'active' | 'install' | 'shipping' | 'ended'

export const CARD_GROUPS: { key: CardGroup, label: string }[] = [
  { key: 'active', label: '使用中' },
  { key: 'install', label: '待安装' },
  { key: 'shipping', label: '配送中' },
  { key: 'ended', label: '已结束' },
]

const ENDED = new Set(['EXPIRED', 'CANCELLED', 'TERMINATED'])
const ACTIVE = new Set(['IN_USE', 'SUSPENDED'])

/** 卡状态见 CardAssetStatus：激活前 eSIM / 软卡待安装、实体卡配送中 */
export function cardGroup(card: Pick<CardView, 'status' | 'form'>): CardGroup {
  if (ENDED.has(card.status)) return 'ended'
  if (ACTIVE.has(card.status)) return 'active'
  return card.form === 'PHYSICAL' ? 'shipping' : 'install'
}

const BEFORE_DELIVERY = new Set(['CREATED', 'ALLOCATED', 'PROVISIONED', 'EXCEPTION'])

/** 已交付（激活码已发或实体卡已寄出）；之前都是「开通中 / 待交付」 */
export function cardDelivered(card: Pick<CardView, 'status'>): boolean {
  return !BEFORE_DELIVERY.has(card.status)
}

export interface Credential {
  /** 完整激活信息（二维码内容）；裸激活码时为空 */
  lpa: string
  smdpAddress: string
  activationCode: string
  confirmationCode: string
}

/** GSMA SGP.22 激活码：LPA:1$SM-DP+ 地址$激活码$$确认码，按位置取段 */
export function parseCredential(view: CredentialView | null | undefined): Credential | null {
  if (!view || view.kind === 'SHIPMENT') return null
  const payload = String(view.payload ?? '').trim()
  if (!payload) return null
  if (view.kind === 'ACTIVATION_CODE') return { lpa: '', smdpAddress: '', activationCode: payload, confirmationCode: '' }
  const parts = payload.split('$')
  const isLpa = /^LPA:/i.test(parts[0] ?? '') && parts.length >= 3
  return {
    lpa: payload,
    smdpAddress: isLpa ? parts[1] ?? '' : '',
    activationCode: isLpa ? parts[2] ?? '' : '',
    confirmationCode: isLpa ? parts[4] ?? '' : '',
  }
}

function iosVersion(userAgent: string): [number, number] | null {
  const m = /(?:iPhone|iPad|iPod)[^)]*? OS (\d+)_(\d+)/.exec(userAgent)
  return m ? [Number(m[1]), Number(m[2])] : null
}

/**
 * Apple eSIM 安装通用链接（iOS & iPadOS 17.5 Release Notes「eSIM」：iOS 17.4 起可用，按 iOS UA 决定是否提供，carddata 即二维码里的激活码）。
 * 激活信息只允许 SGP.22 的字符集，免得拼坏链接。
 */
export function iosInstallLink(lpa: string, userAgent: string | undefined): string | null {
  const version = iosVersion(userAgent ?? '')
  if (!version || version[0] < 17 || (version[0] === 17 && version[1] < 4)) return null
  if (!/^LPA:1\$[A-Za-z0-9.\-$:]+$/.test(lpa)) return null
  return `https://esimsetup.apple.com/esim_qrcode_provisioning?carddata=${lpa}`
}

export interface RefundTarget {
  /** null 为整卡 */
  cardPlanId: number | null
  label: string
  hint: string
}

/** 退款内容：整卡看 canRefund（渠道卡没有）；加包只列未取消的，首购套餐随整卡退。退款处理中不能再申请 */
export function refundTargets(card: CardView): RefundTarget[] {
  if (card.refundHold) return []
  const targets: RefundTarget[] = card.canRefund ? [{ cardPlanId: null, label: '整张卡', hint: '退款后这张卡停止使用' }] : []
  for (const p of card.plans) {
    if (p.topUp && p.status !== 'CANCELLED') targets.push({ cardPlanId: p.id, label: `加包 ${p.name}`, hint: '只退这个加包，卡照常使用' })
  }
  return targets
}

export const REFUND_REASONS = ['行程取消', '手机不支持', '无法安装或上网', '买错了', '其它'] as const

export type StepState = 'done' | 'now' | 'todo'

export interface RefundProgress {
  steps: { label: string, state: StepState, note?: string }[]
  rejected: boolean
  finished: boolean
}

/** 退款单状态（K6）：HELD 待审核 → APPROVED / EXECUTING 审核通过、处理中 → REFUNDING 原路退回中 → DONE；RELEASED 未通过 */
export function refundProgress(c: RefundCaseView): RefundProgress {
  const submitted = { label: '已提交', state: 'done' as StepState, note: c.createdText }
  if (c.status === 'RELEASED') {
    return { steps: [submitted, { label: '审核未通过', state: 'done' }], rejected: true, finished: true }
  }
  const reached = { HELD: 1, APPROVED: 2, EXECUTING: 2, REFUNDING: 2, DONE: 4 }[c.status] ?? 1
  const now = c.status === 'HELD' ? 1 : c.status === 'REFUNDING' ? 2 : -1
  const labels: [string, string?][] = [['已提交'], ['审核通过'], ['退款中', '正在原路退回'], ['已退款']]
  const steps = labels.map(([label, note], i) => {
    const state: StepState = i === now ? 'now' : i < reached ? 'done' : 'todo'
    return { label, state, note: i === 0 ? c.createdText : state === 'now' ? note : undefined }
  })
  return { steps, rejected: false, finished: c.status === 'DONE' }
}

export interface Inbox {
  unread: number
  items: { id: number, kind: string, cardAssetId: number | null, title: string, body: string, read: boolean, createdAt: string }[]
}

export const EXPIRY_REMIND = 'EXPIRY_REMIND'

/** 「我的卡」顶部到期提醒：未读的到期提醒，每张卡只留最新一条（items 按时间倒序） */
export function expiryNotices(inbox: Inbox | null | undefined): { id: number, cardAssetId: number | null, text: string }[] {
  const seen = new Set<number | null>()
  const notices: { id: number, cardAssetId: number | null, text: string }[] = []
  for (const item of inbox?.items ?? []) {
    if (item.kind !== EXPIRY_REMIND || item.read || seen.has(item.cardAssetId)) continue
    seen.add(item.cardAssetId)
    notices.push({ id: item.id, cardAssetId: item.cardAssetId, text: item.body })
  }
  return notices
}
