<script setup lang="ts">
import { agentSummary, notifications } from '~/services/account'
import { listCards } from '~/services/cards'
import { listOrders } from '~/services/orders'
import type { Inbox } from '~/utils/cards'

// 我的（稿 18）：PC 左侧导航 + 右侧消息；手机为计数 + 列表进入各子页
definePageMeta({ middleware: 'auth' })
useHead({ title: '我的' })

const { $buyerApi } = useNuxtApp()
const { member, load, signOut } = useMember()
const inbox = ref<Inbox | null>(null)
const cardCount = ref<number>()
const unpaidCount = ref<number>()
const agent = ref(false)

const counts = computed(() => [
  { label: '我的卡', value: cardCount.value, to: '/cards' },
  { label: '待付款', value: unpaidCount.value, to: '/orders?tab=1' },
  { label: '未读消息', value: inbox.value?.unread, to: '/account/messages' },
])

async function quit() {
  await signOut()
  await navigateTo('/', { replace: true })
}

onMounted(async () => {
  if (!member.value) await load()
  const [cards, unpaid, box, summary] = await Promise.allSettled([
    listCards($buyerApi),
    listOrders($buyerApi, { tag: 'WAIT_PAY' }),
    notifications($buyerApi),
    agentSummary($buyerApi),
  ])
  if (cards.status === 'fulfilled') cardCount.value = cards.value.length
  if (unpaid.status === 'fulfilled') unpaidCount.value = unpaid.value.total
  inbox.value = box.status === 'fulfilled' ? box.value : { unread: 0, items: [] }
  agent.value = summary.status === 'fulfilled' && summary.value.agent
})
</script>

<template>
  <UContainer class="py-6 md:py-10">
    <div class="grid items-start gap-4 md:grid-cols-[18rem_1fr]">
      <div class="space-y-4">
        <UCard>
          <div class="flex items-center gap-3">
            <UAvatar :src="member?.face" icon="i-lucide-user-round" size="lg" />
            <div class="min-w-0 flex-1">
              <p class="font-medium text-highlighted">
                {{ member?.mobile || member?.nickName || member?.username }}
              </p>
              <p class="text-sm text-muted">
                轻游会员
              </p>
            </div>
          </div>
          <div class="mt-4 grid grid-cols-3 text-center">
            <NuxtLink v-for="c in counts" :key="c.label" :to="c.to" class="rounded-md py-1 hover:bg-elevated">
              <b class="block text-lg tabular-nums text-highlighted">{{ c.value ?? '—' }}</b>
              <span class="text-xs text-muted">{{ c.label }}</span>
            </NuxtLink>
          </div>
        </UCard>
        <UCard>
          <AccountMenu :agent="agent" :unread="inbox?.unread ?? 0" />
        </UCard>
        <UButton block variant="outline" color="neutral" label="退出登录" @click="quit" />
      </div>

      <UCard class="max-md:hidden">
        <template #header>
          <h2 class="font-semibold text-highlighted">
            消息
          </h2>
        </template>
        <NoticeList :inbox="inbox" />
      </UCard>
    </div>
  </UContainer>
</template>
