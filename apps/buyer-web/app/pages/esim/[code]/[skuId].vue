<script setup lang="ts">
import { destinationPlans, planDataText, planDetailBadges, usageRegion } from '~/services/destinations'
import { destinationCover } from '~/utils/destination-cover'
import { formatPrice } from '~/utils/money'
import {
  AFTERSALE_HELP,
  AFTERSALE_LINES,
  INSTALL_STEPS,
  planNotes,
  planScopeText,
  planSiblings,
  resolveCoveredRegionNames,
  resolveRegionCarriers,
  usageLines,
} from '~/utils/plan-detail'
import { absoluteUrl, planJsonLd, planPath } from '~/utils/seo'
import { SITE } from '~/utils/site'

// 套餐详情：服务端渲染；套餐字段取目的地页同一份 K3 数据，使用区域说明取商品详情同一接口的原文
definePageMeta({ hideTabs: true })

const { $buyerApi } = useNuxtApp()
const route = useRoute()
const code = String(route.params.code)
const skuId = String(route.params.skuId)

const { data, error } = await useAsyncData(`plan:${code.toUpperCase()}:${skuId}`, withPageError(async () => {
  const [{ destination, plans }, usage] = await Promise.all([
    destinationPlans($buyerApi, code),
    usageRegion($buyerApi, skuId).catch(() => null),
  ])
  const plan = plans.find((p) => p.skuId === skuId)
  return plan ? { destination, plan, plans, usage } : null
}))
if (error.value) throw error.value
if (!data.value) throw createError({ statusCode: 404, statusMessage: '这款套餐已下架或不存在', fatal: true })

const destination = computed(() => data.value!.destination)
const plan = computed(() => data.value!.plan)
const name = computed(() => `${destination.value.nameZh} ${plan.value.form === 'PHYSICAL' ? '实体卡' : 'eSIM'} ${plan.value.days} 天 ${planDataText(plan.value)}`)
const usage = computed(() => usageLines(data.value!.usage?.fullText || plan.value.usageRegionNote))
const coveredRegions = computed(() => resolveCoveredRegionNames(destination.value, data.value!.usage))
const regionCarriers = computed(() => resolveRegionCarriers(destination.value, data.value!.usage, plan.value))
const scope = computed(() => planScopeText(destination.value, plan.value.networks))
const options = computed(() => planSiblings(data.value!.plans, plan.value, code))
const notes = computed(() => planNotes(plan.value))

const num = ref(1)
const total = computed(() => formatPrice(plan.value.priceFen * num.value))
const buy = computed(() => ({ path: '/checkout', query: { skuId, num: String(num.value), code: destination.value.code } }))

const description = computed(() => `${name.value}，${formatPrice(plan.value.priceFen)}。${plan.value.usageRegionNote}`)
const cover = computed(() => destinationCover(destination.value))
const site = useSiteConfig()
const path = computed(() => planPath(destination.value.code, skuId))
const coverUrl = computed(() => absoluteUrl(site.url, cover.value || SITE.shareImage))
usePageSeo({
  title: name,
  description,
  path,
  image: coverUrl,
  jsonLd: () => planJsonLd({
    name: name.value,
    description: description.value,
    url: absoluteUrl(site.url, path.value),
    image: coverUrl.value,
    plan: plan.value,
  }),
})
</script>

