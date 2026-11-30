<script setup lang="ts">
import { markNotificationsRead, notifications } from '~/services/account'
import { markAllRead, type Inbox } from '~/utils/cards'

// 消息：入壳；未读带小圆点，全部已读后给反馈并刷新左菜单角标
definePageMeta({ middleware: 'auth', hideTabs: true, account: true, accountTitle: '消息' })
useHead({ title: '消息' })

const { $buyerApi } = useNuxtApp()
const toast = useToast()
const overview = useAccountOverview()
const inbox = ref<Inbox | null>(null)
const error = ref('')
const marking = ref(false)

async function readAll() {
  if (!inbox.value) return
  marking.value = true
  try {
    await markNotificationsRead($buyerApi)
    inbox.value = markAllRead(inbox.value)
    toast.add({ title: '已全部标为已读', color: 'primary' })
    await overview.refresh()
  }
  catch (e) {
    toast.add({ title: (e as Error).message, color: 'neutral' })
  }
  finally {
    marking.value = false
  }
}

onMounted(async () => {
  try {
    inbox.value = await notifications($buyerApi)
  }
  catch (e) {
    error.value = (e as Error).message
  }
})
</script>

<template>
  <div>
    <BackBar title="消息" fallback="/account" />
    <AccountPanel class="md:max-w-2xl">
      <UEmpty v-if="error" icon="i-lucide-globe" title="网络不太稳定" :description="error" />
      <template v-else>
        <div v-if="inbox?.unread" class="flex items-center justify-between gap-3">
          <p class="text-sm text-muted">
            {{ inbox.unread }} 条未读
          </p>
          <UButton size="sm" variant="outline" color="neutral" icon="i-lucide-check-check" label="全部已读" :loading="marking" @click="readAll" />
        </div>
        <UCard>
          <NoticeList :inbox="inbox" />
        </UCard>
      </template>
    </AccountPanel>
  </div>
</template>
