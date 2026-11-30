<script setup lang="ts">
import { cancelOrder, listOrders, orderDetail, type OrderSummary } from '~/services/orders'
import { listRefunds, type RefundCaseView } from '~/services/cards'
import { countLabel } from '~/utils/account'
import { refundProgress } from '~/utils/cards'
import { ORDER_TABS, orderActions, orderStatusText, orderTabIndex } from '~/utils/orders'
import { formatYuan } from '~/utils/money'

// 我的订单（稿 13）：入壳；页签带数量并写在地址 ?tab=；壳订单按页签查询，退款页签列本人退款单
definePageMeta({ middleware: 'auth', hideTabs: true, account: true, accountTitle: '我的订单' })
useHead({ title: '我的订单' })

const { $buyerApi } = useNuxtApp()
const toast = useToast()
const route = useRoute()
const router = useRouter()
const overview = useAccountOverview()

const tab = ref(orderTabIndex(route.query.tab))
const current = computed(() => ORDER_TABS[Number(tab.value)] ?? ORDER_TABS[0]!)
const orders = ref<OrderSummary[] | null>(null)
const refunds = ref<RefundCaseView[] | null>(null)
const counts = ref<(number | undefined)[]>([])
const total = ref(0)
const page = ref(1)
const error = ref('')
const busy = ref<string>()
const cancelling = ref<string>()
const confirming = ref(false)

const tabItems = computed(() => ORDER_TABS.map((t, i) => ({ label: countLabel(t.label, counts.value[i]), value: String(i) })))
const unfinished = (list: RefundCaseView[]) => list.filter((r) => !refundProgress(r).finished).length

async function load(more = false) {
  error.value = ''
  page.value = more ? page.value + 1 : 1
  const index = Number(tab.value)
  try {
    if (current.value.refunds) {
      refunds.value = await listRefunds($buyerApi).catch(() => [])
      counts.value[index] = unfinished(refunds.value)
      return
    }
    const res = await listOrders($buyerApi, { tag: current.value.tag, pageNumber: page.value })
    orders.value = more ? [...(orders.value ?? []), ...res.records] : res.records
    total.value = res.total
    counts.value[index] = res.total
  }
  catch (e) {
    error.value = (e as Error).message
  }
}

// 其它页签的数量：每个页签一次轻量查询，失败就不显示数字
async function loadCounts() {
  const index = Number(tab.value)
  const next = await Promise.all(ORDER_TABS.map((t) => (t.refunds
    ? listRefunds($buyerApi).then(unfinished).catch(() => undefined)
    : listOrders($buyerApi, { tag: t.tag }).then((r) => r.total).catch(() => undefined))))
  counts.value = next.map((n, i) => (i === index ? counts.value[i] ?? n : n))
}

function askCancel(sn: string) {
  cancelling.value = sn
  confirming.value = true
}

async function cancel() {
  if (!cancelling.value) return
  busy.value = cancelling.value
  try {
    await cancelOrder($buyerApi, cancelling.value, '不想买了')
    confirming.value = false
    toast.add({ title: '订单已取消', color: 'primary' })
    await Promise.all([load(), loadCounts(), overview.refresh()])
  }
  catch (e) {
    toast.add({ title: (e as Error).message, color: 'neutral' })
  }
  finally {
    busy.value = undefined
  }
}

// 收银台按交易单付款（K7），订单列表没有交易单号，从详情取
async function pay(sn: string) {
  busy.value = sn
  try {
    const detail = await orderDetail($buyerApi, sn)
    await navigateTo(`/pay/${encodeURIComponent(detail.order.tradeSn)}`)
  }
  catch (e) {
    toast.add({ title: (e as Error).message, color: 'neutral' })
  }
  finally {
    busy.value = undefined
  }
}

watch(() => route.query.tab, (q) => {
  tab.value = orderTabIndex(q)
})
watch(tab, (value) => {
  router.replace({ query: { ...route.query, tab: value === '0' ? undefined : value } })
  orders.value = null
  refunds.value = null
  load()
})
onMounted(() => Promise.all([load(), loadCounts()]))
</script>

