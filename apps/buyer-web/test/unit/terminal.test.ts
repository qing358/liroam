import { describe, expect, it } from 'vitest'
import {
  cashierTerminal,
  detectTerminal,
  PAYMENT_LABELS,
  PAYMENT_MARKS,
  PAYMENT_QR_HINTS,
  shellClientType,
  visibleMethods,
} from '~/utils/terminal'

const UA_CHROME_MAC = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/130.0.0.0 Safari/537.36'
const UA_IPHONE_SAFARI = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 Version/18.1 Mobile/15E148 Safari/604.1'
const UA_WECHAT_IOS = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_1 like Mac OS X) AppleWebKit/605.1.15 Mobile/15E148 MicroMessenger/8.0.54(0x1800362a) NetType/WIFI'
const UA_ANDROID = 'Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 Chrome/130.0.0.0 Mobile Safari/537.36'
const UA_IPAD = 'Mozilla/5.0 (iPad; CPU OS 18_1 like Mac OS X) AppleWebKit/605.1.15 Version/18.1 Mobile/15E148 Safari/604.1'

describe('终端识别与客户端参数映射', () => {
  it('桌面浏览器识别为 PC，缺省 UA 也按 PC 兜底', () => {
    expect(detectTerminal(UA_CHROME_MAC)).toBe('PC')
    expect(detectTerminal(undefined)).toBe('PC')
    expect(detectTerminal('')).toBe('PC')
  })

  it('手机与平板浏览器识别为 H5', () => {
    expect(detectTerminal(UA_IPHONE_SAFARI)).toBe('H5')
    expect(detectTerminal(UA_ANDROID)).toBe('H5')
    expect(detectTerminal(UA_IPAD)).toBe('H5')
  })

  it('微信内置浏览器优先于普通移动 UA 识别为 WECHAT', () => {
    expect(detectTerminal(UA_WECHAT_IOS)).toBe('WECHAT')
  })

  it('壳交易与登录接口的 clientType 仅认 PC / H5，微信归入 H5', () => {
    expect(shellClientType('PC')).toBe('PC')
    expect(shellClientType('H5')).toBe('H5')
    expect(shellClientType('WECHAT')).toBe('H5')
  })

  it('动态收银终端标识精确映射为 PC / H5 / WECHAT_H5', () => {
    expect(cashierTerminal('PC')).toBe('PC')
    expect(cashierTerminal('H5')).toBe('H5')
    expect(cashierTerminal('WECHAT')).toBe('WECHAT_H5')
  })
})

describe('前台支付方式字典与动态可见列表', () => {
  it('完整包含微信支付、支付宝、云闪付、账户余额四种前台支付方式及扫码文案', () => {
    expect(PAYMENT_LABELS).toEqual({
      WECHAT: '微信支付',
      ALIPAY: '支付宝',
      UNIONPAY: '云闪付',
      WALLET: '账户余额',
    })
    expect(PAYMENT_MARKS).toEqual({
      WECHAT: '微',
      ALIPAY: '支',
      UNIONPAY: '云',
      WALLET: '余',
    })
    expect(PAYMENT_QR_HINTS).toEqual({
      WECHAT: '打开微信扫一扫，扫码完成支付',
      ALIPAY: '请使用支付宝扫一扫完成支付',
      UNIONPAY: '请使用云闪付 App 扫一扫完成支付',
    })
  })

  it('严格保留后端路由矩阵下发的 support 顺序（含 UNIONPAY），过滤未知项并去重', () => {
    expect(visibleMethods(['UNIONPAY', 'ALIPAY', 'WECHAT', 'WALLET'], 'PC'))
      .toEqual(['UNIONPAY', 'ALIPAY', 'WECHAT', 'WALLET'])
    expect(visibleMethods(['WECHAT', 'UNIONPAY', 'WECHAT', 'BANK_TRANSFER'], 'H5'))
      .toEqual(['WECHAT', 'UNIONPAY'])
    expect(visibleMethods(['WECHAT', 'WALLET'], 'WECHAT'))
      .toEqual(['WECHAT', 'WALLET'])
  })

  it('当后端同时返回结构化 methods 时按 sortOrder 升序输出已知前台支付方式', () => {
    expect(visibleMethods(
      ['WECHAT', 'ALIPAY', 'UNIONPAY'],
      'PC',
      [
        { method: 'ALIPAY', label: '支付宝', sortOrder: 30 },
        { method: 'UNIONPAY', label: '云闪付', sortOrder: 10 },
        { method: 'UNKNOWN_CHANNEL', label: '未知', sortOrder: 5 },
        { method: 'WECHAT', label: '微信支付', sortOrder: 20 },
      ],
    )).toEqual(['UNIONPAY', 'WECHAT', 'ALIPAY'])
  })
})
