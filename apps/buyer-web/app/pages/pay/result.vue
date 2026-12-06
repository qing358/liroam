<script setup lang="ts">
import {
  cashierDetail,
  clearPaySession,
  loadPaySession,
  loadRecentPaySession,
  orderSnList,
  verifyTradePayment,
} from '~/services/cashier'
import { cardsOfOrder } from '~/services/cards'
import { deliveryProgress, toOrderBrief, type DeliveryProgress } from '~/services/delivery'
import { orderDetail } from '~/services/orders'
import { deliveryEmailHint } from '~/utils/account'

// 支付结果：/pay/result?sn=<交易单号>[&attemptNo=<尝试单号>]（兼容 /payDone 回跳别名）。
// 优先按 attemptNo 轮询触发服务端原通道实时主动查单与入账补单，必要时回退整单 result，确认已付后衔接开卡交付进度。
definePageMeta({ alias: ['/payDone'], middleware: 'auth', hideTabs: true })
useHead({ title: '支付结果' })

const { $buyerApi, $terminal } = useNuxtApp()
const { member, load: loadMember } = useMember()
const config = useRuntimeConfig()
const route = useRoute()
const emailHint = computed(() => deliveryEmailHint(member.value?.email))

const initialSn = typeof route.query.sn === 'string' ? route.query.sn : ''
const initialAttemptNo = typeof route.query.attemptNo === 'string' ? route.query.attemptNo : ''

const resolvedSn = ref(initialSn)
const resolvedAttemptNo = ref(initialAttemptNo)
const byCard = Boolean(config.public.cardsByOrder)

const state = ref<'checking' | 'unpaid' | 'paid'>(initialSn ? 'checking' : 'paid')
const rechecking = ref(false)
const progress = ref<DeliveryProgress | null>(null)
const slow = ref(false)
const error = ref('')

let unmounted = false
let timer: ReturnType<typeof setTimeout> | undefined

async function loadProgress(orderSn: string) {
  const [order, cards] = await Promise.all([
    orderDetail($buyerApi, orderSn),
    byCard ? cardsOfOrder($buyerApi, orderSn) : Promise.resolve(null),
  ])
  progress.value = deliveryProgress(toOrderBrief(order), cards)
}

const POLL_MS = 3000
const SLOW_AFTER = 60
async function poll(orderSn: string, tries = 0) {
  if (unmounted) return
  try {
    await loadProgress(orderSn)
  }
  catch (e) {
    error.value = (e as Error).message
  }
  if (progress.value?.done || unmounted) return
  if (tries >= SLOW_AFTER) {
    slow.value = true
    return
  }
  // 只按订单状态时 eSIM 进度不会变，不必轮询
  if (progress.value && !progress.value.physical && !byCard) return
  timer = setTimeout(() => poll(orderSn, tries + 1), POLL_MS)
}

async function runVerification() {
  const sn = resolvedSn.value
  if (!sn) return
  state.value = 'checking'
  error.value = ''
  try {
    const verification = await verifyTradePayment({
      api: $buyerApi,
      sn,
      attemptNo: resolvedAttemptNo.value,
      terminal: $terminal,
      maxRounds: 6,
      intervalMs: 2000,
      isCancelled: () => unmounted,
    })
    if (unmounted) return
    if (!verification.paid) {
      state.value = 'unpaid'
      return
    }
    clearPaySession(sn)
    state.value = 'paid'
    const firstFromAttempt = verification.orderSns?.[0]
    const [orderSn] = firstFromAttempt
      ? [firstFromAttempt]
      : orderSnList((await cashierDetail($buyerApi, sn, $terminal)).orderSns)
    if (orderSn) await poll(orderSn)
  }
  catch (e) {
    error.value = (e as Error).message
    state.value = 'unpaid'
  }
}

async function recheck() {
  rechecking.value = true
  try {
    await runVerification()
  }
  finally {
    rechecking.value = false
  }
}

onMounted(async () => {
  if (!member.value) loadMember().catch(() => null)
  if (!resolvedSn.value) {
    const recent = loadRecentPaySession()
    if (recent?.sn) {
      resolvedSn.value = recent.sn
      resolvedAttemptNo.value = recent.attemptNo
    }
  }
  else if (!resolvedAttemptNo.value) {
    const saved = loadPaySession(resolvedSn.value)
    if (saved?.attemptNo) {
      resolvedAttemptNo.value = saved.attemptNo
    }
  }

  if (!resolvedSn.value) return
  await runVerification()
})

