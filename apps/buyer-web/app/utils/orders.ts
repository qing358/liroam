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
