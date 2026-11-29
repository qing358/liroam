<script setup lang="ts">
import { destinationFrom, destinationLine, hotDestinations, listDestinations, multiDestinations } from '~/services/destinations'
import { HOME_BANNER } from '~/utils/destination-cover'

// 首页：服务端渲染 + swr（nuxt.config routeRules），数据只来自 K3 目的地列表
// 档 A：hero 叠 banner-1 背景；目的地瓦片叠封面；不做说明书式营销块
usePageSeo({ title: '出境旅行通信卡', path: '/' })

const { $buyerApi } = useNuxtApp()
const { data: destinations } = await useAsyncData('destinations', () => listDestinations($buyerApi), { default: () => [] })

const hot = computed(() => hotDestinations(destinations.value))
const multi = computed(() => multiDestinations(destinations.value).slice(0, 3))

const keyword = ref('')
const searching = ref(false)
function search() {
  const q = keyword.value.trim()
  searching.value = true
  navigateTo({ path: '/esim', query: q ? { q } : {} })
}
</script>

<template>
  <div>
    <section class="relative overflow-hidden bg-(--lr-ink) py-10 text-(--lr-mist) md:py-20">
      <img
        :src="HOME_BANNER"
        alt=""
        class="pointer-events-none absolute inset-0 size-full object-cover object-right opacity-55 md:opacity-70"
        decoding="async"
      >
      <UContainer class="relative z-10 max-w-3xl">
        <h1 class="text-[28px] font-semibold tracking-tight text-inverted md:text-4xl">
          轻游
        </h1>
        <p class="mb-6 mt-2 text-lg text-inverted/80 md:text-xl">
          出境上网，出发前备好
        </p>
        <form class="lr-search" role="search" @submit.prevent="search">
          <UInput
            v-model="keyword"
            size="xl"
            icon="i-lucide-search"
            placeholder="搜索国家或地区"
            class="lr-search-input"
            :ui="{ root: 'rounded-none', base: 'rounded-none ring-0' }"
            aria-label="搜索目的地"
          />
          <UButton
            type="submit"
            size="xl"
            label="搜索"
            class="lr-search-btn max-md:hidden"
            :ui="{ base: 'rounded-none' }"
            :loading="searching"
          />
        </form>
        <p v-if="hot.length" class="mt-4 flex flex-wrap items-center gap-2 text-sm text-inverted/80">
          <span class="opacity-70">热门</span>
          <NuxtLink
            v-for="d in hot.slice(0, 5)"
            :key="d.code"
            :to="`/esim/${d.code.toLowerCase()}`"
            class="lr-press border border-inverted/20 px-2.5 py-1 text-inverted hover:border-inverted/50 hover:bg-inverted/10"
          >
            {{ d.nameZh }}
          </NuxtLink>
        </p>
      </UContainer>
    </section>

    <UContainer class="space-y-12 py-10">
      <section v-if="hot.length">
        <div class="mb-4 flex items-baseline justify-between gap-3">
          <h2 class="text-lg font-semibold text-highlighted">
            热门目的地
          </h2>
          <NuxtLink to="/esim" class="text-sm text-primary hover:underline">全部目的地</NuxtLink>
        </div>
        <div class="grid grid-cols-2 gap-0 border border-muted md:grid-cols-4">
          <DestinationTile
            v-for="d in hot.slice(0, 8)"
            :key="d.code"
            :destination="d"
            :line="destinationFrom(d)"
            dense
          />
        </div>
      </section>

      <section v-if="multi.length">
        <div class="mb-4 flex items-baseline justify-between gap-3">
          <h2 class="text-lg font-semibold text-highlighted">
            多国与全球
          </h2>
          <NuxtLink to="/account/claim" class="text-sm text-muted hover:text-primary">认领渠道订单</NuxtLink>
        </div>
        <div class="grid gap-0 border border-muted md:grid-cols-3">
          <DestinationTile
            v-for="d in multi"
            :key="d.code"
            :destination="d"
            :line="destinationLine(d)"
            chevron
            dense
          />
        </div>
      </section>

      <p class="text-sm text-muted">
        <NuxtLink to="/help/devices" class="text-primary hover:underline">我的手机支持 eSIM 吗</NuxtLink>
      </p>
    </UContainer>
  </div>
</template>