onBeforeUnmount(() => {
  unmounted = true
  clearTimeout(timer)
})
</script>

<template>
  <div>
    <BackBar title="支付结果" fallback="/cards" />
    <UContainer class="max-w-xl py-4 md:py-10">
      <USkeleton v-if="state === 'checking'" class="h-48 w-full" />

      <UCard v-else-if="state === 'unpaid'">
        <div class="space-y-3 text-center">
          <h1 class="text-xl font-semibold text-highlighted">
            还没有收到支付结果
          </h1>
          <p class="text-toned">
            已在支付应用完成付款的请点击下方按钮重新核实，或返回收银台继续支付。
          </p>
          <UAlert v-if="error" color="warning" variant="subtle" :title="error" />
          <div class="flex flex-wrap justify-center gap-3">
            <UButton :loading="rechecking" label="再次核实支付状态" @click="recheck" />
            <UButton :to="`/pay/${encodeURIComponent(resolvedSn)}`" variant="outline" label="返回支付" />
            <UButton to="/orders" variant="ghost" color="neutral" label="查看订单" />
          </div>
        </div>
      </UCard>

      <UCard v-else>
        <div class="space-y-6">
          <div class="space-y-2 text-center">
            <span class="inline-flex size-14 items-center justify-center rounded-full bg-primary text-inverted">
              <UIcon name="i-lucide-check" class="size-7" />
            </span>
            <h1 class="text-xl font-semibold text-highlighted">
              支付成功
            </h1>
            <p v-if="!progress?.physical" class="text-toned">
              正在开卡，完成后即可安装。
            </p>
          </div>

          <ol v-if="progress" class="space-y-0">
            <li v-for="(s, i) in progress.steps" :key="s.label" class="relative flex gap-3 pb-4 last:pb-0">
              <span
                v-if="i < progress.steps.length - 1"
                class="absolute bottom-0 left-[5px] top-[18px] w-0.5"
                :class="s.state === 'done' ? 'bg-primary' : 'bg-accented'"
              />
              <span
                class="relative mt-1.5 size-3 flex-none rounded-full"
                :class="{ 'bg-primary': s.state === 'done', 'border-[3px] border-primary bg-default': s.state === 'now', 'bg-accented': s.state === 'todo' }"
              />
              <div>
                <b class="font-semibold" :class="s.state === 'todo' ? 'text-muted' : 'text-highlighted'">{{ s.label }}</b>
                <p v-if="s.detail" class="text-sm text-muted">
                  {{ s.detail }}
                </p>
              </div>
            </li>
          </ol>

          <ul v-if="progress?.cards.length" class="divide-y divide-(--ui-border-muted) border border-muted">
            <li v-for="c in progress.cards" :key="c.index" class="flex items-center gap-3 px-3 py-2.5">
              <div class="min-w-0 flex-1">
                <b class="block truncate font-semibold text-highlighted">{{ c.name }}</b>
                <span class="text-sm text-muted">第 {{ c.index }} 张</span>
              </div>
              <UButton v-if="c.ready" size="sm" :to="`/cards/${c.cardId}`" label="去安装" />
              <UBadge v-else color="neutral" variant="soft" label="开卡中" />
            </li>
          </ul>

          <p v-if="slow" class="text-center text-sm text-muted">
            开卡时间较长，完成后会通知你。<NuxtLink to="/help" class="text-primary">联系客服</NuxtLink>
          </p>
          <UAlert
            v-if="!progress?.physical"
            icon="i-lucide-mail"
            color="neutral"
            variant="subtle"
            :title="emailHint.title"
            :actions="emailHint.actionTo ? [{ label: emailHint.actionLabel!, to: emailHint.actionTo, variant: 'link' }] : undefined"
          />
          <UAlert v-if="error" color="warning" variant="subtle" :title="error" />

          <div class="flex flex-wrap justify-center gap-3">
            <UButton v-if="progress?.physical" :to="`/orders/${encodeURIComponent(progress.orderSn)}`" label="查看物流" />
            <UButton to="/cards" variant="outline" label="查看我的卡" />
            <UButton to="/" variant="ghost" color="neutral" label="继续选购" />
          </div>
        </div>
      </UCard>
    </UContainer>
  </div>
</template>
