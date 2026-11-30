<script setup lang="ts">
import { renderSVG } from 'uqr'
import {
  attemptStatus,
  cashierDetail,
  clearPaySession,
  createAttemptPoller,
  extractSafeFormSpec,
  invokeWechatJsapi,
  launchPayment,
  loadPaySession,
  orderSnList,
  payCountdown,
  payResult,
  savePaySession,
  submitSafeForm,
  type CashierDetail,
} from '~/services/cashier'
import {
  PAYMENT_MARKS,
  PAYMENT_METHOD_LABEL,
  PAYMENT_QR_HINTS,
  preferredMethod,
  visibleMethods,
  type PaymentMethod,
} from '~/utils/terminal'
import { formatYuan } from '~/utils/money'

// 收银台：/pay/<交易单号>[?method=确认订单页预选的方式]。
// 可用支付方式与排序完全以服务端动态路由下发的 tradeDetail.support / methods 为准，发起支付后按返回 action 动态分发并按 attemptNo 轮询状态。
definePageMeta({ middleware: 'auth', hideTabs: true })
useHead({ title: '支付' })

const { $buyerApi, $terminal } = useNuxtApp()
const route = useRoute()
const router = useRouter()
const toast = useToast()

const sn = String(route.params.sn ?? '')
const detail = ref<CashierDetail | null>(null)
const error = ref('')
const activeMethod = ref<PaymentMethod | null>(null)
const activeAttemptNo = ref('')
const invoking = ref(false)
const checkingPaid = ref(false)
const qrSvgDataUrl = ref('')
const attemptNotice = ref('')
const now = ref(Date.now())

const methods = computed(() => detail.value
  ? visibleMethods(detail.value.support ?? [], $terminal, detail.value.methods)
  : [])
const countdown = computed(() => payCountdown(detail.value?.autoCancel, now.value))
const orderSns = computed(() => orderSnList(detail.value?.orderSns).join('、'))
const walletEnough = computed(() => Boolean(detail.value && detail.value.walletValue >= detail.value.price))
const walletShortfall = computed(() => detail.value ? Math.max(0, detail.value.price - detail.value.walletValue) : 0)
const qrHint = computed(() => (activeMethod.value && activeMethod.value !== 'WALLET')
  ? PAYMENT_QR_HINTS[activeMethod.value]
  : '')

function toResult(attemptNo = activeAttemptNo.value) {
  const query: Record<string, string> = { sn }
  if (attemptNo) query.attemptNo = attemptNo
  return navigateTo({ path: '/pay/result', query }, { replace: true })
}

const poller = createAttemptPoller({
  api: $buyerApi,
  intervalMs: 2000,
  onPaid: async (resolvedAttemptNo) => {
    await toResult(resolvedAttemptNo || activeAttemptNo.value)
  },
  onTerminalUnpaid: (_status, message) => {
    qrSvgDataUrl.value = ''
    attemptNotice.value = message
  },
  onTimeout: () => {
    qrSvgDataUrl.value = ''
    attemptNotice.value = '等待支付结果超时，若已完成付款请点击下方按钮核实，或重新发起支付'
  },
})

function markClass(m: PaymentMethod): string {
  if (m === 'WECHAT') return 'bg-(--lr-mist) text-(--lr-primary-active)'
  if (m === 'ALIPAY') return 'bg-primary text-inverted'
  if (m === 'UNIONPAY') return 'border border-(--lr-primary-active) bg-(--lr-mist) text-(--lr-primary-active)'
  return 'bg-elevated text-toned'
}

