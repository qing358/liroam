import { afterEach, describe, expect, it, vi } from 'vitest'
import type { BuyerApi, RequestOptions } from '~/utils/buyer-api'
import {
  attemptStatus,
  cashierDetail,
  createAttemptPoller,
  extractSafeFormSpec,
  invokeWechatJsapi,
  isSafeCashierUrl,
  launchPayment,
  loadPaySession,
  loadRecentPaySession,
  parseCashierAction,
  payResult,
  savePaySession,
  verifyTradePayment,
} from '~/services/cashier'

interface RecordedCall {
  method: string
  path: string
  options: RequestOptions
}

function mockApi(handler: (call: RecordedCall) => unknown | Promise<unknown>) {
  const calls: RecordedCall[] = []
  const request = async <T>(method: string, path: string, options: RequestOptions = {}): Promise<T> => {
    const call = { method, path, options }
    calls.push(call)
    return (await handler(call)) as T
  }
  const api: BuyerApi = {
    request: request as BuyerApi['request'],
    get: (p, o) => request('GET', p, o),
    post: (p, o) => request('POST', p, o),
    put: (p, o) => request('PUT', p, o),
    del: (p, o) => request('DELETE', p, o),
    url: p => p,
  }
  return { api, calls }
}

function createMemoryStorage(): Storage {
  const store = new Map<string, string>()
  return {
    get length() { return store.size },
    clear: () => store.clear(),
    getItem: (k: string) => store.get(k) ?? null,
    key: (i: number) => [...store.keys()][i] ?? null,
    removeItem: (k: string) => { store.delete(k) },
    setItem: (k: string, v: string) => { store.set(k, v) },
  }
}

afterEach(() => {
  vi.useRealTimers()
})

describe('动态收银接口请求契约', () => {
  it('cashierDetail 按买家终端携带 PC / H5 / WECHAT_H5 查询 tradeDetail', async () => {
    const { api, calls } = mockApi(() => ({
      price: 78,
      support: ['WECHAT', 'ALIPAY', 'UNIONPAY', 'WALLET'],
      walletValue: 200,
    }))
    const detail = await cashierDetail(api, 'T2026113001', 'WECHAT')
    expect(detail.support).toContain('UNIONPAY')
    expect(calls[0]).toEqual({
      method: 'GET',
      path: '/buyer/payment/cashier/tradeDetail',
      options: { query: { sn: 'T2026113001', orderType: 'TRADE', clientType: 'WECHAT_H5' }, auth: 'required' },
    })
  })

  it('launchPayment 调用 POST /buyer/payment/cashier/launch 并解析结构化动作与 attemptNo', async () => {
    const { api, calls } = mockApi(() => ({
      attemptNo: 'LPA202611300001',
      paymentMethod: 'UNIONPAY',
      terminal: 'PC',
      action: 'qrcode',
      payload: { codeUrl: 'https://qr.95516.com/00010000/6221234' },
      expireAt: '2026-11-30T11:00:00Z',
    }))

    const res = await launchPayment(api, {
      sn: 'T2026113001',
      method: 'UNIONPAY',
      terminal: 'PC',
      returnUrl: 'https://roam.example.com/pay/result',
    })

    expect(calls[0]).toEqual({
      method: 'POST',
      path: '/buyer/payment/cashier/launch',
      options: {
        json: {
          orderType: 'TRADE',
          sn: 'T2026113001',
          clientType: 'PC',
          paymentMethod: 'UNIONPAY',
          returnUrl: 'https://roam.example.com/pay/result',
        },
        auth: 'required',
      },
    })
    expect(res).toEqual({
      kind: 'qrcode',
      attemptNo: 'LPA202611300001',
      codeUrl: 'https://qr.95516.com/00010000/6221234',
      expireAtMs: Date.parse('2026-11-30T11:00:00Z'),
    })
  })

  it('attemptStatus 与 payResult 分别对接精准尝试单查询与整单兜底查询', async () => {
    const { api, calls } = mockApi(({ path }) => {
      if (path.includes('/attempt/')) {
        return {
          attemptNo: 'LPA99',
          orderType: 'TRADE',
          sn: 'T99',
          orderSns: ['O99'],
          paymentMethod: 'WECHAT',
          terminal: 'H5',
          status: 'SUCCEEDED',
          paid: true,
        }
      }
      return true
    })

    const st = await attemptStatus(api, 'LPA99')
    expect(st.paid).toBe(true)
    expect(st.status).toBe('SUCCEEDED')
    expect(await payResult(api, 'T99', 'H5')).toBe(true)
    expect(calls[0]).toEqual({
      method: 'GET',
      path: '/buyer/payment/cashier/attempt/LPA99/status',
      options: { auth: 'required' },
    })
    expect(calls[1]).toEqual({
      method: 'GET',
      path: '/buyer/payment/cashier/result',
      options: { query: { sn: 'T99', orderType: 'TRADE', clientType: 'H5' }, auth: 'required' },
    })
  })
})

