<script setup lang="ts">
import { cancelOrder, listOrders, orderDetail, type OrderSummary } from '~/services/orders'
import { listRefunds, type RefundCaseView } from '~/services/cards'
import { ORDER_TABS, orderStatusText } from '~/utils/orders'
import { formatYuan } from '~/utils/money'

// 我的订单（稿 13）：壳订单按页签查询；退款页签列本人退款单
definePageMeta({ middleware: 'auth', hideTabs: true })
useHead({ title: '我的订单' })

const { $buyerApi } = useNuxtApp()
const toast = useToast()
const route = useRoute()

const tab = ref(String(route.query.tab ?? '0'))
const current = computed(() => ORDER_TABS[Number(tab.value)] ?? ORDER_TABS[0]!)
const orders = ref<OrderSummary[] | null>(null)
const refunds = ref<RefundCaseView[] | null>(null)
const total = ref(0)
const page = ref(1)
const error = ref('')
const busy = ref<string>()

async function load(more = false) {
  error.value = ''
  page.value = more ? page.value + 1 : 1
  try {
    if (current.value.refunds) {
      refunds.value = await listRefunds($buyerApi).catch(() => [])
      return
    }
    const res = await listOrders($buyerApi, { tag: current.value.tag, pageNumber: page.value })
    orders.value = more ? [...(orders.value ?? []), ...res.records] : res.records
    total.value = res.total
  }
  catch (e) {
    error.value = (e as Error).message
  }
}

async function cancel(sn: string) {
  busy.value = sn
  try {
    await cancelOrder($buyerApi, sn, '不想买了')
    toast.add({ title: '订单已取消', color: 'primary' })
    await load()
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

watch(tab, () => {
  orders.value = null
  refunds.value = null
  load()
})
onMounted(() => load())
</script>

<template>
  <div>
    <BackBar title="我的订单" fallback="/account" />
    <UContainer class="py-6 md:py-10 space-y-4">
      <h1 class="text-2xl font-semibold text-highlighted max-md:hidden">
        我的订单
      </h1>
      <UTabs v-model="tab" :items="ORDER_TABS.map((t, i) => ({ label: t.label, value: String(i) }))" :content="false" variant="link" />

      <UEmpty v-if="error" icon="i-lucide-globe" title="网络不太稳定" :description="error" :actions="[{ label: '重试', variant: 'outline', onClick: () => load() }]" />

      <template v-else-if="current.refunds">
        <USkeleton v-if="!refunds" class="h-32" />
        <UEmpty v-else-if="!refunds.length" icon="i-lucide-undo-2" title="没有退款记录" />
        <UCard v-for="r in refunds ?? []" :key="r.id">
          <div class="flex items-center justify-between gap-2">
            <span class="text-sm text-muted">{{ r.createdText }} · {{ r.cardPlanId === null ? '整张卡' : '加包' }}</span>
            <UBadge :label="r.statusText" variant="subtle" />
          </div>
          <div class="mt-3 flex items-center justify-between gap-2">
            <span class="text-highlighted">{{ r.reason || '退款申请' }}</span>
            <UButton size="sm" variant="outline" color="neutral" :to="`/cards/${r.cardAssetId}/refund`" label="查看进度" />
          </div>
        </UCard>
      </template>

      <template v-else>
        <div v-if="!orders" class="space-y-3">
          <USkeleton v-for="i in 3" :key="i" class="h-32" />
        </div>
        <UEmpty v-else-if="!orders.length" icon="i-lucide-receipt-text" title="暂无订单" :actions="[{ label: '去选卡', to: '/' }]" />
        <UCard v-for="o in orders ?? []" :key="o.sn" :ui="{ body: 'space-y-3' }">
          <div class="flex items-center justify-between gap-2">
            <span class="text-sm text-muted">{{ o.sn }} · {{ o.createTime }}</span>
            <UBadge :label="orderStatusText(o.orderStatus)" :color="o.orderStatus === 'UNPAID' ? 'neutral' : 'primary'" variant="subtle" :class="o.orderStatus === 'UNPAID' ? 'text-(--lr-accent-text)' : ''" />
          </div>
          <div v-for="item in o.orderItems" :key="item.sn" class="flex items-center gap-3">
            <span class="grid size-10 shrink-0 place-items-center rounded-full bg-accented text-primary"><UIcon name="i-lucide-card-sim" class="size-5" /></span>
            <span class="flex-1">
              <b class="text-highlighted">{{ item.name }}</b>
              <span class="block text-sm text-muted">x{{ item.num }}</span>
            </span>
          </div>
          <div class="flex items-center justify-end gap-2">
            <span class="mr-auto tabular-nums text-highlighted">{{ formatYuan(o.flowPrice) }}</span>
            <template v-if="o.orderStatus === 'UNPAID'">
              <UButton size="sm" variant="outline" color="neutral" label="取消订单" :disabled="busy === o.sn" @click="cancel(o.sn)" />
              <UButton size="sm" label="去支付" :loading="busy === o.sn" @click="pay(o.sn)" />
            </template>
            <template v-else>
              <UButton size="sm" variant="outline" color="neutral" :to="`/orders/${encodeURIComponent(o.sn)}`" :label="o.orderStatus === 'DELIVERED' ? '查看物流' : '订单详情'" />
              <UButton v-if="o.orderStatus !== 'CANCELLED'" size="sm" variant="soft" :to="`/orders/${encodeURIComponent(o.sn)}`" label="查看卡" />
            </template>
          </div>
        </UCard>
        <UButton v-if="orders && orders.length < total" block variant="ghost" color="neutral" label="加载更多" @click="load(true)" />
      </template>
    </UContainer>
  </div>
</template>