<template>
  <div>
    <BackBar title="套餐详情" :fallback="`/esim/${code}`" />
    <UContainer class="py-4 pb-28 md:py-8">
      <nav class="mb-3 text-sm text-muted max-md:hidden" aria-label="位置">
        <NuxtLink to="/">首页</NuxtLink> / <NuxtLink :to="`/esim/${code}`">{{ destination.nameZh }}</NuxtLink> / {{ plan.days }} 天 {{ planDataText(plan) }}
      </nav>
      <div class="grid gap-x-8 gap-y-6 lg:grid-cols-[minmax(0,1fr)_400px]">
        <img
          :src="cover"
          :alt="destination.nameZh"
          width="400"
          height="300"
          decoding="async"
          class="aspect-[4/3] w-full border border-muted object-cover lg:col-start-1 lg:row-start-1"
        >

        <aside class="lg:sticky lg:top-20 lg:col-start-2 lg:row-span-2 lg:row-start-1 lg:self-start">
          <UCard>
            <h1 class="text-xl font-semibold text-highlighted">
              {{ name }}
            </h1>
            <p class="mt-1 text-sm text-muted">
              {{ scope }}
            </p>
            <div class="mt-3 flex flex-wrap gap-1.5">
              <UBadge v-for="(b, i) in planDetailBadges(plan)" :key="b" :label="b" :color="i === 0 ? 'primary' : 'neutral'" variant="soft" />
            </div>

            <p class="mt-4 border-t border-muted pt-4 text-3xl font-semibold leading-none text-(--lr-accent-text)">
              {{ formatPrice(plan.priceFen) }}
            </p>
            <div class="mt-3 grid grid-cols-2 divide-x divide-muted border border-muted text-center">
              <div class="py-2">
                <p class="text-lg font-semibold text-highlighted">
                  {{ planDataText(plan) }}
                </p>
                <p class="text-sm text-muted">
                  高速流量
                </p>
              </div>
              <div class="py-2">
                <p class="text-lg font-semibold text-highlighted">
                  {{ plan.days }} 天
                </p>
                <p class="text-sm text-muted">
                  有效天数
                </p>
              </div>
            </div>

            <div v-if="options.length > 1" class="mt-5">
              <h2 class="mb-2 text-sm font-medium text-highlighted">
                选择规格
              </h2>
              <PlanSwitcher :options="options" />
            </div>

            <div class="mt-5 space-y-3 max-lg:hidden">
              <div class="flex items-center justify-between">
                <span class="text-toned">数量</span>
                <UInputNumber v-model="num" :min="1" :max="99" class="w-32" />
              </div>
              <div class="flex items-center justify-between">
                <span class="text-toned">合计</span>
                <span class="text-2xl font-semibold text-(--lr-accent-text)">{{ total }}</span>
              </div>
              <UButton block size="xl" :to="buy" label="立即购买" />
              <p class="text-center text-sm text-muted">
                付款后在线发码
              </p>
            </div>

            <p v-if="plan.form !== 'PHYSICAL'" class="mt-4 flex items-start gap-2 text-sm text-toned">
              <UIcon name="i-lucide-smartphone" class="mt-0.5 size-4 flex-none text-muted" />
              <span>手机需支持 eSIM 且未锁网。<NuxtLink to="/help/devices" class="text-primary underline">查看支持的机型</NuxtLink></span>
            </p>
          </UCard>
        </aside>

        <PlanSections class="lg:col-start-1 lg:row-start-2">
          <template #intro>
            <h2 class="mb-2 font-semibold text-highlighted">
              使用区域说明
            </h2>
            <div v-if="coveredRegions.length > 1" class="mb-3">
              <p class="mb-2 text-xs font-medium text-muted">
                覆盖 {{ coveredRegions.length }} 个国家和地区
              </p>
              <div class="flex flex-wrap gap-1.5">
                <span
                  v-for="regionName in coveredRegions"
                  :key="regionName"
                  class="border border-muted bg-elevated px-2 py-0.5 text-xs text-highlighted"
                >{{ regionName }}</span>
              </div>
            </div>
            <ul class="space-y-1.5 text-sm text-toned">
              <li v-for="l in usage" :key="l">
                {{ l }}
              </li>
            </ul>
            <details v-if="regionCarriers.length > 1" class="group mt-3 border border-muted bg-default p-3">
              <summary class="flex cursor-pointer list-none items-center justify-between text-sm font-medium text-highlighted">
                <span>查看各国合作运营商（{{ regionCarriers.length }} 个国家/地区）</span>
                <UIcon name="i-lucide-chevron-down" class="size-4 text-muted transition-transform group-open:rotate-180" />
              </summary>
              <dl class="mt-2.5 divide-y divide-muted border-t border-muted pt-2 text-sm">
                <div v-for="rc in regionCarriers" :key="rc.code" class="flex flex-col gap-0.5 py-1.5 sm:flex-row sm:gap-3">
                  <dt class="w-28 shrink-0 font-medium text-highlighted">
                    {{ rc.name }}
                  </dt>
                  <dd class="text-toned">
                    {{ rc.networksText }}
                  </dd>
                </div>
              </dl>
            </details>
            <p v-else-if="regionCarriers.length === 1" class="mt-3 border-t border-muted pt-2.5 text-sm text-toned">
              合作运营商：{{ regionCarriers[0]!.networksText }}
            </p>
          </template>

          <template #notice>
            <ol class="space-y-3">
              <li v-for="(s, i) in INSTALL_STEPS" :key="s.title" class="flex gap-3">
                <span class="flex size-6 flex-none items-center justify-center rounded-full bg-(--lr-mist) text-xs font-semibold text-primary">{{ i + 1 }}</span>
                <div>
                  <h3 class="font-medium text-highlighted">
                    {{ s.title }}
                  </h3>
                  <p class="text-sm text-muted">
                    {{ s.text }}
                  </p>
                </div>
              </li>
            </ol>
            <p v-for="n in notes" :key="n" class="mt-4 text-sm text-toned">
              {{ n }}
            </p>
          </template>

          <template #after>
            <ul class="space-y-1.5 text-sm text-toned">
              <li v-for="l in AFTERSALE_LINES" :key="l">
                {{ l }}
              </li>
            </ul>
            <NuxtLink :to="AFTERSALE_HELP.to" class="mt-3 inline-block text-sm text-primary underline">
              {{ AFTERSALE_HELP.label }}
            </NuxtLink>
          </template>
        </PlanSections>
      </div>
    </UContainer>

    <div class="fixed inset-x-0 bottom-0 z-40 flex items-center gap-3 border-t border-muted bg-default px-4 pb-[calc(0.625rem+env(safe-area-inset-bottom))] pt-2.5 lg:hidden">
      <UInputNumber v-model="num" :min="1" :max="99" size="sm" class="w-28" aria-label="数量" />
      <div class="flex-1 text-right">
        <span class="text-sm text-muted">合计</span>
        <span class="ml-1 text-xl font-semibold text-(--lr-accent-text)">{{ total }}</span>
      </div>
      <UButton size="lg" :to="buy" label="立即购买" />
    </div>
  </div>
</template>
