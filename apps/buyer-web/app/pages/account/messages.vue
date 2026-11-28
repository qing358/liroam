<script setup lang="ts">
import { markNotificationsRead, notifications } from '~/services/account'
import type { Inbox } from '~/utils/cards'

// 消息：进入即全部标为已读（列表仍按读之前的状态显示小圆点）
definePageMeta({ middleware: 'auth', hideTabs: true })
useHead({ title: '消息' })

const { $buyerApi } = useNuxtApp()
const inbox = ref<Inbox | null>(null)
const error = ref('')

onMounted(async () => {
  try {
    inbox.value = await notifications($buyerApi)
    if (inbox.value.unread) await markNotificationsRead($buyerApi).catch(() => undefined)
  }
  catch (e) {
    error.value = (e as Error).message
  }
})
</script>

<template>
  <div>
    <BackBar title="消息" fallback="/account" />
    <UContainer class="max-w-2xl py-6 md:py-10 space-y-4">
      <h1 class="text-2xl font-semibold text-highlighted max-md:hidden">
        消息
      </h1>
      <UEmpty v-if="error" icon="i-lucide-globe" title="网络不太稳定" :description="error" />
      <UCard v-else>
        <NoticeList :inbox="inbox" />
      </UCard>
    </UContainer>
  </div>
</template>
