<script setup lang="ts">
import {
  destinationNetworks,
  destinationPlans,
  destinationSubtitle,
  destinationTitle,
  formatCoveredRegions,
} from '~/services/destinations'
import { destinationCover } from '~/utils/destination-cover'
import { DESTINATION_FAQ, DEVICE_CHECK } from '~/utils/destination-faq'
import {
  SORT_FIELDS,
  SORT_OPTIONS,
  hasFacets,
  limitRegionPlans,
  mergeQuery,
  parsePlanQuery,
  planFacets,
  selectionChips,
  sortState,
  toggleOption,
  toggleSort,
  viewPlans,
  viewRegionPlans,
  withoutChip,
  EMPTY_SELECTION,
  type PlanSelection,
} from '~/utils/plan-filter'
import { absoluteUrl, destinationJsonLd, destinationPath } from '~/utils/seo'
import { SITE } from '~/utils/site'

// 目的地页：服务端渲染 + swr，套餐卡片与价格在页面源码里（关 JS 可见）；筛选与排序只存在 URL query 里，
// 首屏、刷新、返回与分享读同一份条件（解析与写回见 utils/plan-filter.ts）
definePageMeta({ hideTabs: true })

const { $buyerApi } = useNuxtApp()
const route = useRoute()
const router = useRouter()
const code = computed(() => String(route.params.code))

const { data, error } = await useAsyncData(() => `plans:${code.value.toUpperCase()}`, withPageError(() => destinationPlans($buyerApi, code.value)))
if (error.value) throw error.value
if (!data.value) throw createError({ statusCode: 404, statusMessage: '这个目的地暂时没有在售套餐', fatal: true })

const destination = computed(() => data.value!.destination)
const plans = computed(() => data.value!.plans)
const regionPlans = computed(() => data.value!.regionPlans ?? [])
const networks = computed(() => destinationNetworks(plans.value))

const selection = computed(() => parsePlanQuery(route.query))
const facets = computed(() => planFacets([...plans.value, ...regionPlans.value.flatMap((g) => g.plans)]))
const chips = computed(() => selectionChips(selection.value))
const shown = computed(() => viewPlans(plans.value, selection.value))
const regionShown = computed(() => viewRegionPlans(regionPlans.value, selection.value))
const regionTotal = computed(() => regionShown.value.reduce((n, g) => n + g.plans.length, 0))
const total = computed(() => shown.value.length + regionTotal.value)

const REGION_FOLD = 3
const regionOpen = ref(false)
const regionView = computed(() => (regionOpen.value ? { groups: regionShown.value, hidden: 0 } : limitRegionPlans(regionShown.value, REGION_FOLD)))

function apply(next: PlanSelection) {
  router.replace({ query: mergeQuery(route.query, next) as Record<string, string> })
}
const clear = () => apply({ ...EMPTY_SELECTION, sort: selection.value.sort })
const sort = computed({
  get: () => selection.value.sort,
  set: (v) => apply({ ...selection.value, sort: v }),
})
const sortItems = SORT_OPTIONS.map((o) => ({ label: o.label, value: o.key }))
const sortNow = computed(() => sortState(selection.value.sort))

const filterOpen = ref(false)

const title = computed(() => destinationTitle(destination.value))
const cover = computed(() => destinationCover(destination.value))
const site = useSiteConfig()
usePageSeo({
  title,
  path: () => destinationPath(destination.value.code),
  image: () => absoluteUrl(site.url, cover.value || SITE.shareImage),
  jsonLd: () => destinationJsonLd({
    name: title.value,
    description: destinationSubtitle(destination.value, networks.value),
    url: absoluteUrl(site.url, destinationPath(destination.value.code)),
    image: absoluteUrl(site.url, cover.value || SITE.shareImage),
    plans: plans.value,
  }),
})
</script>