describe('五种收银动作解析与安全边界校验', () => {
  it('解析 qrcode / redirect / form / jsapi / direct 五类标准响应', () => {
    expect(parseCashierAction({
      attemptNo: 'A1',
      action: 'qrcode',
      payload: { codeUrl: 'weixin://wxpay/bizpayurl?pr=abc' },
    })).toEqual({
      kind: 'qrcode',
      attemptNo: 'A1',
      codeUrl: 'weixin://wxpay/bizpayurl?pr=abc',
      expireAtMs: undefined,
    })

    expect(parseCashierAction({
      attemptNo: 'A2',
      action: 'redirect',
      payload: { url: 'https://cashier.example.com/h5/pay?token=1' },
    })).toEqual({
      kind: 'redirect',
      attemptNo: 'A2',
      url: 'https://cashier.example.com/h5/pay?token=1',
      expireAtMs: undefined,
    })

    expect(parseCashierAction({
      attemptNo: 'A3',
      action: 'form',
      payload: { formHtml: '<form action="https://openapi.alipay.com/gateway.do?charset=UTF-8" method="POST"><input type="hidden" name="biz_content" value="{&quot;out_trade_no&quot;:&quot;A3&quot;}"></form>' },
    })).toMatchObject({
      kind: 'form',
      attemptNo: 'A3',
    })

    expect(parseCashierAction({
      attemptNo: 'A4',
      action: 'jsapi',
      payload: {
        appId: 'wx123',
        timeStamp: '1700000000',
        nonceStr: 'nonce1',
        package: 'prepay_id=wx999',
        signType: 'RSA',
        paySign: 'sig123',
      },
    })).toEqual({
      kind: 'jsapi',
      attemptNo: 'A4',
      params: {
        appId: 'wx123',
        timeStamp: '1700000000',
        nonceStr: 'nonce1',
        package: 'prepay_id=wx999',
        signType: 'RSA',
        paySign: 'sig123',
      },
      expireAtMs: undefined,
    })

    expect(parseCashierAction({
      attemptNo: 'A5',
      action: 'direct',
      payload: { paid: true, tradeNo: 'A5' },
    })).toEqual({
      kind: 'direct',
      attemptNo: 'A5',
    })
  })

  it('拦截伪协议、协议相对地址与跨站明文 HTTP 跳转链接', () => {
    expect(isSafeCashierUrl('https://pay.95516.com/cashier')).toBe(true)
    expect(isSafeCashierUrl('/mock-pay/LPA1')).toBe(true)
    expect(isSafeCashierUrl('http://localhost:3000/mock-pay/LPA1', 'http://localhost:3000')).toBe(true)

    expect(isSafeCashierUrl('javascript:alert(1)')).toBe(false)
    expect(isSafeCashierUrl('data:text/html,<script>alert(1)</script>')).toBe(false)
    expect(isSafeCashierUrl('//evil.example.com/phish')).toBe(false)
    expect(isSafeCashierUrl('http://evil.example.com/phish', 'https://roam.example.com')).toBe(false)

    expect(() => parseCashierAction({
      attemptNo: 'BAD1',
      action: 'redirect',
      payload: { url: 'javascript:alert(1)' },
    })).toThrow(/跳转地址/)
  })

  it('安全提取表单字段并忽略脚本，拒绝非法表单 action', () => {
    const spec = extractSafeFormSpec(
      '<form name="punchout_form" method="post" action="https://openapi.alipay.com/gateway.do?charset=utf-8">'
      + '<input type="hidden" name="biz_content" value="{&quot;sn&quot;:&quot;T1&quot;}">'
      + '<input type="hidden" name="sign" value="abc&#61;def">'
      + '<script>window.__xss = 1</script>'
      + '</form>',
    )
    expect(spec).toEqual({
      action: 'https://openapi.alipay.com/gateway.do?charset=utf-8',
      method: 'POST',
      fields: [
        { name: 'biz_content', value: '{"sn":"T1"}' },
        { name: 'sign', value: 'abc=def' },
      ],
    })

    expect(() => extractSafeFormSpec('<form action="javascript:alert(1)"><input name="a" value="1"></form>'))
      .toThrow(/表单/)
    expect(() => extractSafeFormSpec('<div>no form here</div>'))
      .toThrow(/表单/)
  })

  it('缺少二维码内容、JSAPI 必填项或遇到未知动作时明确抛错', () => {
    expect(() => parseCashierAction({ attemptNo: 'E1', action: 'qrcode', payload: {} })).toThrow(/二维码/)
    expect(() => parseCashierAction({ attemptNo: 'E2', action: 'jsapi', payload: { appId: 'wx1' } })).toThrow(/微信支付参数/)
    expect(() => parseCashierAction({ attemptNo: 'E3', action: 'unknown' as 'direct', payload: {} })).toThrow(/不支持/)
  })

  it('WeixinJSBridge 回调映射 ok / cancel / fail', async () => {
    const okBridge = {
      invoke: (_name: string, _params: unknown, cb: (r: { err_msg: string }) => void) => {
        cb({ err_msg: 'get_brand_wcpay_request:ok' })
      },
    }
    const cancelBridge = {
      invoke: (_name: string, _params: unknown, cb: (r: { err_msg: string }) => void) => {
        cb({ err_msg: 'get_brand_wcpay_request:cancel' })
      },
    }
    const params = { appId: 'wx1', timeStamp: '1', nonceStr: 'n', package: 'p', signType: 'RSA', paySign: 's' }
    expect(await invokeWechatJsapi(params, okBridge)).toBe('ok')
    expect(await invokeWechatJsapi(params, cancelBridge)).toBe('cancel')
  })
})

