// 动态收银服务（对接 buyer-api /buyer/payment/cashier/**）：只认前台支付方式与结构化动作协议，不感知底层收单通道
import type { BuyerApi } from '~/utils/buyer-api'
import {
  cashierTerminal,
  isKnownPaymentMethod,
  type CashierMethodOption,
  type PaymentAction,
  type PaymentMethod,
  type Terminal,
} from '~/utils/terminal'

export const ORDER_TYPE_TRADE = 'TRADE'

export type PaymentAttemptStatus
  = | 'CREATED'
    | 'SUCCEEDED'
    | 'CLOSED'
    | 'EXPIRED'
    | 'DUPLICATE_REFUNDED'
    | 'FAILED'

export interface CashierDetail {
  price: number
  title?: string
  detail?: string
  orderSns?: string
  support: string[]
  methods?: CashierMethodOption[]
  walletValue: number
  autoCancel?: number
}

export interface WechatJsapiParams {
  appId: string
  timeStamp: string
  nonceStr: string
  package: string
  signType: string
  paySign: string
}

export interface LaunchPaymentResponse {
  attemptNo?: string
  paymentMethod?: string
  terminal?: string
  action?: PaymentAction
  payload?: Record<string, unknown>
  expireAt?: string | number
}

export type ParsedCashierAction
  = | { kind: 'qrcode', attemptNo: string, codeUrl: string, expireAtMs?: number }
    | { kind: 'redirect', attemptNo: string, url: string, expireAtMs?: number }
    | { kind: 'form', attemptNo: string, formHtml: string, expireAtMs?: number }
    | { kind: 'jsapi', attemptNo: string, params: WechatJsapiParams, expireAtMs?: number }
    | { kind: 'direct', attemptNo: string }

export interface AttemptStatusView {
  attemptNo: string
  orderType: string
  sn: string
  orderSns?: string[]
  paymentMethod: string
  terminal: string
  status: PaymentAttemptStatus
  paid: boolean
  expireAt?: string | number
}

export interface SafeFormSpec {
  action: string
  method: 'POST' | 'GET'
  fields: Array<{ name: string, value: string }>
}

export interface StoredPaySession {
  sn: string
  method?: PaymentMethod
  attemptNo: string
  updatedAt: number
}

const LAST_SESSION_KEY = 'liroam.pay.last'
const RECENT_SESSION_TTL_MS = 30 * 60_000

const cashierQuery = (sn: string, terminal: Terminal) => ({
  sn,
  orderType: ORDER_TYPE_TRADE,
  clientType: cashierTerminal(terminal),
})

export const cashierDetail = (api: BuyerApi, sn: string, terminal: Terminal = 'PC') =>
  api.get<CashierDetail>('/buyer/payment/cashier/tradeDetail', {
    query: cashierQuery(sn, terminal),
    auth: 'required',
  })

export async function launchPayment(
  api: BuyerApi,
  input: {
    sn: string
    method: PaymentMethod
    terminal: Terminal
    returnUrl?: string
    openId?: string
  },
  currentOrigin?: string,
): Promise<ParsedCashierAction> {
  const raw = await api.post<LaunchPaymentResponse>('/buyer/payment/cashier/launch', {
    json: {
      orderType: ORDER_TYPE_TRADE,
      sn: input.sn,
      clientType: cashierTerminal(input.terminal),
      paymentMethod: input.method,
      ...(input.returnUrl ? { returnUrl: input.returnUrl } : {}),
      ...(input.openId ? { openId: input.openId } : {}),
    },
    auth: 'required',
  })
  return parseCashierAction(raw, currentOrigin)
}

export const attemptStatus = (api: BuyerApi, attemptNo: string) =>
  api.get<AttemptStatusView>(`/buyer/payment/cashier/attempt/${encodeURIComponent(attemptNo)}/status`, {
    auth: 'required',
  })

export const payResult = (api: BuyerApi, sn: string, terminal: Terminal = 'PC') =>
  api.get<boolean>('/buyer/payment/cashier/result', {
    query: cashierQuery(sn, terminal),
    auth: 'required',
  })

/** 兼容旧导出名 */
export const paid = payResult

/** 距自动取消（tradeDetail.autoCancel，毫秒时间戳）还剩多久，mm:ss；已过期或没有为 null */
export function payCountdown(autoCancel: number | undefined, now: number): string | null {
  if (!autoCancel || autoCancel <= now) return null
  const seconds = Math.floor((autoCancel - now) / 1000)
  return `${String(Math.floor(seconds / 60)).padStart(2, '0')}:${String(seconds % 60).padStart(2, '0')}`
}

