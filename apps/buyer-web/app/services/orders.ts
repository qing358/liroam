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
  /** 壳 OrderTypeEnum；旅行卡履约强制 NORMAL，不能当形态 */
  orderType?: string
  /** 卡形态 CardForm：PHYSICAL / ESIM / SOFT（投影补齐） */
  form?: string
  /** 壳 GoodsTypeEnum；无 form 时 PHYSICAL_GOODS 视为实体卡 */
  goodsType?: string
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
    /** 壳 OrderTypeEnum；旅行卡履约强制 NORMAL，不能当形态 */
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
    /** 卡形态；与详情根上 form 同口径，投影只增 */
    form?: string
    goodsType?: string
  }
  orderItems: { sn: string, goodsName: string, num: number, goodsPrice: number, subTotal?: number }[]
  orderStatusValue: string
  paymentMethodValue?: string
  allowOperationVO?: { cancel?: boolean, pay?: boolean, showLogistics?: boolean }
  /** 卡形态 CardForm（投影补齐，与列表同口径） */
  form?: string
  goodsType?: string
}

const PAGE_SIZE = 10

export const listOrders = (api: BuyerApi, { tag, pageNumber = 1 }: { tag?: string, pageNumber?: number }) =>
  api.get<OrderPage>('/buyer/order/order', { query: { tag, pageNumber, pageSize: PAGE_SIZE }, auth: 'required' })

export const orderDetail = (api: BuyerApi, sn: string) =>
  api.get<OrderDetail>(`/buyer/order/order/${encodeURIComponent(sn)}`, { auth: 'required' })

export const cancelOrder = (api: BuyerApi, sn: string, reason: string) =>
  api.post<unknown>(`/buyer/order/order/${encodeURIComponent(sn)}/cancel`, { form: { reason }, auth: 'required' })
