<script setup lang="ts">
import { destinationFrom, hotDestinations, listDestinations } from '~/services/destinations'
import { suggestDestinations } from '~/utils/destination-suggest'
import { FLOOR_BANNER, HOME_BANNER } from '~/utils/destination-cover'
import { MULTI_TAB, defaultHomeTab, floorDestinations, homeTabs, multiScope } from '~/utils/home-floors'

// 首页：服务端渲染 + swr（nuxt.config routeRules），数据只来自 K3 目的地列表
// 结构：hero（搜索与联想）、大洲页签与楼层（页签就地切换）、多国与全球、信任条
usePageSeo({ title: '出境旅行通信卡', path: '/' })

const { $buyerApi } = useNuxtApp()
const { data: destinations } = await useAsyncData('destinations', () => listDestinations($buyerApi), { default: () => [] })

const hot = computed(() => hotDestinations(destinations.value))
const tabs = computed(() => homeTabs(destinations.value))
const tabItems = computed(() => tabs.value.map((t) => ({ label: t.label, value: t.key })))
const tab = ref(defaultHomeTab(destinations.value))
const current = computed(() => tabs.value.find((t) => t.key === tab.value) ?? tabs.value[0])
const floor = computed(() => floorDestinations(destinations.value, current.value?.key ?? tab.value))
const isMulti = computed(() => current.value?.key === MULTI_TAB)
const multi = computed(() => floorDestinations(destinations.value, MULTI_TAB).slice(0, 3))

const keyword = ref('')
const suggestions = computed(() => suggestDestinations(destinations.value, keyword.value)
  .map((d) => ({ label: d.nameZh, description: destinationFrom(d), value: d.code })))
const searching = ref(false)

function search() {
  const q = keyword.value.trim()
  searching.value = true
  navigateTo({ path: '/esim', query: q ? { q } : {} })
}

function pick(code?: string) {
  if (code) navigateTo(`/esim/${code.toLowerCase()}`)
}

const NuxtLink = resolveComponent('NuxtLink')
const trust = [
  { icon: 'i-lucide-zap', text: '付款后在线发码，几分钟内可安装' },
  { icon: 'i-lucide-shield-check', text: '退款审核通过后原路退回' },
  { icon: 'i-lucide-headset', text: '安装与用量问题，随时联系客服', to: '/help' },
]
</script>

<template>
  <div>
    <section class="relative overflow-hidden bg-(--lr-ink) text-(--lr-mist)">
      <img
        :src="HOME_BANNER"
        alt=""
        class="pointer-events-none absolute inset-0 size-full object-cover object-right opacity-50 md:opacity-100"
        decoding="async"
      >
      <UContainer class="relative z-10 flex min-h-64 flex-col justify-center py-10 md:min-h-80">
        <div class="max-w-xl">
          <h1 class="text-3xl font-semibold tracking-tight text-inverted md:text-4xl">
            出境上网，出发前备好
          </h1>
          <form class="lr-search mt-6" role="search" @submit.prevent="search">
            <UInputMenu
              v-model:search-term="keyword"
              :items="suggestions"
              value-key="value"
              ignore-filter
              variant="none"
              size="xl"
              icon="i-lucide-search"
              placeholder="搜索国家或地区"
              class="lr-search-input"
              :ui="{ trailing: 'hidden' }"
              aria-label="搜索目的地"
              @update:model-value="pick"
            >
              <template #empty>
                没有直接匹配，回车搜索更多
              </template>
            </UInputMenu>
            <UButton
              type="submit"
              size="xl"
              label="搜索"
              class="lr-search-btn max-md:hidden"
              :loading="searching"
            />
          </form>
          <p class="mt-4 flex flex-wrap items-center gap-x-2 gap-y-2 text-sm text-inverted/80">
            <template v-if="hot.length">
              <span class="opacity-70">热门</span>
              <NuxtLink
                v-for="d in hot.slice(0, 5)"
                :key="d.code"
                :to="`/esim/${d.code.toLowerCase()}`"
                class="lr-press border border-inverted/20 px-2.5 py-1 text-inverted hover:border-inverted/50 hover:bg-inverted/10"
              >
                {{ d.nameZh }}
              </NuxtLink>
            </template>
            <NuxtLink to="/help/devices" class="text-inverted/80 underline-offset-2 hover:text-inverted hover:underline md:ml-3">我的手机支持 eSIM 吗</NuxtLink>
          </p>
        </div>
      </UContainer>
    </section>

    <UContainer class="space-y-10 py-8 md:space-y-12 md:py-10">
      <section v-if="current">
        <div class="mb-3 flex items-baseline justify-between gap-3">
          <h2 class="text-lg font-semibold text-highlighted">
            {{ current.title }}
          </h2>
          <NuxtLink :to="current.to" class="text-sm text-primary hover:underline">全部目的地</NuxtLink>
        </div>
        <div class="mb-4 overflow-x-auto">
          <UTabs v-model="tab" :items="tabItems" :content="false" variant="link" size="sm" class="w-max min-w-full" />
        </div>
        <div class="grid gap-3" :class="isMulti ? '' : 'lg:grid-cols-[16rem_minmax(0,1fr)]'">
          <div v-if="!isMulti" class="relative hidden min-h-64 self-stretch overflow-hidden bg-(--lr-ink) lg:block">
            <img :src="FLOOR_BANNER" alt="" class="absolute inset-0 size-full object-cover" loading="lazy" decoding="async">
          </div>
          <div v-if="isMulti" class="grid gap-3 md:grid-cols-3">
            <DestinationTile
              v-for="d in floor"
              :key="d.code"
              :destination="d"
              :line="multiScope(d)"
              :price="destinationFrom(d)"
              chevron
            />
          </div>
          <div v-else class="grid grid-cols-2 gap-3 md:grid-cols-3 lg:grid-cols-4">
            <DestinationTile
              v-for="d in floor"
              :key="d.code"
              :destination="d"
                            :price="destinationFrom(d)"
              layout="cover"
            />
          </div>
        </div>
      </section>
      <p v-else class="py-12 text-center text-muted">
        暂时没有在售的目的地
      </p>

      <section v-if="multi.length && !isMulti">
        <div class="mb-3 flex items-baseline justify-between gap-3">
          <h2 class="text-lg font-semibold text-highlighted">
            多国与全球
          </h2>
          <NuxtLink to="/account/claim" class="text-sm text-muted hover:text-primary">认领渠道订单</NuxtLink>
        </div>
        <div class="grid gap-3 md:grid-cols-3">
          <DestinationTile
            v-for="d in multi"
            :key="d.code"
            :destination="d"
            :line="multiScope(d)"
            :price="destinationFrom(d)"
            chevron
          />
        </div>
      </section>

      <ul class="grid divide-y divide-(--ui-border-muted) border border-muted bg-default md:grid-cols-3 md:divide-x md:divide-y-0" aria-label="服务保障">
        <li v-for="t in trust" :key="t.text">
          <component :is="t.to ? NuxtLink : 'div'" v-bind="t.to ? { to: t.to } : {}" class="flex items-center gap-3 px-4 py-4" :class="t.to ? 'lr-press hover:bg-elevated' : ''">
            <UIcon :name="t.icon" class="size-5 shrink-0 text-primary" />
            <span class="min-w-0 flex-1 text-sm text-default">{{ t.text }}</span>
            <UIcon v-if="t.to" name="i-lucide-chevron-right" class="size-4 shrink-0 text-dimmed" />
          </component>
        </li>
      </ul>
    </UContainer>
  </div>
</template>
