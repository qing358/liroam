import { describe, expect, it } from 'vitest'
import { md5 } from 'js-md5'
import type { BuyerApi, RequestOptions } from '../../app/utils/buyer-api'
import { applyRefund, cardsOfOrder, listCards, listRefunds, openTopUpIntent, topUpCheckoutPath, type CardView } from '../../app/services/cards'
import { cancelOrder, listOrders } from '../../app/services/orders'
import { applyWithdrawal, bindDistribution, claimChannelOrder, modifyPassword } from '../../app/services/account'

interface Call { method: string, path: string, options: RequestOptions }

function fakeApi(result: (call: Call) => unknown = () => null) {
  const calls: Call[] = []
  const request = async <T>(method: string, path: string, options: RequestOptions = {}) => {
    const call = { method, path, options }
    calls.push(call)
    return result(call) as T
  }
  const api: BuyerApi = {
    request: request as BuyerApi['request'],
    get: (p, o) => request('GET', p, o),
    post: (p, o) => request('POST', p, o),
    put: (p, o) => request('PUT', p, o),
    del: (p, o) => request('DELETE', p, o),
    url: (p) => p,
  }
  return { api, calls }
}

describe('卡与退款接口', () => {
  it('我的卡与订单卡区块走同一接口，订单卡区块带 orderSn（K4）且只留该订单的卡', async () => {
    const cards = [{ id: 1, orderSn: 'O-1' }, { id: 2, orderSn: 'O-2' }] as CardView[]
    const { api, calls } = fakeApi(() => cards)
    await listCards(api)
    expect(calls[0]).toMatchObject({ method: 'GET', path: '/buyer/liroam/cards', options: { auth: 'required' } })
    expect(calls[0]!.options.query).toBeUndefined()

    await expect(cardsOfOrder(api, 'O-1')).resolves.toEqual([cards[0]])
    expect(calls[1]).toMatchObject({ path: '/buyer/liroam/cards', options: { query: { orderSn: 'O-1' } } })
  })

  it('退款申请 JSON 体带原因与加包；整卡不带 cardPlanId', async () => {
    const { api, calls } = fakeApi()
    await applyRefund(api, 7, { reason: '行程取消', cardPlanId: 12 })
    await applyRefund(api, 7, { reason: '买错了' })
    expect(calls[0]).toMatchObject({ method: 'POST', path: '/buyer/liroam/cards/7/refund', options: { json: { reason: '行程取消', cardPlanId: 12 }, auth: 'required' } })
    expect(calls[1]!.options.json).toEqual({ reason: '买错了' })
  })

  it('退款进度读 /buyer/liroam/refunds，可按卡过滤', async () => {
    const { api, calls } = fakeApi(() => [])
    await listRefunds(api, 7)
    await listRefunds(api)
    expect(calls[0]).toMatchObject({ method: 'GET', path: '/buyer/liroam/refunds', options: { query: { cardId: 7 }, auth: 'required' } })
    expect(calls[1]!.options.query).toEqual({})
  })

  it('加包先登记选卡意图，再走立即购买', async () => {
    const { api, calls } = fakeApi(() => ({ intentId: 3, skuId: 'S9', goodsId: 'G9' }))
    const intent = await openTopUpIntent(api, 7, 'S9')
    expect(calls[0]).toMatchObject({ method: 'POST', path: '/buyer/liroam/cards/7/topup-intents', options: { json: { skuId: 'S9' } } })
    expect(topUpCheckoutPath(intent)).toBe('/checkout?skuId=S9&num=1')
  })
})

describe('订单接口', () => {
  it('列表按壳 tag 与分页查询，取消带原因', async () => {
    const { api, calls } = fakeApi(() => ({ records: [], total: 0 }))
    await listOrders(api, { tag: 'WAIT_PAY', pageNumber: 2 })
    await cancelOrder(api, 'O 1', '不想要了')
    expect(calls[0]).toMatchObject({ method: 'GET', path: '/buyer/order/order', options: { query: { tag: 'WAIT_PAY', pageNumber: 2, pageSize: 10 }, auth: 'required' } })
    expect(calls[1]).toMatchObject({ method: 'POST', path: '/buyer/order/order/O%201/cancel', options: { form: { reason: '不想要了' } } })
  })
})

describe('账户接口', () => {
  it('认领渠道订单发订单号与手机号（去空格）', async () => {
    const { api, calls } = fakeApi()
    await claimChannelOrder(api, ' JD1 ', '+86 138-0000-0000')
    expect(calls[0]).toMatchObject({ method: 'POST', path: '/buyer/liroam/channel-orders/claim', options: { json: { orderNo: 'JD1', phone: '13800000000' } } })
  })

  it('提现金额按分提交', async () => {
    const { api, calls } = fakeApi()
    await applyWithdrawal(api, { amountYuan: '100.10', method: 'ALIPAY', name: ' 张三 ', account: ' a@b.c ' })
    expect(calls[0]!.options.json).toEqual({ amountFen: 10010, method: 'ALIPAY', name: '张三', account: 'a@b.c' })
  })

  it('改密码新旧都按 md5 提交（与壳密码登录同口径）', async () => {
    const { api, calls } = fakeApi()
    await modifyPassword(api, 'old', 'new')
    expect(calls[0]).toMatchObject({ method: 'PUT', path: '/buyer/passport/member/modifyPass', options: { form: { password: md5('old'), newPassword: md5('new') } } })
  })

  it('推广关系绑定走壳分销接口', async () => {
    const { api, calls } = fakeApi()
    await bindDistribution(api, 'D1')
    expect(calls[0]).toMatchObject({ method: 'GET', path: '/buyer/distribution/distribution/bindingDistribution/D1', options: { auth: 'required' } })
  })
})
