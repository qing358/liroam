<script setup lang="ts">
import { accountCounts, accountNav, accountNavActive } from '~/utils/account-nav'
import { maskEmail, maskMobile } from '~/utils/account'

// 用户中心外壳：PC 左菜单 + 右内容，手机原样透传（页面自带返回栏与标签栏）。
// 由 layouts/default.vue 在 route.meta.account 为真时包裹；页面用 definePageMeta({ middleware: 'auth', account: true, accountTitle: '消息' })。
// accountTitle 可省，省略则右侧不画标题（详情页自带标题）。
const route = useRoute()
const { member, load, signOut } = useMember()
const { cards, unpaid, inbox, agent, refresh } = useAccountOverview()

const items = computed(() => accountNav({ agent: agent.value, unread: inbox.value?.unread ?? 0 }))
const counts = computed(() => accountCounts({ cards: cards.value, unpaid: unpaid.value, unread: inbox.value?.unread }))
const active = computed(() => accountNavActive(route.path))
const title = computed(() => (typeof route.meta.accountTitle === 'string' ? route.meta.accountTitle : ''))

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
  <div class="md:mx-auto md:grid md:max-w-6xl md:grid-cols-[15rem_minmax(0,1fr)] md:items-start md:gap-8 md:px-6 md:py-10 lg:px-8">
    <aside class="space-y-4 max-md:hidden md:sticky md:top-24" aria-label="用户中心">
      <div class="border border-default bg-default p-4">
        <div class="flex items-center gap-3">
          <UAvatar :src="member?.face" icon="i-lucide-user-round" size="lg" />
          <div class="min-w-0 flex-1">
            <p class="truncate font-medium text-highlighted">
              {{ maskMobile(member?.mobile) || maskEmail(member?.email) || member?.nickName || member?.username }}
            </p>
            <p class="text-sm text-muted">
              轻游会员
            </p>
          </div>
        </div>
        <div class="mt-4 grid grid-cols-3 text-center">
          <NuxtLink v-for="c in counts" :key="c.label" :to="c.to" class="py-1 transition-colors duration-100 hover:bg-elevated">
            <b class="block text-lg tabular-nums text-highlighted">{{ c.value ?? '-' }}</b>
            <span class="text-xs text-muted">{{ c.label }}</span>
          </NuxtLink>
        </div>
      </div>

      <nav class="border border-default bg-default py-1">
        <NuxtLink
          v-for="item in items"
          :key="item.key"
          :to="item.to"
          :aria-current="active === item.key ? 'page' : undefined"
          class="flex items-center gap-3 border-l-2 px-4 py-2.5 text-sm transition-colors duration-100"
          :class="active === item.key ? 'border-primary bg-elevated font-medium text-primary' : 'border-transparent text-default hover:bg-elevated hover:text-primary'"
        >
          <UIcon :name="item.icon" class="size-5" :class="active === item.key ? 'text-primary' : 'text-muted'" />
          <span class="flex-1">{{ item.label }}</span>
          <UBadge v-if="item.badge" :label="String(item.badge)" size="sm" />
        </NuxtLink>
      </nav>

      <UButton block variant="outline" color="neutral" label="退出登录" @click="quit" />
    </aside>

    <section class="min-w-0">
      <h1 v-if="title" class="mb-4 text-xl font-semibold text-highlighted max-md:hidden">
        {{ title }}
      </h1>
      <slot />
    </section>
  </div>
</template>
