// 壳订单接口（buyer-api /buyer/order/order/**）
import type { BuyerApi } from '~/utils/buyer-api'

export interface OrderItem {
  sn: string
  skuId: string
  name: string
  num: string | number
  image?: string
  goodsPrice?: number
}

export interface OrderSummary {
  sn: string
  flowPrice: number
  createTime: string
  orderStatus: string
  payStatus: string
  /** 壳 OrderTypeEnum：NORMAL 实物（实体卡）、VIRTUAL 虚拟（eSIM / 软卡） */
  orderType?: string
  orderItems: OrderItem[]
}

export interface OrderPage {
  records: OrderSummary[]
  total: number
}

export interface OrderDetail {
  order: {
    sn: string
    tradeSn: string
    /** 壳 OrderTypeEnum：NORMAL 实物（实体卡）、VIRTUAL 虚拟（eSIM / 软卡） */
    orderType: string
    orderStatus: string
    deliverStatus?: string
    createTime: string
    paymentTime?: string
    flowPrice: number
    goodsPrice: number
    freightPrice: number
    logisticsName?: string
    logisticsNo?: string
  }
  orderItems: { sn: string, goodsName: string, num: number, goodsPrice: number, subTotal?: number }[]
  orderStatusValue: string
  paymentMethodValue?: string
  allowOperationVO?: { cancel?: boolean, pay?: boolean, showLogistics?: boolean }
}

const PAGE_SIZE = 10

export const listOrders = (api: BuyerApi, { tag, pageNumber = 1 }: { tag?: string, pageNumber?: number }) =>
  api.get<OrderPage>('/buyer/order/order', { query: { tag, pageNumber, pageSize: PAGE_SIZE }, auth: 'required' })

export const orderDetail = (api: BuyerApi, sn: string) =>
  api.get<OrderDetail>(`/buyer/order/order/${encodeURIComponent(sn)}`, { auth: 'required' })

export const cancelOrder = (api: BuyerApi, sn: string, reason: string) =>
  api.post<unknown>(`/buyer/order/order/${encodeURIComponent(sn)}/cancel`, { form: { reason }, auth: 'required' })
