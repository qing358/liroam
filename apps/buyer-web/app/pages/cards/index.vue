<script setup lang="ts">
import { listCards, type CardView } from '~/services/cards'
import { notifications } from '~/services/account'
import { CARD_GROUPS, cardGroup, expiryNotices, type CardGroup } from '~/utils/cards'

// 我的卡（稿 09）：按使用中 / 待安装 / 配送中 / 已结束分组；顶部到期提醒取站内消息
definePageMeta({ middleware: 'auth' })
useHead({ title: '我的卡' })

const { $buyerApi } = useNuxtApp()
const cards = ref<CardView[] | null>(null)
const error = ref('')
const notices = ref<ReturnType<typeof expiryNotices>>([])
const active = ref<CardGroup>('active')

const grouped = computed(() => {
  const map = new Map<CardGroup, CardView[]>(CARD_GROUPS.map((g) => [g.key, []]))
  for (const c of cards.value ?? []) map.get(cardGroup(c))!.push(c)
  return map
})
const tabs = computed(() => CARD_GROUPS.map((g) => {
  const n = grouped.value.get(g.key)!.length
  return { value: g.key, label: n && g.key !== 'ended' ? `${g.label} ${n}` : g.label }
}))
const shown = computed(() => grouped.value.get(active.value) ?? [])
const cardName = (id: number | null) => cards.value?.find((c) => c.id === id)?.productName

async function load() {
  error.value = ''
  try {
    cards.value = await listCards($buyerApi)
    const first = CARD_GROUPS.find((g) => grouped.value.get(g.key)!.length)
    if (first) active.value = first.key
  }
  catch (e) {
    error.value = (e as Error).message
  }
  notices.value = expiryNotices(await notifications($buyerApi).catch(() => null))
}

onMounted(load)
</script>

<template>
  <UContainer class="py-6 md:py-10 space-y-4">
    <div class="flex items-center justify-between gap-3">
      <h1 class="text-2xl font-semibold text-highlighted">
        我的卡
      </h1>
      <UButton to="/account/claim" size="sm" variant="outline" color="neutral" icon="i-lucide-link" label="认领渠道订单" />
    </div>

    <UAlert
      v-for="n in notices"
      :key="n.id"
      icon="i-lucide-bell"
      color="neutral"
      variant="subtle"
      :title="cardName(n.cardAssetId) ? `${cardName(n.cardAssetId)}：${n.text}` : n.text"
      :actions="n.cardAssetId ? [{ label: '去加包', to: `/cards/${n.cardAssetId}/topup`, variant: 'link' }] : []"
    />

    <div v-if="cards === null && !error" class="grid gap-4 md:grid-cols-2">
      <USkeleton v-for="i in 4" :key="i" class="h-40" />
    </div>

    <UEmpty v-else-if="error" icon="i-lucide-globe" title="网络不太稳定" :description="error" :actions="[{ label: '重试', variant: 'outline', onClick: load }]" />

    <UEmpty
      v-else-if="!cards?.length"
      icon="i-lucide-card-sim"
      title="还没有卡"
      description="选好目的地，付款后卡会出现在这里"
      :actions="[{ label: '去选卡', to: '/' }, { label: '认领渠道订单', to: '/account/claim', variant: 'outline', color: 'neutral' }]"
    />

    <template v-else>
      <UTabs v-model="active" :items="tabs" :content="false" variant="link" />
      <div class="grid gap-4 md:grid-cols-2">
        <SimCard v-for="c in shown" :key="c.id" :card="c" />
      </div>
      <p v-if="!shown.length" class="py-10 text-center text-sm text-muted">
        这里还没有卡
      </p>
    </template>
  </UContainer>
</template>
