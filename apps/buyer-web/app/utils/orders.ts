// 订单页签与壳订单状态文案（壳 OrderTagEnum / OrderStatusEnum）

export interface OrderTab {
  label: string
  /** 壳 OrderTagEnum；不填为全部 */
  tag?: string
  /** 退款页签读自研退款单，不是壳订单 */
  refunds?: boolean
}

export const ORDER_TABS: OrderTab[] = [
  { label: '全部' },
  { label: '待付款', tag: 'WAIT_PAY' },
  { label: '待收货', tag: 'WAIT_ROG' },
  { label: '已完成', tag: 'COMPLETE' },
  { label: '退款', refunds: true },
]

const STATUS_TEXT: Record<string, string> = {
  UNPAID: '待付款',
  PAID: '已付款',
  UNDELIVERED: '待发货',
  PARTS_DELIVERED: '部分发货',
  DELIVERED: '已发货',
  COMPLETED: '已完成',
  STAY_PICKED_UP: '待自提',
  TAKE: '待核验',
  CANCELLED: '已关闭',
}

export function orderStatusText(status: string): string {
  return STATUS_TEXT[status] ?? status
}

/** 页签序号写在地址 ?tab= 里：合法序号原样用，其余回到全部 */
export function orderTabIndex(raw: unknown): string {
  const value = Array.isArray(raw) ? raw[0] : raw
  return typeof value === 'string' && /^\d+$/.test(value) && Number(value) < ORDER_TABS.length ? value : '0'
}

export interface OrderAction {
  key: 'cancel' | 'pay' | 'detail' | 'cards' | 'logistics'
  label: string
  tone: 'primary' | 'outline' | 'soft'
}

const DETAIL: OrderAction = { key: 'detail', label: '订单详情', tone: 'outline' }
const SHIPPED = new Set(['DELIVERED', 'PARTS_DELIVERED'])

/**
 * 是否走物流交付。只认卡形态 / 商品类型，不认壳 orderType（旅行卡履约强制 NORMAL）。
 * form 优先；否则 goodsType=PHYSICAL_GOODS 视为实体卡；都缺省按非实体（eSIM）。
 */
export function orderShipsPhysically({ form, goodsType }: { form?: string, goodsType?: string } = {}): boolean {
  if (form) return form === 'PHYSICAL'
  return goodsType === 'PHYSICAL_GOODS'
}

/** 订单上的按钮：待付款取消或支付；已付款的 eSIM/软卡看卡，实体卡发货后看物流。形态缺失按 eSIM */
export function orderActions({ orderStatus, form, goodsType }: {
  orderStatus: string
  form?: string
  goodsType?: string
  /** @deprecated 旅行卡强制 NORMAL，不能当形态；保留字段以免调用方解构报错 */
  orderType?: string
}): OrderAction[] {
  if (orderStatus === 'UNPAID') return [{ key: 'cancel', label: '取消订单', tone: 'outline' }, { key: 'pay', label: '去支付', tone: 'primary' }]
  if (orderStatus === 'CANCELLED') return [DETAIL]
  if (orderShipsPhysically({ form, goodsType })) {
    return SHIPPED.has(orderStatus) ? [DETAIL, { key: 'logistics', label: '查看物流', tone: 'soft' }] : [DETAIL]
  }
  return [DETAIL, { key: 'cards', label: '查看卡', tone: 'soft' }]
}
