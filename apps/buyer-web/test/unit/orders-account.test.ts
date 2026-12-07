import { describe, expect, it } from 'vitest'
import { ORDER_TABS, orderActions, orderStatusText, orderTabIndex } from '../../app/utils/orders'
import { claimInputError, countLabel, extractDistributionIdFromRoute, promotionLink, withdrawFormError } from '../../app/utils/account'

describe('订单页签与状态', () => {
  it('页签按设计稿：全部、待付款、待收货、已完成走壳 tag，退款走退款单', () => {
    expect(ORDER_TABS.map((t) => [t.label, t.tag ?? null, t.refunds ?? false])).toEqual([
      ['全部', null, false],
      ['待付款', 'WAIT_PAY', false],
      ['待收货', 'WAIT_ROG', false],
      ['已完成', 'COMPLETE', false],
      ['退款', null, true],
    ])
  })

  it('壳订单状态显示中文，未知状态原样', () => {
    expect(orderStatusText('UNPAID')).toBe('待付款')
    expect(orderStatusText('UNDELIVERED')).toBe('待发货')
    expect(orderStatusText('DELIVERED')).toBe('已发货')
    expect(orderStatusText('COMPLETED')).toBe('已完成')
    expect(orderStatusText('CANCELLED')).toBe('已关闭')
    expect(orderStatusText('X')).toBe('X')
  })
})

describe('认领渠道订单输入', () => {
  it('订单号、手机号必填，手机号去空格横线与 +86 后须 11 位', () => {
    expect(claimInputError('', '13800000000')).toBe('请填写渠道订单号')
    expect(claimInputError('JD1', '')).toBe('请填写下单手机号')
    expect(claimInputError('JD1', '1380000')).toBe('请填写 11 位下单手机号')
    expect(claimInputError(' JD1 ', '+86 138-0000-0000')).toBeNull()
  })
})

describe('提现申请', () => {
  const summary = { availableFen: 32640, minWithdrawFen: 1000 }
  const ok = { amountYuan: '100', method: 'ALIPAY', name: '张三', account: 'a@b.c' }

  it('金额格式、上下限、收款信息逐项校验', () => {
    expect(withdrawFormError({ ...ok, amountYuan: '' }, summary)).toBe('请填写提现金额')
    expect(withdrawFormError({ ...ok, amountYuan: '1.234' }, summary)).toBe('金额最多两位小数')
    expect(withdrawFormError({ ...ok, amountYuan: 'abc' }, summary)).toBe('请填写正确的金额')
    expect(withdrawFormError({ ...ok, amountYuan: '9.99' }, summary)).toBe('最低提现 10.00 元')
    expect(withdrawFormError({ ...ok, amountYuan: '326.41' }, summary)).toBe('最多可提 326.40 元')
    expect(withdrawFormError({ ...ok, method: '' }, summary)).toBe('请选择收款方式')
    expect(withdrawFormError({ ...ok, name: ' ' }, summary)).toBe('请填写收款人姓名')
    expect(withdrawFormError({ ...ok, account: '' }, summary)).toBe('请填写收款账号')
    expect(withdrawFormError({ ...ok, amountYuan: '326.40' }, summary)).toBe('')
  })
})

describe('推广链接', () => {
  it('生成无问号纯路径推广链接，避免社交与短信渠道从 ? 处断链', () => {
    expect(promotionLink('https://mymanyou.com/', '2127384648198737922')).toBe('https://mymanyou.com/r/2127384648198737922')
    expect(promotionLink('https://www.liroam.cn/', 'D 1')).toBe('https://www.liroam.cn/r/D%201')
  })

  it('同时识别新纯路径 /r/:distributionId 与旧查询参数 ?distributionId=', () => {
    expect(extractDistributionIdFromRoute({ params: { distributionId: '2127384648198737922' }, query: {} })).toBe('2127384648198737922')
    expect(extractDistributionIdFromRoute({ params: {}, query: { distributionId: 'legacy_99' } })).toBe('legacy_99')
    expect(extractDistributionIdFromRoute({ params: {}, query: {} })).toBeNull()
  })
})

