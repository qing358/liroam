<script setup lang="ts">
import { cancelOrder, orderDetail, type OrderDetail } from '~/services/orders'
import { cardsOfOrder, type CardView } from '~/services/cards'
import { cardDelivered } from '~/utils/cards'
import { formatYuan } from '~/utils/money'

// 订单详情（稿 14）：入壳；订单信息 + 卡区块（K4，与我的卡同一卡投影，用 CardRow；非旅行卡订单没有卡就不显示）
definePageMeta({ middleware: 'auth', hideTabs: true, account: true })
useHead({ title: '订单详情' })

const { $buyerApi } = useNuxtApp()
const route = useRoute()
const toast = useToast()
const sn = String(route.params.sn)

const detail = ref<OrderDetail | null>(null)
const cards = ref<CardView[]>([])
const error = ref('')
const busy = ref(false)
const confirming = ref(false)
const overview = useAccountOverview()

const summary = computed(() => {
  const status = detail.value?.order.orderStatus
  if (status === 'UNPAID') return '请尽快完成支付，超时订单会自动取消'
  if (status === 'CANCELLED') return '订单已关闭'
  if (!cards.value.length) return '付款后正在为你开卡，完成后会通知你'
  return cards.value.every(cardDelivered) ? '卡已开通，可在下方或我的卡安装' : '部分卡还在开通中，完成后会通知你'
})

async function load() {
  try {
    detail.value = await orderDetail($buyerApi, sn)
    cards.value = await cardsOfOrder($buyerApi, sn).catch(() => [])
  }
  catch (e) {
    error.value = (e as Error).message
  }
}

async function cancel() {
  busy.value = true
  try {
    await cancelOrder($buyerApi, sn, '不想买了')
    confirming.value = false
    toast.add({ title: '订单已取消', color: 'primary' })
    await Promise.all([load(), overview.refresh()])
  }
  catch (e) {
    toast.add({ title: (e as Error).message, color: 'neutral' })
  }
  finally {
    busy.value = false
  }
}

onMounted(load)
</script>

<template>
  <div>
    <BackBar title="订单详情" fallback="/orders" />
    <AccountPanel>
      <UEmpty v-if="error" icon="i-lucide-info" :title="error" :actions="[{ label: '回到我的订单', to: '/orders' }]" />
      <USkeleton v-else-if="!detail" class="h-64" />
      <div v-else class="grid items-start gap-4 xl:grid-cols-[1fr_21rem]">
        <div class="space-y-4">
          <UCard>
            <div class="flex items-center justify-between gap-3">
              <div>
                <h1 class="text-xl font-semibold text-highlighted">
                  {{ detail.orderStatusValue }}
                </h1>
                <p class="text-sm text-muted">
                  {{ summary }}
                </p>
              </div>
              <div v-if="detail.order.orderStatus === 'UNPAID'" class="flex gap-2">
                <UButton size="sm" variant="outline" color="neutral" label="取消订单" @click="confirming = true" />
                <UButton size="sm" label="去支付" :to="`/pay/${encodeURIComponent(detail.order.tradeSn)}`" />
              </div>
            </div>
          </UCard>

          <UCard v-if="cards.length">
            <h3 class="font-semibold text-highlighted">
              卡与激活码
            </h3>
            <div class="mt-1 divide-y divide-default">
              <CardRow v-for="c in cards" :key="c.id" :card="c" />
            </div>
          </UCard>

          <UCard v-else>
            <h3 class="font-semibold text-highlighted">
              商品
            </h3>
            <ul class="mt-2 divide-y divide-default">
              <li v-for="item in detail.orderItems" :key="item.sn" class="flex justify-between gap-3 py-2 text-sm">
                <span>{{ item.goodsName }} x{{ item.num }}</span>
                <span class="tabular-nums">{{ formatYuan(item.subTotal ?? item.goodsPrice * item.num) }}</span>
              </li>
            </ul>
          </UCard>
        </div>

        <aside class="xl:sticky xl:top-24">
          <UCard :ui="{ body: 'space-y-4' }">
            <h3 class="font-semibold text-highlighted">
              订单信息
            </h3>
            <dl class="grid grid-cols-[5rem_1fr] gap-y-2 text-sm">
              <dt class="text-muted">
                订单号
              </dt><dd class="break-all">
                {{ detail.order.sn }}
              </dd>
              <dt class="text-muted">
                下单时间
              </dt><dd>{{ detail.order.createTime }}</dd>
              <template v-if="detail.paymentMethodValue && detail.order.paymentTime">
                <dt class="text-muted">
                  支付方式
                </dt><dd>{{ detail.paymentMethodValue }}</dd>
              </template>
              <template v-if="detail.order.logisticsNo">
                <dt class="text-muted">
                  物流
                </dt><dd>{{ detail.order.logisticsName }} {{ detail.order.logisticsNo }}</dd>
              </template>
              <dt class="text-muted">
                商品金额
              </dt><dd class="tabular-nums">
                {{ formatYuan(detail.order.goodsPrice) }}
              </dd>
              <template v-if="detail.order.freightPrice">
                <dt class="text-muted">
                  运费
                </dt><dd class="tabular-nums">
                  {{ formatYuan(detail.order.freightPrice) }}
                </dd>
              </template>
              <dt class="text-muted">
                实付
              </dt><dd class="font-semibold tabular-nums text-highlighted">
                {{ formatYuan(detail.order.flowPrice) }}
              </dd>
            </dl>
            <UButton block variant="outline" color="neutral" to="/help" label="联系客服" />
          </UCard>
        </aside>
      </div>
      <OrderCancelConfirm v-model:open="confirming" :busy="busy" @confirm="cancel" />
    </AccountPanel>
  </div>
</template>
