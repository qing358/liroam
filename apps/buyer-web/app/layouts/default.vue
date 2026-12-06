<script setup lang="ts">
import type { NavigationMenuItem } from '@nuxt/ui'
import { ACCOUNT_DESKTOP_QUERY, accountHomeRedirect } from '~/utils/account-nav'
import { FOOTER_COLUMNS, FOOTER_INTRO } from '~/utils/footer'
import { SITE } from '~/utils/site'

// 导航按设计稿：PC 顶栏 + 深色页脚；手机底部四个标签。下单与详情页设 definePageMeta({ hideTabs: true })，自带 BackBar 与底部操作条。
// 用户中心页设 definePageMeta({ account: true })，在 PC 上包进 AccountShell（左菜单 + 右内容）；/account 在 PC 直接进我的卡
const { member, load, signedIn } = useMember()
const config = useRuntimeConfig()
const route = useRoute()
const icp = computed(() => config.public.icp || SITE.icp)

const desktopNav = computed<NavigationMenuItem[]>(() => [
  { label: '选目的地', to: '/', active: route.path === '/' || route.path.startsWith('/esim') },
  { label: '我的卡', to: '/cards', active: route.path.startsWith('/cards') },
  { label: '订单', to: '/orders', active: route.path.startsWith('/orders') },
  { label: '帮助中心', to: '/help', active: route.path.startsWith('/help') },
])

const tabs = [
  { label: '选卡', to: '/', icon: 'i-lucide-globe', match: (p: string) => p === '/' || p.startsWith('/esim') },
  { label: '我的卡', to: '/cards', icon: 'i-lucide-card-sim', match: (p: string) => p.startsWith('/cards') },
  { label: '帮助', to: '/help', icon: 'i-lucide-circle-help', match: (p: string) => p.startsWith('/help') },
  { label: '我的', to: '/account', icon: 'i-lucide-user-round', match: (p: string) => p.startsWith('/account') || p.startsWith('/orders') },
]

onMounted(() => {
  if (member.value === undefined && signedIn()) load()
})

watch(() => route.path, (path) => {
  const home = import.meta.client ? accountHomeRedirect(path, window.matchMedia(ACCOUNT_DESKTOP_QUERY).matches) : null
  if (home) navigateTo(home, { replace: true })
}, { immediate: true })
</script>

<template>
  <div class="min-h-dvh flex flex-col bg-default">
    <UHeader
      :toggle="false"
      class="max-md:hidden"
      :ui="{
        left: 'flex min-w-0 items-center gap-6 lg:gap-8',
        center: 'hidden',
        right: 'flex shrink-0 items-center justify-end gap-2',
      }"
    >
      <template #left>
        <NuxtLink to="/" class="inline-flex shrink-0 items-center" aria-label="轻游 Liroam 首页">
          <img src="/brand/liroam-horizontal-ink.svg" alt="轻游 Liroam" class="h-7 w-auto lg:h-8">
        </NuxtLink>
        <UNavigationMenu
          :items="desktopNav"
          variant="link"
          highlight
          :ui="{ list: 'gap-4 lg:gap-6' }"
        />
      </template>

      <template #right>
        <ClientOnly>
          <UButton v-if="member" to="/account" variant="ghost" color="neutral" icon="i-lucide-user-round" :label="member.nickName || '我的'" />
          <UButton v-else to="/login" label="登录 / 注册" />
          <template #fallback>
            <UButton to="/login" label="登录 / 注册" />
          </template>
        </ClientOnly>
      </template>
    </UHeader>

    <UMain class="flex-1 max-md:pb-16">
      <AccountShell v-if="route.meta.account">
        <slot />
      </AccountShell>
      <slot v-else />
    </UMain>

    <footer class="bg-inverted text-sm text-inverted max-md:hidden">
      <UContainer class="py-10">
        <div class="grid gap-8 lg:grid-cols-[1.4fr_repeat(4,1fr)]">
          <div>
            <img src="/brand/liroam-horizontal-reverse.svg" alt="轻游 Liroam" class="h-6 w-auto">
            <p class="mt-3 max-w-xs text-inverted/70">
              {{ FOOTER_INTRO }}
            </p>
          </div>
          <nav v-for="col in FOOTER_COLUMNS" :key="col.title" :aria-label="col.title">
            <h4 class="mb-3 font-medium text-inverted">
              {{ col.title }}
            </h4>
            <ul class="space-y-2">
              <li v-for="link in col.links" :key="link.to">
                <NuxtLink :to="link.to" class="text-inverted/70 transition-colors duration-100 hover:text-inverted">
                  {{ link.label }}
                </NuxtLink>
              </li>
            </ul>
          </nav>
        </div>
        <p class="mt-8 flex flex-wrap items-center gap-x-3 gap-y-1 border-t border-inverted/20 pt-4 text-inverted/70">
          <span>© {{ new Date().getFullYear() }} {{ SITE.company }} | 轻游 Liroam</span>
          <a
            v-if="icp"
            :href="SITE.icpUrl"
            target="_blank"
            rel="noopener noreferrer"
            class="text-inverted/70 transition-colors duration-100 hover:text-inverted"
          >{{ icp }}</a>
        </p>
      </UContainer>
    </footer>

    <nav v-if="!route.meta.hideTabs" class="md:hidden fixed inset-x-0 bottom-0 z-50 border-t border-default bg-default pb-[env(safe-area-inset-bottom)]">
      <ul class="grid grid-cols-4">
        <li v-for="t in tabs" :key="t.to">
          <NuxtLink :to="t.to" class="flex flex-col items-center gap-0.5 py-2 text-xs" :class="t.match(route.path) ? 'text-primary' : 'text-muted'">
            <UIcon :name="t.icon" class="size-6" />
            {{ t.label }}
          </NuxtLink>
        </li>
      </ul>
    </nav>
  </div>
</template>
