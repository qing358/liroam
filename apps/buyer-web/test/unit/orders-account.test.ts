import { describe, expect, it } from 'vitest'
import { ORDER_TABS, orderStatusText } from '../../app/utils/orders'
import { claimInputError, promotionLink, withdrawFormError } from '../../app/utils/account'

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
  it('站点首页带分销员编号', () => {
    expect(promotionLink('https://www.liroam.cn/', 'D 1')).toBe('https://www.liroam.cn/?distributionId=D%201')
  })
})
