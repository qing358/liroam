import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { describe, expect, it } from 'vitest'
import {
  cardActions,
  cardGroup,
  cardRowAction,
  cardTabs,
  cardWarning,
  expiryNotices,
  firstCardGroup,
  installOpensByDefault,
  installPlatform,
  markAllRead,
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
    id: 1, cardNo: 'C-1', productName: 'JP_QC_7D', displayName: '日本 eSIM 7 天 5GB', usageRegionName: '日本', form: 'ESIM', formText: 'eSIM', formGuide: null,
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

describe('我的卡状态页签带计数', () => {
  const cards = [
    card({ id: 1 }),
    card({ id: 2, status: 'SUSPENDED' }),
    card({ id: 3, status: 'DELIVERED' }),
    card({ id: 4, status: 'PROVISIONED', form: 'PHYSICAL' }),
    card({ id: 5, status: 'EXPIRED' }),
    card({ id: 6, status: 'CANCELLED' }),
  ]

  it('四个分组各带数量，有卡才写数字，已结束也算', () => {
    expect(cardTabs(cards).map((t) => [t.value, t.label, t.count])).toEqual([
      ['active', '使用中 2', 2],
      ['install', '待安装 1', 1],
      ['shipping', '配送中 1', 1],
      ['ended', '已结束 2', 2],
    ])
  })

  it('没有卡时只剩名字、数量为 0', () => {
    expect(cardTabs([]).map((t) => [t.label, t.count])).toEqual([['使用中', 0], ['待安装', 0], ['配送中', 0], ['已结束', 0]])
  })

  it('默认落在第一个有卡的分组，全空时落在使用中', () => {
    expect(firstCardGroup(cards)).toBe('active')
    expect(firstCardGroup([card({ status: 'DELIVERED' }), card({ status: 'EXPIRED' })])).toBe('install')
    expect(firstCardGroup([card({ status: 'EXPIRED' })])).toBe('ended')
    expect(firstCardGroup([])).toBe('active')
  })
})

describe('卡的主操作（状态 → 按钮）', () => {
  const view = (c: CardView) => cardActions(c).map((a) => [a.key, a.label, a.tone, a.to])

  it('使用中：流量正常加包是次要按钮，详情在后', () => {
    expect(view(card({ id: 7 }))).toEqual([
      ['topup', '加包', 'soft', '/cards/7/topup'],
      ['detail', '详情', 'outline', '/cards/7'],
    ])
  })

  it('流量低于阈值：加包升为主按钮', () => {
    expect(view(card({ id: 7, lowData: true }))[0]).toEqual(['topup', '加包', 'primary', '/cards/7/topup'])
  })

  it('使用中但不能加包（退款处理中、已停用）：只有详情', () => {
    expect(view(card({ id: 7, canTopUp: false }))).toEqual([['detail', '详情', 'outline', '/cards/7']])
  })

  it('待安装：安装是主按钮；要实名时先去实名', () => {
    expect(view(card({ id: 8, status: 'DELIVERED' }))).toEqual([['install', '安装', 'primary', '/cards/8']])
    expect(view(card({ id: 8, status: 'PROVISIONED', kycBlocking: true }))).toEqual([['kyc', '去实名', 'primary', '/cards/8']])
  })

  it('配送中看物流，已结束看详情', () => {
    expect(view(card({ id: 9, status: 'DELIVERED', form: 'PHYSICAL' }))).toEqual([['logistics', '查看物流', 'outline', '/cards/9']])
    expect(view(card({ id: 9, status: 'EXPIRED', canTopUp: false }))).toEqual([['detail', '详情', 'outline', '/cards/9']])
  })
})

describe('我的卡顶部预警（低流量与即将到期合成一条）', () => {
  const notice = (cardAssetId: number | null, text = '24 小时后到期') => ({ id: cardAssetId ?? 0, cardAssetId, text })

  it('没有需要处理的卡就没有预警', () => {
    expect(cardWarning([card({ id: 1 })], [])).toBeNull()
    expect(cardWarning([], [notice(1)])).toBeNull()
  })

  it('一张卡：卡名加原因，原因按流量、到期的顺序', () => {
    expect(cardWarning([card({ id: 1, lowData: true })], [])).toEqual({ cardIds: [1], title: '日本 eSIM 7 天 5GB：流量不多了' })
    expect(cardWarning([card({ id: 1 })], [notice(1)])).toEqual({ cardIds: [1], title: '日本 eSIM 7 天 5GB：24 小时后到期' })
    expect(cardWarning([card({ id: 1, lowData: true })], [notice(1)])?.title).toBe('日本 eSIM 7 天 5GB：流量不多了，24 小时后到期')
  })

  it('多张卡：只说数量，定位目标是列表里的第一张', () => {
    const cards = [card({ id: 1 }), card({ id: 2, lowData: true }), card({ id: 3 })]
    expect(cardWarning(cards, [notice(3)])).toEqual({ cardIds: [2, 3], title: '2 张卡需要处理' })
  })

  it('已结束的卡不预警；提醒指向的卡不在列表里时忽略', () => {
    expect(cardWarning([card({ id: 1, status: 'EXPIRED', lowData: true })], [notice(1)])).toBeNull()
    expect(cardWarning([card({ id: 1 })], [notice(99), notice(null)])).toBeNull()
  })
})

describe('卡详情的安装区', () => {
  it('待安装、配送中且没被实名或退款拦着时直接展开，其余收起', () => {
    expect(installOpensByDefault(card({ status: 'DELIVERED' }))).toBe(true)
    expect(installOpensByDefault(card({ status: 'DELIVERED', form: 'PHYSICAL' }))).toBe(true)
    expect(installOpensByDefault(card({ status: 'DELIVERED', kycBlocking: true }))).toBe(false)
    expect(installOpensByDefault(card({ status: 'DELIVERED', refundHold: true }))).toBe(false)
    expect(installOpensByDefault(card({ status: 'IN_USE' }))).toBe(false)
    expect(installOpensByDefault(card({ status: 'EXPIRED' }))).toBe(false)
  })

  it('安卓手机默认安卓页签，其余默认 iPhone', () => {
    expect(installPlatform(ANDROID)).toBe('android')
    expect(installPlatform(IOS_17_4)).toBe('ios')
    expect(installPlatform(MAC)).toBe('ios')
    expect(installPlatform(undefined)).toBe('ios')
  })
})

describe('订单详情里的卡行：只放一个入口，不挤加包', () => {
  it('待安装去安装，要实名去实名，配送中看物流，使用中与已结束看详情', () => {
    expect(cardRowAction(card({ id: 3, status: 'DELIVERED' }))).toMatchObject({ label: '安装', to: '/cards/3', tone: 'primary' })
    expect(cardRowAction(card({ id: 3, status: 'PROVISIONED', kycBlocking: true }))).toMatchObject({ label: '去实名' })
    expect(cardRowAction(card({ id: 3, status: 'DELIVERED', form: 'PHYSICAL' }))).toMatchObject({ label: '查看物流' })
    expect(cardRowAction(card({ id: 3 }))).toMatchObject({ label: '详情', to: '/cards/3', tone: 'outline' })
    expect(cardRowAction(card({ id: 3, status: 'EXPIRED' }))).toMatchObject({ label: '详情' })
  })
})

describe('消息全部已读', () => {
  const inbox = {
    unread: 2,
    items: [
      { id: 2, kind: 'EXPIRY_REMIND', cardAssetId: 1, title: 'a', body: 'b', read: false, createdAt: '' },
      { id: 1, kind: 'OTHER', cardAssetId: null, title: 'a', body: 'b', read: true, createdAt: '' },
      { id: 0, kind: 'OTHER', cardAssetId: null, title: 'a', body: 'b', read: false, createdAt: '' },
    ],
  }

  it('每条都标为已读，未读数清零，其余字段不动，原对象不被改', () => {
    const next = markAllRead(inbox)
    expect(next.unread).toBe(0)
    expect(next.items.map((i) => [i.id, i.read])).toEqual([[2, true], [1, true], [0, true]])
    expect(next.items[0]).toMatchObject({ kind: 'EXPIRY_REMIND', cardAssetId: 1 })
    expect(inbox.unread).toBe(2)
    expect(inbox.items[0]!.read).toBe(false)
  })
})

describe('买家可见卡名只取展示名', () => {
  const appDir = join(import.meta.dirname, '../../app')
  const walk = (dir: string): string[] => readdirSync(dir).flatMap((n) => (statSync(join(dir, n)).isDirectory() ? walk(join(dir, n)) : [join(dir, n)]))

  it('页面、组件、工具都不读上游产品名 productName 与供应商码 supplierCode（类型定义除外）', () => {
    const hits = walk(appDir)
      .filter((f) => /\.(vue|ts)$/.test(f) && !f.endsWith(join('services', 'cards.ts')))
      .filter((f) => /productName|supplierCode/.test(readFileSync(f, 'utf8')))
      .map((f) => relative(appDir, f))
    expect(hits).toEqual([])
  })
})
