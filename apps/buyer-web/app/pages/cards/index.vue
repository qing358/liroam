<script setup lang="ts">
import { listCards, type CardView } from '~/services/cards'
import { notifications } from '~/services/account'
import { cardGroup, cardTabs, cardWarning, expiryNotices, firstCardGroup, type CardGroup } from '~/utils/cards'

// 我的卡（稿 09）：入壳；状态页签带数量；低流量与到期提醒合成顶部一条，点击定位到卡
definePageMeta({ middleware: 'auth', account: true, accountTitle: '我的卡' })
useHead({ title: '我的卡' })

const { $buyerApi } = useNuxtApp()
const cards = ref<CardView[] | null>(null)
const error = ref('')
const notices = ref<ReturnType<typeof expiryNotices>>([])
const active = ref<CardGroup>('active')
const located = ref<number>()

const tabs = computed(() => cardTabs(cards.value ?? []))
const shown = computed(() => (cards.value ?? []).filter((c) => cardGroup(c) === active.value))
const warning = computed(() => cardWarning(cards.value ?? [], notices.value))

async function locate() {
  const card = cards.value?.find((c) => c.id === warning.value?.cardIds[0])
  if (!card) return
  active.value = cardGroup(card)
  located.value = card.id
  await nextTick()
  document.getElementById(`card-${card.id}`)?.scrollIntoView({ behavior: 'smooth', block: 'center' })
}

async function load() {
  error.value = ''
  try {
    cards.value = await listCards($buyerApi)
    active.value = firstCardGroup(cards.value)
  }
  catch (e) {
    error.value = (e as Error).message
  }
  notices.value = expiryNotices(await notifications($buyerApi).catch(() => null))
}

onMounted(load)
</script>

<template>
  <AccountPanel>
    <div class="flex items-center justify-between gap-3 md:hidden">
      <h1 class="text-2xl font-semibold text-highlighted">
        我的卡
      </h1>
      <UButton to="/account/claim" size="sm" variant="outline" color="neutral" icon="i-lucide-link" label="认领渠道订单" />
    </div>

    <UAlert
      v-if="warning"
      icon="i-lucide-triangle-alert"
      color="neutral"
      variant="subtle"
      class="bg-(--lr-accent-light-9) text-(--lr-accent-text)"
      :title="warning.title"
      :actions="[{ label: '查看', variant: 'link', onClick: locate }]"
    />

    <div v-if="cards === null && !error" class="grid gap-4 sm:grid-cols-2">
      <USkeleton v-for="i in 4" :key="i" class="h-44" />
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
      <div class="grid gap-4 sm:grid-cols-2">
        <SimCard v-for="c in shown" :key="c.id" :card="c" :highlight="c.id === located" />
      </div>
      <p v-if="!shown.length" class="py-10 text-center text-sm text-muted">
        这里还没有卡
      </p>
    </template>
  </AccountPanel>
</template>