/** tradeDetail.orderSns 是「O1, O2」形式的串 */
export const orderSnList = (orderSns: string | undefined) =>
  (orderSns ?? '').split(',').map(s => s.trim()).filter(Boolean)

function parseExpireAtMs(raw: unknown): number | undefined {
  if (typeof raw === 'number' && Number.isFinite(raw) && raw > 0) {
    return raw < 1e12 ? raw * 1000 : raw
  }
  if (typeof raw === 'string' && raw.trim()) {
    const parsed = Date.parse(raw)
    if (Number.isFinite(parsed)) return parsed
  }
  return undefined
}

function readNonEmptyString(obj: Record<string, unknown>, ...keys: string[]): string {
  for (const key of keys) {
    const val = obj[key]
    if (typeof val === 'string' && val.trim()) return val.trim()
  }
  return ''
}

/** 校验收银跳转或表单提交地址：仅放行 https 外跳、单斜杠站内路径、或同源地址，拦截伪协议与协议相对地址 */
export function isSafeCashierUrl(rawUrl: string, currentOrigin?: string): boolean {
  const trimmed = rawUrl.trim()
  if (!trimmed) return false
  for (let i = 0; i < trimmed.length; i++) {
    const code = trimmed.charCodeAt(i)
    if (code <= 0x1F || code === 0x7F) return false
  }
  if (trimmed.startsWith('//') || trimmed.startsWith('\\\\') || trimmed.startsWith('/\\')) {
    return false
  }
  if (trimmed.startsWith('/')) {
    return true
  }
  try {
    const parsed = new URL(trimmed)
    if (parsed.protocol === 'https:') return true
    if (parsed.protocol === 'http:' && currentOrigin && parsed.origin === currentOrigin) return true
    return false
  }
  catch {
    return false
  }
}