<template>
  <div>
    <BackBar :title="destination.nameZh" fallback="/esim" />
    <UContainer class="py-4 md:py-8">
      <nav class="mb-3 text-sm text-muted max-md:hidden" aria-label="位置">
        <NuxtLink to="/">首页</NuxtLink> / <NuxtLink to="/esim">全部目的地</NuxtLink> / {{ destination.nameZh }}
      </nav>
      <div class="flex items-center gap-3.5">
        <img :src="cover" :alt="destination.nameZh" class="aspect-[4/3] w-24 shrink-0 object-cover md:w-28">
        <div class="min-w-0 flex-1">
          <h1 class="text-xl font-semibold text-highlighted md:text-2xl">
            {{ title }}
          </h1>
          <p class="text-sm text-toned">
            {{ destinationSubtitle(destination, networks) }}
          </p>
        </div>
      </div>

      <div class="mt-6 grid gap-x-8 gap-y-4" :class="hasFacets(facets) ? 'lg:grid-cols-[13rem_minmax(0,1fr)]' : ''">
        <aside v-if="hasFacets(facets)" class="max-lg:hidden lg:sticky lg:top-20 lg:self-start" aria-label="筛选">
          <PlanFilterPanel :facets="facets" :selection="selection" @toggle="(g, k) => apply(toggleOption(selection, g, k))" />
        </aside>

        <div class="min-w-0 space-y-4">
          <div class="flex flex-wrap items-center gap-x-4 gap-y-2 border-b border-muted pb-3">
            <p class="mr-auto text-sm text-toned" aria-live="polite" aria-atomic="true">
              共 {{ total }} 款
            </p>
            <UButton
              v-if="hasFacets(facets)"
              class="lg:hidden"
              size="sm"
              variant="outline"
              color="neutral"
              icon="i-lucide-sliders-horizontal"
              :label="chips.length ? `筛选 ${chips.length}` : '筛选'"
              @click="filterOpen = true"
            />
            <div v-if="total > 1" class="flex items-center gap-1 max-md:hidden" role="group" aria-label="排序">
              <UButton
                size="sm"
                :variant="sortNow.field ? 'ghost' : 'soft'"
                :color="sortNow.field ? 'neutral' : 'primary'"
                :aria-pressed="!sortNow.field"
                label="综合"
                @click="sort = 'default'"
              />
              <UButton
                v-for="f in SORT_FIELDS"
                :key="f.field"
                size="sm"
                :variant="sortNow.field === f.field ? 'soft' : 'ghost'"
                :color="sortNow.field === f.field ? 'primary' : 'neutral'"
                :aria-pressed="sortNow.field === f.field"
                :trailing-icon="sortNow.field === f.field ? (sortNow.desc ? 'i-lucide-arrow-down' : 'i-lucide-arrow-up') : 'i-lucide-arrow-up-down'"
                :label="f.label"
                @click="sort = toggleSort(selection.sort, f.field)"
              />
            </div>
            <USelect v-if="total > 1" v-model="sort" class="w-40 md:hidden" size="sm" :items="sortItems" aria-label="排序" />
          </div>

          <div v-if="chips.length" class="flex flex-wrap items-center gap-2">
            <span class="text-sm text-muted">已选条件</span>
            <button
              v-for="c in chips"
              :key="`${c.group}:${c.key}`"
              type="button"
              class="lr-press inline-flex items-center gap-1 bg-muted px-2 py-1 text-sm text-highlighted hover:bg-elevated"
              :aria-label="`去掉${c.label}`"
              @click="apply(withoutChip(selection, c))"
            >
              {{ c.label }}<UIcon name="i-lucide-x" class="size-3.5 text-muted" />
            </button>
            <UButton size="xs" variant="link" color="neutral" label="清除全部" @click="clear" />
          </div>

          <div v-if="shown.length" class="grid grid-cols-2 gap-3 md:grid-cols-3 xl:grid-cols-4">
            <PlanCard v-for="p in shown" :key="p.skuId" :plan="p" :destination="destination" :to="`/esim/${code.toLowerCase()}/${p.skuId}`" />
          </div>
          <div v-else-if="!regionShown.length" class="py-10 text-center">
            <p class="text-muted">
              没有符合条件的套餐
            </p>
            <UButton class="mt-3" variant="outline" label="清除条件" @click="clear" />
          </div>

          <section v-if="regionShown.length" class="space-y-4 pt-2" aria-labelledby="region-plans">
            <div>
              <h2 id="region-plans" class="text-lg font-semibold text-highlighted">
                多国通用套餐
              </h2>
              <p class="text-sm text-muted">
                也能在{{ destination.nameZh }}使用
              </p>
            </div>
            <div v-for="g in regionView.groups" :key="g.code" class="space-y-3">
              <div class="flex items-center gap-3">
                <img :src="destinationCover(g)" alt="" class="aspect-[4/3] w-14 shrink-0 object-cover">
                <div class="min-w-0">
                  <h3 class="font-semibold text-highlighted">
                    {{ g.nameZh }}
                  </h3>
                  <p class="text-sm text-toned">
                    {{ formatCoveredRegions(g, 4) }}
                  </p>
                </div>
              </div>
              <div class="grid grid-cols-2 gap-3 md:grid-cols-3 xl:grid-cols-4">
                <PlanCard v-for="p in g.plans" :key="p.skuId" :plan="p" :destination="g" :to="`/esim/${g.code.toLowerCase()}/${p.skuId}`" />
              </div>
            </div>
            <UButton
              v-if="regionView.hidden"
              variant="outline"
              color="neutral"
              :label="`查看全部 ${regionTotal} 款`"
              @click="regionOpen = true"
            />
          </section>
        </div>
      </div>

      <div class="mt-10 grid gap-6 border-t border-muted pt-6 md:grid-cols-2">
        <section class="space-y-3">
          <NuxtLink :to="DEVICE_CHECK.to" class="flex items-center gap-1.5 text-sm text-primary">
            <UIcon name="i-lucide-smartphone" class="size-4" />{{ DEVICE_CHECK.label }}
          </NuxtLink>
          <p class="text-sm text-muted">
            价格以下单页为准。实体卡需要寄送，请预留配送时间。
          </p>
        </section>
        <section>
          <h2 class="mb-1 font-semibold text-highlighted">
            常见问题
          </h2>
          <NuxtLink v-for="f in DESTINATION_FAQ" :key="f.question" :to="f.to" class="lr-press flex items-center justify-between py-2.5 text-sm">
            {{ f.question }}<UIcon name="i-lucide-chevron-right" class="size-4 text-dimmed" />
          </NuxtLink>
        </section>
      </div>
    </UContainer>

    <UDrawer v-model:open="filterOpen" title="筛选套餐" description="按形态、天数、流量和特性挑选">
      <template #body>
        <PlanFilterPanel :facets="facets" :selection="selection" @toggle="(g, k) => apply(toggleOption(selection, g, k))" />
      </template>
      <template #footer>
        <div class="flex w-full gap-3">
          <UButton block variant="outline" color="neutral" label="重置" :disabled="!chips.length" @click="clear" />
          <UButton block :label="`查看 ${total} 款`" @click="filterOpen = false" />
        </div>
      </template>
    </UDrawer>
  </div>
</template>
