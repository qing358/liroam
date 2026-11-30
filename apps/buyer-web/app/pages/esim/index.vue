<script setup lang="ts">
import { continentGroups, coverHint, destinationFrom, listDestinations, type DestinationKind } from '~/services/destinations'
import { multiScope } from '~/utils/home-floors'

// 全部目的地与搜索：服务端渲染；关键词、分段与洲都在查询串里，刷新与分享保持同一视图
usePageSeo({ title: '选择目的地', path: '/esim' })

const { $buyerApi } = useNuxtApp()
const route = useRoute()
const router = useRouter()

const q = computed(() => String(route.query.q ?? '').trim())
const tab = computed<DestinationKind>(() => (['REGION_GROUP', 'GLOBAL'].includes(String(route.query.tab)) ? route.query.tab as DestinationKind : 'COUNTRY'))
const continent = computed(() => String(route.query.continent ?? ''))

// 全量列表与首页同一键（联想与浏览共用）；关键词结果走服务端搜索
const { data: all } = await useAsyncData('destinations', () => listDestinations($buyerApi), { default: () => [] })
const { data: found, status } = await useAsyncData(
  () => `destinations:search:${q.value}`,
  () => (q.value ? listDestinations($buyerApi, q.value) : Promise.resolve([])),
  { default: () => [], watch: [q] },
)
const list = computed(() => (q.value ? found.value : all.value))

const hint = computed(() => coverHint(list.value))
const ofTab = computed(() => list.value.filter((d) => d.kind === tab.value))
const groups = computed(() => continentGroups(ofTab.value))
const shown = computed(() => (continent.value ? groups.value.filter((g) => g.label === continent.value) : groups.value))

const tabs = [
  { kind: 'COUNTRY', label: '单个国家和地区' },
  { kind: 'REGION_GROUP', label: '多国' },
  { kind: 'GLOBAL', label: '全球' },
] as const

const search = (next: string) => router.push({ query: next ? { q: next } : {} })
const pick = (query: Record<string, string>) => ({ query: { ...route.query, ...query } })
</script>

<template>
  <div>
    <BackBar title="选择目的地" fallback="/" />
    <UContainer class="space-y-5 py-4 md:py-8">
      <h1 class="text-2xl font-semibold text-highlighted max-md:hidden">
        选择目的地
      </h1>

      <DestinationSearch :destinations="all" :initial="q" :loading="status === 'pending'" @search="search" />

      <template v-if="q">
        <div v-if="list.length" class="grid gap-3 md:grid-cols-2">
          <DestinationTile
            v-for="d in list"
            :key="d.code"
            :destination="d"
            :line="d.kind === 'COUNTRY' ? (d.nameEn ?? '') : (hint ?? '')"
            :price="destinationFrom(d)"
          />
        </div>
        <div v-else-if="status !== 'pending'" class="py-12 text-center">
          <p class="font-medium text-highlighted">
            没有找到「{{ q }}」
          </p>
          <UButton class="mt-4" variant="outline" :to="{ path: '/esim', query: { tab: 'GLOBAL' } }" label="查看全球通用" />
        </div>
      </template>

      <template v-else>
        <nav class="inline-flex max-w-full gap-0.5 overflow-x-auto bg-muted p-1" aria-label="目的地类型">
          <NuxtLink
            v-for="t in tabs"
            :key="t.kind"
            :to="{ query: t.kind === 'COUNTRY' ? {} : { tab: t.kind } }"
            replace
            class="lr-press whitespace-nowrap px-3.5 py-1.5 text-sm"
            :class="tab === t.kind ? 'bg-default font-semibold text-highlighted' : 'text-toned'"
          >
            {{ t.label }}
          </NuxtLink>
        </nav>

        <div v-if="groups.length > 1" class="flex gap-2 overflow-x-auto pb-0.5">
          <UButton
            size="sm"
            :variant="continent ? 'outline' : 'soft'"
            :color="continent ? 'neutral' : 'primary'"
            :to="pick({ continent: '' })"
            replace
            label="全部"
          />
          <UButton
            v-for="g in groups"
            :key="g.label"
            size="sm"
            :variant="continent === g.label ? 'soft' : 'outline'"
            :color="continent === g.label ? 'primary' : 'neutral'"
            :to="pick({ continent: g.label })"
            replace
            :label="g.label"
          />
        </div>

        <section v-for="g in shown" :key="g.label">
          <h2 v-if="groups.length > 1" class="mb-3 mt-2 font-semibold text-highlighted">
            {{ g.label }}
          </h2>
          <div class="grid gap-3" :class="tab === 'COUNTRY' ? 'grid-cols-2 md:grid-cols-3 lg:grid-cols-4' : 'md:grid-cols-3'">
            <DestinationTile
              v-for="d in g.items"
              :key="d.code"
              :destination="d"
              :layout="tab === 'COUNTRY' ? 'cover' : 'row'"
              :line="multiScope(d)"
              :price="destinationFrom(d)"
              :chevron="tab !== 'COUNTRY'"
            />
          </div>
        </section>

        <p v-if="!ofTab.length && status !== 'pending'" class="py-12 text-center text-muted">
          暂时没有在售的目的地
        </p>
      </template>
    </UContainer>
  </div>
</template>