async function choose(method: PaymentMethod) {
  if (method === 'WALLET' && !walletEnough.value) {
    toast.add({ title: '账户余额不足，请选择其他支付方式', color: 'warning' })
    return
  }
  poller.stop()
  activeMethod.value = method
  invoking.value = true
  qrSvgDataUrl.value = ''
  attemptNotice.value = ''
  try {
    const origin = window.location.origin
    const returnUrl = `${origin}/pay/result`
    const action = await launchPayment($buyerApi, {
      sn,
      method,
      terminal: $terminal,
      returnUrl,
    }, origin)

    activeAttemptNo.value = action.attemptNo
    savePaySession(sn, { method, attemptNo: action.attemptNo })

    switch (action.kind) {
      case 'direct':
        await toResult(action.attemptNo)
        return
      case 'qrcode':
        qrSvgDataUrl.value = `data:image/svg+xml;utf8,${encodeURIComponent(renderSVG(action.codeUrl))}`
        poller.start({ sn, attemptNo: action.attemptNo, terminal: $terminal })
        break
      case 'redirect':
        window.location.href = action.url
        break
      case 'form':
        submitSafeForm(extractSafeFormSpec(action.formHtml, origin))
        break
      case 'jsapi': {
        poller.start({ sn, attemptNo: action.attemptNo, terminal: $terminal })
        const outcome = await invokeWechatJsapi(action.params)
        if (outcome === 'ok') {
          poller.stop()
          await toResult(action.attemptNo)
          return
        }
        poller.stop()
        attemptNotice.value = outcome === 'cancel'
          ? '已取消微信支付，可重新发起或更换其他支付方式'
          : '调起微信支付失败，请重试或更换其他支付方式'
        break
      }
    }
  }
  catch (e) {
    poller.stop()
    activeMethod.value = null
    activeAttemptNo.value = ''
    clearPaySession(sn)
    toast.add({ title: (e as Error).message, color: 'error' })
  }
  finally {
    invoking.value = false
  }
}

async function confirmPaid() {
  checkingPaid.value = true
  try {
    if (activeAttemptNo.value) {
      const st = await attemptStatus($buyerApi, activeAttemptNo.value).catch(() => null)
      if (st && (st.paid || st.status === 'SUCCEEDED')) {
        poller.stop()
        await toResult(activeAttemptNo.value)
        return
      }
    }
    if ((await payResult($buyerApi, sn, $terminal).catch(() => false)) === true) {
      poller.stop()
      await toResult(activeAttemptNo.value)
      return
    }
    toast.add({ title: '还没有收到支付结果，请稍候或重新打开支付', color: 'warning' })
  }
  finally {
    checkingPaid.value = false
  }
}

function change() {
  poller.stop()
  activeMethod.value = null
  activeAttemptNo.value = ''
  qrSvgDataUrl.value = ''
  attemptNotice.value = ''
  clearPaySession(sn)
}

let ticker: ReturnType<typeof setInterval> | undefined
onMounted(async () => {
  ticker = setInterval(() => { now.value = Date.now() }, 1000)
  if (!sn) {
    error.value = '没有找到要支付的订单'
    return
  }
  try {
    detail.value = await cashierDetail($buyerApi, sn, $terminal)
    if ((await payResult($buyerApi, sn, $terminal).catch(() => false)) === true) {
      await toResult('')
      return
    }

    const saved = loadPaySession(sn)
    const restored = preferredMethod(methods.value, saved?.method)
    if (restored && saved?.attemptNo) {
      activeMethod.value = restored
      activeAttemptNo.value = saved.attemptNo
      poller.start({ sn, attemptNo: saved.attemptNo, terminal: $terminal })
      return
    }

    const rawPreferred = typeof route.query.method === 'string' ? route.query.method : undefined
    if (rawPreferred) {
      await router.replace({ query: {} })
      const preferred = preferredMethod(methods.value, rawPreferred)
      if (preferred && (preferred !== 'WALLET' || walletEnough.value)) {
        await choose(preferred)
      }
      else {
        toast.add({
          title: preferred === 'WALLET'
            ? '账户余额不足，请选择其他支付方式'
            : '所选支付方式当前暂未开放，请选择以下可用方式',
          color: 'warning',
        })
      }
    }
  }
  catch (e) {
    error.value = (e as Error).message
  }
})

onBeforeUnmount(() => {
  poller.stop()
  clearInterval(ticker)
})
</script>