describe('基于 attemptNo 的状态轮询器与切方式竞态防护', () => {
  it('按 attemptNo 每 2 秒轮询，返回 SUCCEEDED / paid=true 时触发 onPaid 并停止定时器', async () => {
    vi.useFakeTimers()
    let count = 0
    const { api } = mockApi(() => {
      count += 1
      return {
        attemptNo: 'LPA_OK',
        orderType: 'TRADE',
        sn: 'T1',
        paymentMethod: 'UNIONPAY',
        terminal: 'PC',
        status: count >= 2 ? 'SUCCEEDED' : 'CREATED',
        paid: count >= 2,
      }
    })

    const onPaid = vi.fn()
    const onTerminalUnpaid = vi.fn()
    const poller = createAttemptPoller({ api, intervalMs: 2000, onPaid, onTerminalUnpaid })
    poller.start({ sn: 'T1', attemptNo: 'LPA_OK', terminal: 'PC' })

    await vi.advanceTimersByTimeAsync(2000)
    expect(onPaid).not.toHaveBeenCalled()

    await vi.advanceTimersByTimeAsync(2000)
    expect(onPaid).toHaveBeenCalledTimes(1)
    expect(onPaid).toHaveBeenCalledWith('LPA_OK')
    expect(onTerminalUnpaid).not.toHaveBeenCalled()

    await vi.advanceTimersByTimeAsync(6000)
    expect(count).toBe(2)
  })

  it('尝试单进入 EXPIRED / CLOSED / FAILED 终态未付时立即停止轮询并回调提示', async () => {
    vi.useFakeTimers()
    const { api } = mockApi(() => ({
      attemptNo: 'LPA_EXP',
      orderType: 'TRADE',
      sn: 'T1',
      paymentMethod: 'WECHAT',
      terminal: 'PC',
      status: 'EXPIRED',
      paid: false,
    }))

    const onPaid = vi.fn()
    const onTerminalUnpaid = vi.fn()
    const poller = createAttemptPoller({ api, intervalMs: 2000, onPaid, onTerminalUnpaid })
    poller.start({ sn: 'T1', attemptNo: 'LPA_EXP', terminal: 'PC' })

    await vi.advanceTimersByTimeAsync(2000)
    expect(onPaid).not.toHaveBeenCalled()
    expect(onTerminalUnpaid).toHaveBeenCalledTimes(1)
    expect(onTerminalUnpaid.mock.calls[0]?.[0]).toBe('EXPIRED')
    expect(onTerminalUnpaid.mock.calls[0]?.[1]).toMatch(/过期/)
  })

  it('切换支付方式或重启新 attemptNo 时立即作废在途旧请求，严防旧尝试单响应串台', async () => {
    vi.useFakeTimers()
    let resolveStale!: (v: unknown) => void
    const { api } = mockApi(({ path }) => {
      if (path.includes('LPA_OLD')) {
        return new Promise((r) => { resolveStale = r })
      }
      return {
        attemptNo: 'LPA_NEW',
        orderType: 'TRADE',
        sn: 'T1',
        paymentMethod: 'UNIONPAY',
        terminal: 'PC',
        status: 'CREATED',
        paid: false,
      }
    })

    const onPaid = vi.fn()
    const onTerminalUnpaid = vi.fn()
    const poller = createAttemptPoller({ api, intervalMs: 2000, onPaid, onTerminalUnpaid })

    poller.start({ sn: 'T1', attemptNo: 'LPA_OLD', terminal: 'PC' })
    await vi.advanceTimersByTimeAsync(2000)

    // 买家切换到云闪付发起新尝试单 LPA_NEW，此时 LPA_OLD 的请求仍在途
    poller.start({ sn: 'T1', attemptNo: 'LPA_NEW', terminal: 'PC' })
    resolveStale({
      attemptNo: 'LPA_OLD',
      orderType: 'TRADE',
      sn: 'T1',
      paymentMethod: 'WECHAT',
      terminal: 'PC',
      status: 'EXPIRED',
      paid: false,
    })
    await Promise.resolve()

    expect(onTerminalUnpaid).not.toHaveBeenCalled()
    expect(onPaid).not.toHaveBeenCalled()
    poller.stop()
  })
})

