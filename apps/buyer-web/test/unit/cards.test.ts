import { describe, expect, it } from 'vitest'
import {
  cardGroup,
  expiryNotices,
  iosInstallLink,
  parseCredential,
  refundProgress,
  refundTargets,
} from '../../app/utils/cards'
import type { CardView, RefundCaseView } from '../../app/services/cards'

const IOS_17_4 = 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1'
const IOS_17_3 = 'Mozilla/5.0 (iPhone; CPU iPhone OS 17_3_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.3 Mobile/15E148 Safari/604.1'
const IPAD_18 = 'Mozilla/5.0 (iPad; CPU OS 18_1 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.1 Mobile/15E148 Safari/604.1'
const ANDROID = 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36'
const MAC = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15'

function card(partial: Partial<CardView>): CardView {
  return {
    id: 1, cardNo: 'C-1', productName: '日本 eSIM', usageRegionName: '日本', form: 'ESIM', formText: 'eSIM', formGuide: null,
    status: 'IN_USE', statusText: '使用中', remainingText: '3 GB', totalText: '5 GB', remainingPercent: 60, lowData: false,
    expiresText: '2026-12-02 23:59', daysLeftText: '还剩 4 天', updatedText: '2026-11-28 20:00', canTopUp: true, canRefund: true,
    refundHold: false, iccidLast4: '3821', orderSn: 'O-1', fromChannel: false, capabilityText: '流量', voiceRemainingText: null,
    smsRemainingText: null, kycStatus: 'NOT_REQUIRED', kycText: '无需实名', kycBlocking: false, canDeclareKyc: false, plans: [],
    ...partial,
  }
}

function refundCase(status: string, partial: Partial<RefundCaseView> = {}): RefundCaseView {
  return {
    id: 9, cardAssetId: 1, cardPlanId: null, status, statusText: '', decision: 'NEED_APPROVAL', decisionText: '', refundFen: 2900,
    reason: '行程取消', createdText: '2026-11-28 21:02', ...partial,
  }
}

describe('我的卡分组', () => {
  it('eSIM 交付前后都算待安装，开始用了算使用中，停用仍在使用中', () => {
    for (const status of ['CREATED', 'ALLOCATED', 'PROVISIONED', 'DELIVERED', 'EXCEPTION']) expect(cardGroup({ status, form: 'ESIM' })).toBe('install')
    expect(cardGroup({ status: 'DELIVERED', form: 'SOFT' })).toBe('install')
    expect(cardGroup({ status: 'IN_USE', form: 'ESIM' })).toBe('active')
    expect(cardGroup({ status: 'SUSPENDED', form: 'ESIM' })).toBe('active')
  })

  it('实体卡激活前算配送中', () => {
    expect(cardGroup({ status: 'PROVISIONED', form: 'PHYSICAL' })).toBe('shipping')
    expect(cardGroup({ status: 'DELIVERED', form: 'PHYSICAL' })).toBe('shipping')
    expect(cardGroup({ status: 'IN_USE', form: 'PHYSICAL' })).toBe('active')
  })

  it('到期、作废、终止算已结束', () => {
    for (const status of ['EXPIRED', 'CANCELLED', 'TERMINATED']) expect(cardGroup({ status, form: 'ESIM' })).toBe('ended')
  })
})

describe('激活信息', () => {
  it('LPA 串拆出 SM-DP+ 地址、激活码与确认码', () => {
    expect(parseCredential({ kind: 'LPA', payload: 'LPA:1$smdp.example.com$K2-1X9F3-AB72QZ$$1234' })).toEqual({
      lpa: 'LPA:1$smdp.example.com$K2-1X9F3-AB72QZ$$1234', smdpAddress: 'smdp.example.com', activationCode: 'K2-1X9F3-AB72QZ', confirmationCode: '1234',
    })
  })

  it('裸激活码不当 LPA；物流和空内容不算激活信息', () => {
    expect(parseCredential({ kind: 'ACTIVATION_CODE', payload: ' ABC-123 ' })).toEqual({ lpa: '', smdpAddress: '', activationCode: 'ABC-123', confirmationCode: '' })
    expect(parseCredential({ kind: 'SHIPMENT', payload: null, logisticsCompany: '顺丰', logisticsNo: 'SF1' })).toBeNull()
    expect(parseCredential({ kind: 'LPA', payload: '' })).toBeNull()
    expect(parseCredential(null)).toBeNull()
  })
})