<template>
  <div>
    <BackBar title="支付" fallback="/orders" />
    <UContainer class="max-w-xl py-4 md:py-10">
      <UAlert v-if="error" color="error" variant="subtle" :title="error" :actions="[{ label: '查看订单', to: '/orders', color: 'neutral', variant: 'outline' }]" />
      <USkeleton v-else-if="!detail" class="h-48 w-full" />

      <UCard v-else>
        <div class="space-y-6 text-center">
          <div>
            <p class="text-sm text-muted">
              订单 {{ orderSns || sn }}
            </p>
            <p class="mt-1.5 text-3xl font-semibold text-(--lr-accent-text)">
              {{ formatYuan(detail.price) }}
            </p>
            <p v-if="countdown" class="mt-1.5 text-sm text-muted">
              请在 {{ countdown }} 内完成支付
            </p>
          </div>

          <div v-if="qrSvgDataUrl && activeMethod" class="flex flex-col items-center gap-2.5">
            <img
              :src="qrSvgDataUrl"
              :alt="`${PAYMENT_METHOD_LABEL[activeMethod]}收款二维码`"
              class="size-52 border border-muted bg-default p-2"
            >
            <p class="text-toned">
              {{ qrHint }}
            </p>
            <p class="text-sm text-muted">
              支付完成后页面自动跳转
            </p>
            <div class="flex flex-wrap justify-center gap-2 pt-1">
              <UButton
                size="sm"
                variant="outline"
                color="neutral"
                icon="i-lucide-refresh-cw"
                :loading="invoking"
                label="刷新二维码"
                @click="choose(activeMethod)"
              />
              <UButton
                size="sm"
                variant="ghost"
                color="neutral"
                :loading="checkingPaid"
                label="我已完成支付"
                @click="confirmPaid"
              />
            </div>
          </div>

          <div v-else-if="attemptNotice && activeMethod" class="space-y-3 text-left">
            <UAlert color="warning" variant="subtle" :title="attemptNotice" />
            <UButton
              block
              size="xl"
              :loading="invoking"
              :label="`重新发起${PAYMENT_METHOD_LABEL[activeMethod]}`"
              @click="choose(activeMethod)"
            />
            <UButton
              block
              size="lg"
              variant="outline"
              color="neutral"
              :loading="checkingPaid"
              label="我已完成支付"
              @click="confirmPaid"
            />
          </div>

          <div v-else-if="activeMethod" class="space-y-3 text-left">
            <p class="flex gap-2.5 rounded-(--lr-radius-tip) bg-(--lr-mist) px-3.5 py-3 text-sm text-(--lr-primary-active)">
              <UIcon name="i-lucide-clock" class="mt-0.5 size-4 flex-none" />
              <span>正在等待支付结果，已在支付应用完成付款的请稍候</span>
            </p>
            <UButton block size="xl" :loading="invoking" label="重新打开支付" @click="choose(activeMethod)" />
            <UButton block size="lg" variant="outline" color="neutral" :loading="checkingPaid" label="我已完成支付" @click="confirmPaid" />
          </div>

          <div v-else class="space-y-2.5 text-left">
            <p v-if="!methods.length" class="text-sm text-muted">
              当前环境暂无可用的支付方式，请换用手机浏览器或电脑打开本页
            </p>
            <button
              v-for="m in methods"
              :key="m"
              type="button"
              :disabled="invoking || (m === 'WALLET' && !walletEnough)"
              class="flex w-full items-center justify-between border border-muted bg-default px-4 py-3.5 text-left transition hover:border-(--lr-primary-active) disabled:cursor-not-allowed disabled:opacity-60"
              @click="choose(m)"
            >
              <span class="flex items-center gap-3">
                <span
                  class="inline-flex size-6 shrink-0 items-center justify-center rounded-(--lr-radius-tip) text-xs font-semibold"
                  :class="markClass(m)"
                >{{ PAYMENT_MARKS[m] }}</span>
                <span class="font-medium text-highlighted">{{ PAYMENT_METHOD_LABEL[m] }}</span>
              </span>
              <span v-if="m === 'WALLET'" class="text-sm tabular-nums" :class="walletEnough ? 'text-muted' : 'text-(--lr-accent-text)'">
                {{ walletEnough ? `可用 ${formatYuan(detail.walletValue)}` : `可用 ${formatYuan(detail.walletValue)}，还差 ${formatYuan(walletShortfall)}` }}
              </span>
              <UIcon v-else name="i-lucide-chevron-right" class="size-4 text-muted" />
            </button>
          </div>

          <UButton v-if="activeMethod" variant="link" color="neutral" label="更换支付方式" @click="change" />
        </div>
      </UCard>
    </UContainer>
  </div>
</template>