<template>
  <div>
    <BackBar title="我的订单" fallback="/account" />
    <AccountPanel>
      <UTabs v-model="tab" :items="tabItems" :content="false" variant="link" />

      <UEmpty v-if="error" icon="i-lucide-globe" title="网络不太稳定" :description="error" :actions="[{ label: '重试', variant: 'outline', onClick: () => load() }]" />

      <template v-else-if="current.refunds">
        <USkeleton v-if="!refunds" class="h-28" />
        <UEmpty v-else-if="!refunds.length" icon="i-lucide-undo-2" title="没有退款记录" />
        <UCard v-for="r in refunds ?? []" :key="r.id" :ui="{ body: 'space-y-3 p-4 sm:p-4' }">
          <div class="flex items-center justify-between gap-2">
            <span class="flex flex-wrap gap-x-3 text-sm text-muted">
              <span>{{ r.createdText }}</span>
              <span>{{ r.cardPlanId === null ? '整张卡' : '加包' }}</span>
            </span>
            <UBadge :label="r.statusText" variant="subtle" />
          </div>
          <div class="flex items-center justify-between gap-2">
            <span class="text-highlighted">{{ r.reason || '退款申请' }}</span>
            <UButton size="sm" variant="outline" color="neutral" :to="`/cards/${r.cardAssetId}/refund`" label="查看进度" />
          </div>
        </UCard>
      </template>

      <template v-else>
        <div v-if="!orders" class="space-y-3">
          <USkeleton v-for="i in 3" :key="i" class="h-28" />
        </div>
        <UEmpty v-else-if="!orders.length" icon="i-lucide-receipt-text" title="暂无订单" :actions="[{ label: '去选卡', to: '/' }]" />
        <UCard v-for="o in orders ?? []" :key="o.sn" :ui="{ body: 'space-y-3 p-4 sm:p-4' }">
          <div class="flex items-center justify-between gap-2">
            <span class="flex min-w-0 flex-wrap gap-x-3 text-xs text-muted">
              <span class="truncate">{{ o.sn }}</span>
              <span>{{ o.createTime }}</span>
            </span>
            <UBadge :label="orderStatusText(o.orderStatus)" :color="o.orderStatus === 'UNPAID' ? 'neutral' : 'primary'" variant="subtle" :class="o.orderStatus === 'UNPAID' ? 'text-(--lr-accent-text)' : ''" />
          </div>
          <div class="flex items-start gap-3">
            <div class="min-w-0 flex-1 space-y-2">
              <div v-for="item in o.orderItems" :key="item.sn" class="flex items-center gap-3">
                <span class="grid size-10 shrink-0 place-items-center bg-accented text-primary"><UIcon name="i-lucide-card-sim" class="size-5" /></span>
                <span class="min-w-0 flex-1">
                  <b class="block truncate text-highlighted">{{ item.name }}</b>
                  <span class="block text-sm text-muted">x{{ item.num }}</span>
                </span>
              </div>
            </div>
            <div class="shrink-0 text-right">
              <p class="text-xs text-muted">
                实付
              </p>
              <p class="font-semibold tabular-nums text-highlighted">
                {{ formatYuan(o.flowPrice) }}
              </p>
            </div>
          </div>
          <div class="flex items-center justify-end gap-2">
            <template v-for="a in orderActions(o)" :key="a.key">
              <UButton v-if="a.key === 'cancel'" size="sm" variant="outline" color="neutral" :label="a.label" :disabled="busy === o.sn" @click="askCancel(o.sn)" />
              <UButton v-else-if="a.key === 'pay'" size="sm" :label="a.label" :loading="busy === o.sn" @click="pay(o.sn)" />
              <UButton
                v-else
                size="sm"
                :variant="a.tone === 'soft' ? 'soft' : 'outline'"
                :color="a.tone === 'soft' ? 'primary' : 'neutral'"
                :to="`/orders/${encodeURIComponent(o.sn)}`"
                :label="a.label"
              />
            </template>
          </div>
        </UCard>
        <UButton v-if="orders && orders.length < total" block variant="ghost" color="neutral" label="加载更多" @click="load(true)" />
      </template>

      <OrderCancelConfirm v-model:open="confirming" :busy="Boolean(busy)" @confirm="cancel" />
    </AccountPanel>
  </div>
</template>
