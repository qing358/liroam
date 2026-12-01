<script setup lang="ts">
import {
  formatCarrierSummary,
  planCardCaption,
  planData,
  planTags,
  type DestinationScopeTarget,
  type Plan,
} from '~/services/destinations'
import { formatPrice } from '~/utils/money'

// 套餐卡：流量是主数字，天数与价格同一行；整卡是链接，没有单独的按钮
const props = defineProps<{ plan: Plan, to: string, destination?: DestinationScopeTarget }>()
const caption = computed(() => props.destination ? planCardCaption(props.plan, props.destination) : formatCarrierSummary(props.plan.networks, 3))
</script>

<template>
  <NuxtLink
    :to="to"
    class="lr-press group flex flex-col gap-2 border border-muted bg-default p-3.5 hover:border-(--lr-primary) hover:bg-elevated"
  >
    <p class="text-2xl font-bold leading-tight text-highlighted">
      {{ planData(plan).value }}<small class="ml-0.5 text-sm font-semibold">{{ planData(plan).unit }}</small>
    </p>
    <div class="flex items-baseline justify-between gap-2">
      <span class="font-medium text-toned">{{ plan.days }} 天</span>
      <span class="text-xl font-semibold text-(--lr-accent-text) transition-colors group-hover:text-(--lr-primary-active)">{{ formatPrice(plan.priceFen) }}</span>
    </div>
    <div class="flex flex-wrap gap-1.5">
      <span v-for="tag in planTags(plan)" :key="tag" class="border border-default px-1.5 text-xs leading-5 text-toned">{{ tag }}</span>
    </div>
    <p v-if="caption" class="line-clamp-2 text-xs text-muted">
      {{ caption }}
    </p>
  </NuxtLink>
</template>