describe('iPhone 一键安装（Apple iOS 17.5 发布说明：iOS 17.4 起支持 eSIM 安装通用链接）', () => {
  const lpa = 'LPA:1$smdp.example.com$K2-1X9F3-AB72QZ'

  it('iOS 17.4 及以上的 iPhone / iPad 给出 Apple 通用链接，激活信息原样放进 carddata', () => {
    expect(iosInstallLink(lpa, IOS_17_4)).toBe('https://esimsetup.apple.com/esim_qrcode_provisioning?carddata=LPA:1$smdp.example.com$K2-1X9F3-AB72QZ')
    expect(iosInstallLink(lpa, IPAD_18)).not.toBeNull()
  })

  it('低版本 iOS、安卓、电脑不显示', () => {
    expect(iosInstallLink(lpa, IOS_17_3)).toBeNull()
    expect(iosInstallLink(lpa, ANDROID)).toBeNull()
    expect(iosInstallLink(lpa, MAC)).toBeNull()
    expect(iosInstallLink(lpa, undefined)).toBeNull()
  })

  it('不是 LPA 串或含会破坏链接的字符时不显示', () => {
    expect(iosInstallLink('', IOS_17_4)).toBeNull()
    expect(iosInstallLink('ABC-123', IOS_17_4)).toBeNull()
    expect(iosInstallLink('LPA:1$smdp.example.com$A&B', IOS_17_4)).toBeNull()
  })
})

describe('退款内容', () => {
  const plans = [
    { id: 11, name: '7 天 5GB', topUp: false, status: 'IN_USE', statusText: '使用中', remainingText: '3 GB', voiceRemainingText: null, smsRemainingText: null, voiceUsageText: null, smsUsageText: null, expiresText: '—' },
    { id: 12, name: '加包 3GB', topUp: true, status: 'READY', statusText: '未激活', remainingText: '3 GB', voiceRemainingText: null, smsRemainingText: null, voiceUsageText: null, smsUsageText: null, expiresText: '—' },
    { id: 13, name: '加包 1GB', topUp: true, status: 'CANCELLED', statusText: '已取消', remainingText: '—', voiceRemainingText: null, smsRemainingText: null, voiceUsageText: null, smsUsageText: null, expiresText: '—' },
  ]

  it('本站卡可退整卡或未取消的加包，首购套餐不单独列', () => {
    expect(refundTargets(card({ plans })).map((t) => t.cardPlanId)).toEqual([null, 12])
  })

  it('渠道卡不出整卡，只出加包；退款处理中什么都不出', () => {
    expect(refundTargets(card({ plans, canRefund: false, fromChannel: true })).map((t) => t.cardPlanId)).toEqual([12])
    expect(refundTargets(card({ plans, refundHold: true }))).toEqual([])
  })
})

describe('退款进度（K6：HELD → APPROVED → EXECUTING → REFUNDING → DONE，驳回为 RELEASED）', () => {
  const states = (c: RefundCaseView) => refundProgress(c).steps.map((s) => s.state)

  it('待审核：已提交完成，审核进行中', () => {
    expect(states(refundCase('HELD'))).toEqual(['done', 'now', 'todo', 'todo'])
    expect(refundProgress(refundCase('HELD')).steps[0]!.note).toBe('2026-11-28 21:02')
  })

  it('审核通过后执行中、退款中、已退款逐步推进', () => {
    expect(states(refundCase('APPROVED'))).toEqual(['done', 'done', 'todo', 'todo'])
    expect(states(refundCase('EXECUTING'))).toEqual(['done', 'done', 'todo', 'todo'])
    expect(states(refundCase('REFUNDING'))).toEqual(['done', 'done', 'now', 'todo'])
    expect(refundProgress(refundCase('REFUNDING')).steps[2]!.note).toBe('正在原路退回')
    expect(states(refundCase('DONE'))).toEqual(['done', 'done', 'done', 'done'])
  })

  it('驳回不再往下走，标记未通过', () => {
    const p = refundProgress(refundCase('RELEASED'))
    expect(p.rejected).toBe(true)
    expect(p.finished).toBe(true)
    expect(refundProgress(refundCase('REFUNDING')).finished).toBe(false)
  })
})

describe('到期提醒', () => {
  it('只取未读的到期提醒，每张卡留最新一条', () => {
    const inbox = {
      unread: 3,
      items: [
        { id: 3, kind: 'EXPIRY_REMIND', cardAssetId: 1, title: 't', body: '24 小时后到期', read: false, createdAt: '' },
        { id: 2, kind: 'EXPIRY_REMIND', cardAssetId: 1, title: 't', body: '72 小时后到期', read: false, createdAt: '' },
        { id: 1, kind: 'EXPIRY_REMIND', cardAssetId: 2, title: 't', body: '已读', read: true, createdAt: '' },
        { id: 0, kind: 'OTHER', cardAssetId: 3, title: 't', body: '别的', read: false, createdAt: '' },
      ],
    }
    expect(expiryNotices(inbox)).toEqual([{ id: 3, cardAssetId: 1, text: '24 小时后到期' }])
  })
})
