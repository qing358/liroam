<script setup lang="ts">
import { accountCounts } from '~/utils/account-nav'
import { maskEmail, maskMobile } from '~/utils/account'

// 我的（稿 18）：只给手机用的菜单列表页，计数与各子页入口；PC 上 /account 由 default 布局直接送到我的卡，消息在 /account/messages
definePageMeta({ middleware: 'auth' })
useHead({ title: '我的' })

const { member, load, signOut } = useMember()
const { cards, unpaid, inbox, agent, refresh } = useAccountOverview()

const counts = computed(() => accountCounts({ cards: cards.value, unpaid: unpaid.value, unread: inbox.value?.unread }))

async function quit() {
  await signOut()
  await navigateTo('/', { replace: true })
}

onMounted(async () => {
  if (!member.value) await load()
  await refresh()
})
</script>

<template>
  <UContainer class="py-6 space-y-4">
    <UCard>
      <div class="flex items-center gap-3">
        <UAvatar :src="member?.face" icon="i-lucide-user-round" size="lg" />
        <div class="min-w-0 flex-1">
          <p class="truncate font-medium text-highlighted">
            {{ maskMobile(member?.mobile) || maskEmail(member?.email) || member?.nickName || member?.username }}
          </p>
          <p class="text-xs text-muted">
            手机号 {{ maskMobile(member?.mobile) || '未绑定' }}，邮箱 {{ maskEmail(member?.email) || '未绑定' }}
          </p>
        </div>
      </div>
      <div class="mt-4 grid grid-cols-3 text-center">
        <NuxtLink v-for="c in counts" :key="c.label" :to="c.to" class="py-1 hover:bg-elevated">
          <b class="block text-lg tabular-nums text-highlighted">{{ c.value ?? '-' }}</b>
          <span class="text-xs text-muted">{{ c.label }}</span>
        </NuxtLink>
      </div>
    </UCard>
    <UCard>
      <AccountMenu :agent="agent" :unread="inbox?.unread ?? 0" />
    </UCard>
    <UButton block variant="outline" color="neutral" label="退出登录" @click="quit" />
  </UContainer>
</template>