describe('页签数量标签', () => {
  it('有数量才跟在名字后面', () => {
    expect(countLabel('待付款', 2)).toBe('待付款 2')
    expect(countLabel('待付款', 0)).toBe('待付款')
    expect(countLabel('待付款', undefined)).toBe('待付款')
  })
})

describe('订单页签写在地址里', () => {
  it('合法的页签序号原样用，其余回到全部', () => {
    expect(orderTabIndex('0')).toBe('0')
    expect(orderTabIndex('1')).toBe('1')
    expect(orderTabIndex('4')).toBe('4')
    for (const bad of ['5', '-1', 'x', '1.5', '', undefined, null]) expect(orderTabIndex(bad), String(bad)).toBe('0')
  })

  it('地址里重复写 tab 时取第一个', () => {
    expect(orderTabIndex(['2', '3'])).toBe('2')
  })
})

describe('订单可用操作（状态 + 卡形态 → 按钮）', () => {
  const keys = (orderStatus: string, form?: string) => orderActions({ orderStatus, form }).map((a) => `${a.key}:${a.tone}`)

  it('待付款：取消订单与去支付，去支付是主按钮（形态无关）', () => {
    expect(keys('UNPAID', 'ESIM')).toEqual(['cancel:outline', 'pay:primary'])
    expect(keys('UNPAID', 'PHYSICAL')).toEqual(['cancel:outline', 'pay:primary'])
  })

  it('已关闭：只有订单详情', () => {
    expect(keys('CANCELLED', 'ESIM')).toEqual(['detail:outline'])
  })

  it('eSIM / 软卡：壳 orderType 即使是 NORMAL，已付款后一律查看卡，不出查看物流', () => {
    for (const form of ['ESIM', 'SOFT'] as const) {
      for (const status of ['PAID', 'UNDELIVERED', 'DELIVERED', 'COMPLETED']) {
        expect(keys(status, form), `${form}/${status}`).toEqual(['detail:outline', 'cards:soft'])
      }
    }
  })

  it('实体卡：已发货才有查看物流，没发货只有详情，也没有查看卡', () => {
    expect(keys('DELIVERED', 'PHYSICAL')).toEqual(['detail:outline', 'logistics:soft'])
    expect(keys('PARTS_DELIVERED', 'PHYSICAL')).toEqual(['detail:outline', 'logistics:soft'])
    expect(keys('UNDELIVERED', 'PHYSICAL')).toEqual(['detail:outline'])
    expect(keys('COMPLETED', 'PHYSICAL')).toEqual(['detail:outline'])
  })

  it('形态缺失时按 eSIM 处理（不看壳 orderType）', () => {
    expect(orderActions({ orderStatus: 'DELIVERED', orderType: 'NORMAL' }).map((a) => a.key)).toEqual(['detail', 'cards'])
    expect(orderActions({ orderStatus: 'DELIVERED' }).map((a) => a.key)).toEqual(['detail', 'cards'])
  })

  it('商品类型 PHYSICAL_GOODS 可代替 form 判定实体卡', () => {
    expect(orderActions({ orderStatus: 'DELIVERED', goodsType: 'PHYSICAL_GOODS' }).map((a) => a.key)).toEqual(['detail', 'logistics'])
    expect(orderActions({ orderStatus: 'DELIVERED', goodsType: 'VIRTUAL_GOODS', orderType: 'NORMAL' }).map((a) => a.key)).toEqual(['detail', 'cards'])
  })

  it('按钮文案固定', () => {
    expect(orderActions({ orderStatus: 'UNPAID' }).map((a) => a.label)).toEqual(['取消订单', '去支付'])
    expect(orderActions({ orderStatus: 'DELIVERED', form: 'PHYSICAL' }).map((a) => a.label)).toEqual(['订单详情', '查看物流'])
    expect(orderActions({ orderStatus: 'DELIVERED', form: 'ESIM' }).map((a) => a.label)).toEqual(['订单详情', '查看卡'])
  })
})