describe('支付结果页主动查单核实与会话持久化兜底', () => {
  it('结果页携带 attemptNo 时轮询触发后端主动查单，转 SUCCEEDED 后返回已支付与子单号', async () => {
    vi.useFakeTimers()
    let attemptCalls = 0
    const { api } = mockApi(({ path }) => {
      if (path.includes('/attempt/LPA_H5/status')) {
        attemptCalls += 1
        return {
          attemptNo: 'LPA_H5',
          orderType: 'TRADE',
          sn: 'T88',
          orderSns: ['O88_1', 'O88_2'],
          paymentMethod: 'UNIONPAY',
          terminal: 'H5',
          status: attemptCalls >= 2 ? 'SUCCEEDED' : 'CREATED',
          paid: attemptCalls >= 2,
        }
      }
      return false
    })

    const promise = verifyTradePayment({
      api,
      sn: 'T88',
      attemptNo: 'LPA_H5',
      terminal: 'H5',
      maxRounds: 4,
      intervalMs: 2000,
    })

    await vi.advanceTimersByTimeAsync(2000)
    const result = await promise
    expect(attemptCalls).toBe(2)
    expect(result).toEqual({ paid: true, orderSns: ['O88_1', 'O88_2'] })
  })

  it('当尝试单为 DUPLICATE_REFUNDED 或 CLOSED 但主交易单已由另一笔付清时，通过 result 兜底识别已付', async () => {
    const { api } = mockApi(({ path }) => {
      if (path.includes('/attempt/')) {
        return {
          attemptNo: 'LPA_DUP',
          orderType: 'TRADE',
          sn: 'T90',
          orderSns: ['O90'],
          paymentMethod: 'ALIPAY',
          terminal: 'PC',
          status: 'DUPLICATE_REFUNDED',
          paid: false,
        }
      }
      return true
    })

    const result = await verifyTradePayment({
      api,
      sn: 'T90',
      attemptNo: 'LPA_DUP',
      terminal: 'PC',
      maxRounds: 3,
      intervalMs: 100,
    })
    expect(result.paid).toBe(true)
  })

  it('savePaySession / loadPaySession / loadRecentPaySession 保存并在 H5 外跳回跳后恢复 sn 与 attemptNo', () => {
    const storage = createMemoryStorage()
    savePaySession('T77', { method: 'UNIONPAY', attemptNo: 'LPA77' }, storage, 1_000_000)

    expect(loadPaySession('T77', storage)).toEqual({
      sn: 'T77',
      method: 'UNIONPAY',
      attemptNo: 'LPA77',
      updatedAt: 1_000_000,
    })
    expect(loadRecentPaySession(storage, 1_000_000 + 5 * 60_000)?.attemptNo).toBe('LPA77')
    // 超过 30 分钟有效期不再误恢复旧交易
    expect(loadRecentPaySession(storage, 1_000_000 + 31 * 60_000)).toBeNull()
  })
})