function decodeHtmlEntities(input: string): string {
  return input
    .replace(/&#(\d+);/g, (_, dec: string) => String.fromCodePoint(Number.parseInt(dec, 10)))
    .replace(/&#x([0-9a-fA-F]+);/g, (_, hex: string) => String.fromCodePoint(Number.parseInt(hex, 16)))
    .replace(/&quot;/g, '"')
    .replace(/&#39;|&apos;/g, '\'')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&amp;/g, '&')
}

function parseAttributes(tagContent: string): Record<string, string> {
  const attrs: Record<string, string> = {}
  const attrRegex = /([a-zA-Z_:][\w:.-]*)\s*(?:=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+)))?/g
  for (const match of tagContent.matchAll(attrRegex)) {
    const key = match[1]?.toLowerCase()
    if (!key || key === 'form' || key === 'input') continue
    const rawVal = match[2] ?? match[3] ?? match[4] ?? ''
    attrs[key] = decodeHtmlEntities(rawVal)
  }
  return attrs
}

/** 从后端下发的表单 HTML 中安全提取 action、method 与 input 字段，忽略任何内嵌脚本或事件属性 */
export function extractSafeFormSpec(formHtml: string, currentOrigin?: string): SafeFormSpec {
  const html = formHtml.trim()
  if (!html) throw new Error('支付表单内容为空，请更换支付方式重试')

  if (typeof DOMParser !== 'undefined') {
    const doc = new DOMParser().parseFromString(html, 'text/html')
    const form = doc.querySelector('form')
    if (!form) throw new Error('未识别到有效支付表单，请更换支付方式重试')
    const action = (form.getAttribute('action') ?? '').trim()
    if (!isSafeCashierUrl(action, currentOrigin)) {
      throw new Error('支付表单提交地址不安全，请更换支付方式重试')
    }
    const rawMethod = (form.getAttribute('method') ?? 'POST').trim().toUpperCase()
    const method: 'POST' | 'GET' = rawMethod === 'GET' ? 'GET' : 'POST'
    const fields: Array<{ name: string, value: string }> = []
    for (const input of form.querySelectorAll('input[name]')) {
      const name = input.getAttribute('name')?.trim()
      if (!name) continue
      fields.push({ name, value: input.getAttribute('value') ?? '' })
    }
    return { action, method, fields }
  }

  const formMatch = html.match(/<form\b([^>]*)>([\s\S]*?)<\/form>/i)
  if (!formMatch) throw new Error('未识别到有效支付表单，请更换支付方式重试')
  const formAttrs = parseAttributes(formMatch[1] ?? '')
  const action = (formAttrs.action ?? '').trim()
  if (!isSafeCashierUrl(action, currentOrigin)) {
    throw new Error('支付表单提交地址不安全，请更换支付方式重试')
  }
  const method: 'POST' | 'GET' = (formAttrs.method ?? 'POST').trim().toUpperCase() === 'GET' ? 'GET' : 'POST'
  const fields: Array<{ name: string, value: string }> = []
  const body = formMatch[2] ?? ''
  for (const inputMatch of body.matchAll(/<input\b([^>]*)\/?>/gi)) {
    const attrs = parseAttributes(inputMatch[1] ?? '')
    const name = attrs.name?.trim()
    if (!name) continue
    fields.push({ name, value: attrs.value ?? '' })
  }
  return { action, method, fields }
}

/** 在浏览器中构造纯净隐藏表单并提交，避免直接注入原始 HTML 触发脚本 */
export function submitSafeForm(spec: SafeFormSpec, doc: Document = document): void {
  const form = doc.createElement('form')
  form.method = spec.method
  form.action = spec.action
  form.style.display = 'none'
  for (const field of spec.fields) {
    const input = doc.createElement('input')
    input.type = 'hidden'
    input.name = field.name
    input.value = field.value
    form.appendChild(input)
  }
  doc.body.appendChild(form)
  form.submit()
  form.remove()
}

export function parseCashierAction(raw: unknown, currentOrigin?: string): ParsedCashierAction {
  if (!raw || typeof raw !== 'object') {
    throw new Error('支付服务返回格式异常，请稍后重试')
  }
  const record = raw as Record<string, unknown>
  const attemptNo = typeof record.attemptNo === 'string' ? record.attemptNo.trim() : ''
  const action = typeof record.action === 'string' ? record.action.trim() : ''
  const payload = (record.payload && typeof record.payload === 'object' ? record.payload : {}) as Record<string, unknown>
  const expireAtMs = parseExpireAtMs(record.expireAt)

  switch (action) {
    case 'qrcode': {
      const codeUrl = readNonEmptyString(payload, 'codeUrl', 'qrContent', 'qrCode')
      if (!codeUrl) throw new Error('未获取到支付二维码，请稍后重试')
      return { kind: 'qrcode', attemptNo, codeUrl, expireAtMs }
    }
    case 'redirect': {
      const url = readNonEmptyString(payload, 'url', 'redirectUrl')
      if (!isSafeCashierUrl(url, currentOrigin)) {
        throw new Error('支付跳转地址异常，请更换支付方式重试')
      }
      return { kind: 'redirect', attemptNo, url, expireAtMs }
    }
    case 'form': {
      const formHtml = readNonEmptyString(payload, 'formHtml', 'html')
      extractSafeFormSpec(formHtml, currentOrigin)
      return { kind: 'form', attemptNo, formHtml, expireAtMs }
    }
    case 'jsapi': {
      const source = (payload.payParams && typeof payload.payParams === 'object'
        ? payload.payParams
        : payload) as Record<string, unknown>
      const appId = readNonEmptyString(source, 'appId')
      const timeStamp = readNonEmptyString(source, 'timeStamp')
      const nonceStr = readNonEmptyString(source, 'nonceStr')
      const pkg = readNonEmptyString(source, 'package')
      const signType = readNonEmptyString(source, 'signType')
      const paySign = readNonEmptyString(source, 'paySign')
      if (!appId || !timeStamp || !nonceStr || !pkg || !signType || !paySign) {
        throw new Error('微信支付参数不完整，请更换支付方式重试')
      }
      return {
        kind: 'jsapi',
        attemptNo,
        params: { appId, timeStamp, nonceStr, package: pkg, signType, paySign },
        expireAtMs,
      }
    }
    case 'direct':
      return { kind: 'direct', attemptNo }
    default:
      throw new Error('暂不支持当前支付响应动作，请更换支付方式重试')
  }
}

export interface WeixinJsBridgeLike {
  invoke: (name: string, params: WechatJsapiParams, cb: (res: { err_msg?: string }) => void) => void
}

function waitWeixinBridge(timeoutMs = 3000): Promise<WeixinJsBridgeLike | null> {
  if (typeof window === 'undefined') return Promise.resolve(null)
  const win = window as unknown as { WeixinJSBridge?: WeixinJsBridgeLike }
  if (win.WeixinJSBridge) return Promise.resolve(win.WeixinJSBridge)
  if (typeof document === 'undefined') return Promise.resolve(null)

  return new Promise((resolve) => {
    const timer = setTimeout(() => {
      document.removeEventListener('WeixinJSBridgeReady', onReady)
      resolve(win.WeixinJSBridge ?? null)
    }, timeoutMs)
    function onReady() {
      clearTimeout(timer)
      document.removeEventListener('WeixinJSBridgeReady', onReady)
      resolve(win.WeixinJSBridge ?? null)
    }
    document.addEventListener('WeixinJSBridgeReady', onReady, { once: true })
  })
}

export async function invokeWechatJsapi(
  params: WechatJsapiParams,
  injectedBridge?: WeixinJsBridgeLike | null,
): Promise<'ok' | 'cancel' | 'fail'> {
  const bridge = injectedBridge !== undefined ? injectedBridge : await waitWeixinBridge()
  if (!bridge) return 'fail'
  return new Promise((resolve) => {
    bridge.invoke('getBrandWCPayRequest', params, (res) => {
      const msg = res?.err_msg ?? ''
      if (msg === 'get_brand_wcpay_request:ok') resolve('ok')
      else if (msg === 'get_brand_wcpay_request:cancel') resolve('cancel')
      else resolve('fail')
    })
  })
}

function terminalUnpaidMessage(status: PaymentAttemptStatus): string {
  switch (status) {
    case 'EXPIRED':
      return '当前支付二维码或链接已过期，请重新发起支付'
    case 'CLOSED':
      return '当前支付单已关闭，请重新发起支付或更换支付方式'
    case 'DUPLICATE_REFUNDED':
      return '检测到重复支付已自动原路退回，请确认订单状态'
    default:
      return '支付未完成，请重试或更换其他支付方式'
  }
}

export interface AttemptPollerOptions {
  api: BuyerApi
  intervalMs?: number
  maxTicks?: number
  onPaid: (attemptNo: string) => void | Promise<void>
  onTerminalUnpaid?: (status: PaymentAttemptStatus, message: string) => void
  onTimeout?: () => void
}

export function createAttemptPoller(options: AttemptPollerOptions) {
  const intervalMs = options.intervalMs ?? 2000
  const maxTicks = options.maxTicks ?? 150
  let generation = 0
  let timer: ReturnType<typeof setInterval> | undefined

  function stop() {
    generation += 1
    if (timer !== undefined) {
      clearInterval(timer)
      timer = undefined
    }
  }

  function start(target: { sn: string, attemptNo: string, terminal: Terminal }) {
    stop()
    const currentGen = generation
    let ticks = 0
    let busy = false

    timer = setInterval(async () => {
      if (busy || currentGen !== generation) return
      busy = true
      ticks += 1
      try {
        if (target.attemptNo) {
          const st = await attemptStatus(options.api, target.attemptNo)
          if (currentGen !== generation) return
          if (st.paid || st.status === 'SUCCEEDED') {
            stop()
            await options.onPaid(target.attemptNo)
            return
          }
          if (st.status === 'DUPLICATE_REFUNDED') {
            const wholeTradePaid = (await payResult(options.api, target.sn, target.terminal).catch(() => false)) === true
            if (currentGen !== generation) return
            stop()
            if (wholeTradePaid) {
              await options.onPaid(target.attemptNo)
            }
            else {
              options.onTerminalUnpaid?.(st.status, terminalUnpaidMessage(st.status))
            }
            return
          }
          if (st.status === 'EXPIRED' || st.status === 'CLOSED' || st.status === 'FAILED') {
            stop()
            options.onTerminalUnpaid?.(st.status, terminalUnpaidMessage(st.status))
            return
          }
        }
        else {
          const ok = (await payResult(options.api, target.sn, target.terminal)) === true
          if (currentGen !== generation) return
          if (ok) {
            stop()
            await options.onPaid('')
            return
          }
        }

        if (ticks >= maxTicks && currentGen === generation) {
          stop()
          options.onTimeout?.()
        }
      }
      catch {
        if (ticks >= maxTicks && currentGen === generation) {
          stop()
          options.onTimeout?.()
        }
      }
      finally {
        busy = false
      }
    }, intervalMs)
  }

  return { start, stop }
}

/** 结果页主动查单核实：优先调 attemptStatus 触发后端原通道实时补单，必要时回退整单 result */
export async function verifyTradePayment(options: {
  api: BuyerApi
  sn: string
  attemptNo?: string
  terminal: Terminal
  maxRounds?: number
  intervalMs?: number
  isCancelled?: () => boolean
}): Promise<{ paid: boolean, orderSns?: string[] }> {
  const maxRounds = options.maxRounds ?? 6
  const intervalMs = options.intervalMs ?? 2000
  const attemptNo = options.attemptNo?.trim() ?? ''

  for (let round = 0; round < maxRounds; round++) {
    if (options.isCancelled?.()) return { paid: false }

    if (attemptNo) {
      try {
        const st = await attemptStatus(options.api, attemptNo)
        if (st.paid || st.status === 'SUCCEEDED') {
          return { paid: true, orderSns: st.orderSns }
        }
        if (st.status === 'EXPIRED' || st.status === 'CLOSED' || st.status === 'FAILED' || st.status === 'DUPLICATE_REFUNDED') {
          const fallbackPaid = (await payResult(options.api, options.sn, options.terminal).catch(() => false)) === true
          return { paid: fallbackPaid, orderSns: fallbackPaid ? st.orderSns : undefined }
        }
      }
      catch {
        if ((await payResult(options.api, options.sn, options.terminal).catch(() => false)) === true) {
          return { paid: true }
        }
      }
    }
    else if ((await payResult(options.api, options.sn, options.terminal).catch(() => false)) === true) {
      return { paid: true }
    }

    if (round < maxRounds - 1) {
      await new Promise<void>((resolve) => { setTimeout(resolve, intervalMs) })
    }
  }

  return { paid: false }
}

function resolveStorage(injected?: Storage): Storage | null {
  if (injected) return injected
  if (typeof sessionStorage !== 'undefined') return sessionStorage
  return null
}

export function savePaySession(
  sn: string,
  data: { method?: PaymentMethod, attemptNo?: string },
  injectedStorage?: Storage,
  now = Date.now(),
): void {
  const storage = resolveStorage(injectedStorage)
  if (!storage || !sn) return
  const prev = loadPaySession(sn, storage)
  const record: StoredPaySession = {
    sn,
    method: data.method ?? prev?.method,
    attemptNo: data.attemptNo !== undefined ? data.attemptNo : (prev?.attemptNo ?? ''),
    updatedAt: now,
  }
  const serialized = JSON.stringify(record)
  storage.setItem(`liroam.pay.${sn}`, serialized)
  storage.setItem(LAST_SESSION_KEY, serialized)
}

export function loadPaySession(sn: string, injectedStorage?: Storage): StoredPaySession | null {
  const storage = resolveStorage(injectedStorage)
  if (!storage || !sn) return null
  const raw = storage.getItem(`liroam.pay.${sn}`)
  if (!raw) return null
  if (isKnownPaymentMethod(raw)) {
    return { sn, method: raw, attemptNo: '', updatedAt: 0 }
  }
  try {
    const parsed = JSON.parse(raw) as Partial<StoredPaySession>
    if (!parsed || typeof parsed !== 'object') return null
    return {
      sn,
      method: typeof parsed.method === 'string' && isKnownPaymentMethod(parsed.method) ? parsed.method : undefined,
      attemptNo: typeof parsed.attemptNo === 'string' ? parsed.attemptNo : '',
      updatedAt: typeof parsed.updatedAt === 'number' ? parsed.updatedAt : 0,
    }
  }
  catch {
    return null
  }
}

export function loadRecentPaySession(injectedStorage?: Storage, now = Date.now()): StoredPaySession | null {
  const storage = resolveStorage(injectedStorage)
  if (!storage) return null
  const raw = storage.getItem(LAST_SESSION_KEY)
  if (!raw) return null
  try {
    const parsed = JSON.parse(raw) as Partial<StoredPaySession>
    if (!parsed || typeof parsed.sn !== 'string' || !parsed.sn) return null
    const updatedAt = typeof parsed.updatedAt === 'number' ? parsed.updatedAt : 0
    if (!updatedAt || now - updatedAt > RECENT_SESSION_TTL_MS) return null
    return {
      sn: parsed.sn,
      method: typeof parsed.method === 'string' && isKnownPaymentMethod(parsed.method) ? parsed.method : undefined,
      attemptNo: typeof parsed.attemptNo === 'string' ? parsed.attemptNo : '',
      updatedAt,
    }
  }
  catch {
    return null
  }
}

export function clearPaySession(sn: string, injectedStorage?: Storage): void {
  const storage = resolveStorage(injectedStorage)
  if (!storage) return
  if (sn) storage.removeItem(`liroam.pay.${sn}`)
  const last = loadRecentPaySession(storage)
  if (!sn || last?.sn === sn) {
    storage.removeItem(LAST_SESSION_KEY)
  }
}
