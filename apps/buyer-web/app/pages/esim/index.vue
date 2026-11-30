<script setup lang="ts">
import {
  continentFilterOptions,
  continentGroups,
  coverHint,
  destinationFrom,
  listDestinations,
  type DestinationKind,
} from '~/services/destinations'
import { multiScope } from '~/utils/home-floors'

// 全部目的地与搜索：服务端渲染；关键词、分段与洲都在查询串里，刷新与分享保持同一视图
usePageSeo({ title: '选择目的地', path: '/esim' })

const { $buyerApi } = useNuxtApp()
const route = useRoute()
const router = useRouter()

const q = computed(() => String(route.query.q ?? '').trim())
const tab = computed<DestinationKind>(() => (['REGION_GROUP', 'GLOBAL'].includes(String(route.query.tab)) ? route.query.tab as DestinationKind : 'COUNTRY'))
const continent = computed(() => (tab.value === 'COUNTRY' ? String(route.query.continent ?? '') : ''))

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
const continents = computed(() => continentFilterOptions(groups.value))
const shown = computed(() => (continent.value ? groups.value.filter((g) => g.label === continent.value) : groups.value))
const isEmpty = computed(() => (tab.value === 'COUNTRY' ? !shown.value.length : !ofTab.value.length) && status.value !== 'pending')

const tabs = [
  { kind: 'COUNTRY', label: '单个国家和地区' },
  { kind: 'REGION_GROUP', label: '多国' },
  { kind: 'GLOBAL', label: '全球' },
] as const

const search = (next: string) => router.push({ query: next ? { q: next } : {} })

function continentQuery(next: string) {
  const query: Record<string, string> = {}
  if (next) query.continent = next
  return { query }
}
</script>

<template>
  <div>
    <BackBar title="选择目的地" fallback="/" />
    <UContainer class="py-4 md:py-8">
      <h1 class="mb-3 text-2xl font-semibold text-highlighted max-md:hidden">
        选择目的地
      </h1>

      <DestinationSearch :destinations="all" :initial="q" :loading="status === 'pending'" @search="search" />

      <div v-if="q" class="mt-5">
        <div v-if="list.length" class="grid gap-3 md:grid-cols-2 lg:gap-4">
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
      </div>

      <template v-else>
        <div class="mt-3 space-y-3">
          <nav class="lr-seg" aria-label="目的地类型">
            <NuxtLink
              v-for="t in tabs"
              :key="t.kind"
              :to="{ query: t.kind === 'COUNTRY' ? {} : { tab: t.kind } }"
              replace
              class="lr-seg-item lr-press"
              :class="tab === t.kind ? 'is-active' : ''"
            >
              {{ t.label }}
            </NuxtLink>
          </nav>

          <nav v-if="tab === 'COUNTRY' && ofTab.length" class="lr-chips" aria-label="大洲筛选">
            <NuxtLink
              :to="continentQuery('')"
              replace
              class="lr-chip lr-press"
              :class="!continent ? 'is-active' : ''"
            >
              全部
            </NuxtLink>
            <NuxtLink
              v-for="c in continents"
              :key="c"
              :to="continentQuery(c)"
              replace
              class="lr-chip lr-press"
              :class="continent === c ? 'is-active' : ''"
            >
              {{ c }}
            </NuxtLink>
          </nav>
        </div>

        <div v-if="tab === 'COUNTRY' && shown.length" class="mt-5 space-y-6">
          <section v-for="g in shown" :key="g.label">
            <h2 class="mb-3 text-base font-semibold text-highlighted">
              {{ g.label }}
            </h2>
            <div class="grid grid-cols-2 gap-3 md:grid-cols-3 lg:grid-cols-4 lg:gap-4">
              <DestinationTile
                v-for="d in g.items"
                :key="d.code"
                :destination="d"
                layout="cover"
                :line="multiScope(d)"
                :price="destinationFrom(d)"
              />
            </div>
          </section>
        </div>

        <div v-else-if="tab !== 'COUNTRY' && ofTab.length" class="mt-5 grid grid-cols-1 gap-3 md:grid-cols-2 lg:grid-cols-3 lg:gap-4">
          <DestinationTile
            v-for="d in ofTab"
            :key="d.code"
            :destination="d"
            layout="row"
            :line="multiScope(d)"
            :price="destinationFrom(d)"
            chevron
          />
        </div>

        <p v-if="isEmpty" class="py-12 text-center text-muted">
          暂时没有在售的目的地
        </p>
      </template>
    </UContainer>
  </div>
</template>
