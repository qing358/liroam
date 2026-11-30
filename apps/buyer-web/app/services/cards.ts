// 自研「我的卡」接口（buyer-api /buyer/liroam/cards/**、/buyer/liroam/refunds）：卡投影与文案由后端 CardViewProjector 定，前端只展示
import type { BuyerApi } from '~/utils/buyer-api'

export interface PlanView {
  id: number
  name: string
  topUp: boolean
  status: string
  statusText: string
  remainingText: string
  voiceRemainingText: string | null
  smsRemainingText: string | null
  voiceUsageText: string | null
  smsUsageText: string | null
  expiresText: string
}

export interface CardView {
  id: number
  cardNo: string
  /** 上游产品名，买家侧不展示；买家看 displayName */
  productName: string
  /** 买家可见卡名「日本 eSIM 7 天 5GB」，各表面唯一出口，由后端投影给出 */
  displayName: string
  usageRegionName: string | null
  form: string
  formText: string
  formGuide: string | null
  status: string
  statusText: string
  remainingText: string
  /** 可用套餐总量；不限量或没有可用套餐为 null */
  totalText: string | null
  /** 剩余百分比 0–100；不限量或没有可用套餐为 null */
  remainingPercent: number | null
  lowData: boolean
  expiresText: string
  /** 如「还剩 4 天」；未开始计时或已到期为 null */
  daysLeftText: string | null
  updatedText: string
  canTopUp: boolean
  canRefund: boolean
  refundHold: boolean
  iccidLast4: string | null
  orderSn: string | null
  fromChannel: boolean
  capabilityText: string
  voiceRemainingText: string | null
  smsRemainingText: string | null
  kycStatus: string
  kycText: string
  kycBlocking: boolean
  canDeclareKyc: boolean
  plans: PlanView[]
}

/** kind：LPA / QR（完整激活信息）、ACTIVATION_CODE（裸激活码）、SHIPMENT（实体卡物流） */
export interface CredentialView {
  kind: string
  payload: string | null
  channel?: string
  deliveredText?: string
  logisticsCompany?: string | null
  logisticsNo?: string | null
}

export interface TrackingView {
  logisticsCompany: string | null
  logisticsNo: string | null
  shippedText: string | null
  /** 没有轨迹时给买家的提示 */
  message: string | null
  events: { timeText: string, description: string }[]
}

export interface TopUpOption {
  skuId: string
  goodsId: string
  name: string
  priceFen: number
}

export interface TopUpIntent {
  intentId: number
  skuId: string
  goodsId: string
}

export interface RefundCaseView {
  id: number
  cardAssetId: number
  /** null 为整卡退款 */
  cardPlanId: number | null
  status: string
  statusText: string
  decision: string
  decisionText: string
  refundFen: number
  reason: string | null
  createdText: string
}

const card = (id: number | string) => `/buyer/liroam/cards/${encodeURIComponent(String(id))}`

export const listCards = (api: BuyerApi) =>
  api.get<CardView[]>('/buyer/liroam/cards', { auth: 'required' })

/** 订单的卡区块（K4）：同一卡投影由服务端按订单号过滤（本人的；加包订单的卡归原订单） */
export const cardsOfOrder = (api: BuyerApi, orderSn: string) =>
  api.get<CardView[]>('/buyer/liroam/cards', { query: { orderSn }, auth: 'required' })

/** 详情接口顺带排一次用量刷新（有冷却） */
export const getCard = (api: BuyerApi, id: number | string) =>
  api.get<CardView>(card(id), { auth: 'required' })

/** 每次查看后端都留痕；result 为 null 表示还没有可看的激活码 */
export const cardCredential = (api: BuyerApi, id: number | string) =>
  api.get<CredentialView | null>(`${card(id)}/credential`, { auth: 'required' })

export const cardTracking = (api: BuyerApi, id: number | string) =>
  api.get<TrackingView | null>(`${card(id)}/tracking`, { auth: 'required' })

export const declareKyc = (api: BuyerApi, id: number | string) =>
  api.post<CardView>(`${card(id)}/kyc-declaration`, { json: {}, auth: 'required' })

export const topUpOptions = (api: BuyerApi, id: number | string) =>
  api.get<TopUpOption[]>(`${card(id)}/topup-options`, { auth: 'required' })

export const openTopUpIntent = (api: BuyerApi, id: number | string, skuId: string) =>
  api.post<TopUpIntent>(`${card(id)}/topup-intents`, { json: { skuId }, auth: 'required' })

/** 登记选卡意图后走壳立即购买；下单时后端按意图把加包挂到这张卡 */
export const topUpCheckoutPath = (intent: TopUpIntent) =>
  `/checkout?skuId=${encodeURIComponent(intent.skuId)}&num=1`

export const applyRefund = (api: BuyerApi, id: number | string, body: { reason: string, cardPlanId?: number }) =>
  api.post<RefundCaseView>(`${card(id)}/refund`, { json: body, auth: 'required' })

/** 本人退款单，id 倒序（K6 买家读接口，WS6 提供） */
export const listRefunds = (api: BuyerApi, cardId?: number | string) =>
  api.get<RefundCaseView[]>('/buyer/liroam/refunds', { query: cardId === undefined ? {} : { cardId }, auth: 'required' })
