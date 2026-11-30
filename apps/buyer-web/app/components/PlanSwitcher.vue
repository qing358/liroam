<script setup lang="ts">
import { formatPrice } from '~/utils/money'
import type { PlanOption } from '~/utils/plan-detail'

// 同目的地同形态的规格切换：每项是指向该规格详情的链接，点中即跳转
defineProps<{ options: PlanOption[] }>()
</script>

<template>
  <nav aria-label="选择规格" class="grid grid-cols-2 gap-2">
    <NuxtLink
      v-for="o in options"
      :key="o.skuId"
      :to="o.to"
      :aria-current="o.current ? 'page' : undefined"
      class="lr-press flex flex-col gap-0.5 border px-3 py-2 transition-colors duration-150"
      :class="o.current ? 'border-primary bg-(--lr-mist) text-highlighted' : 'border-muted text-toned hover:border-primary'"
    >
      <span class="text-sm font-medium">{{ o.label }}</span>
      <span class="text-sm" :class="o.current ? 'font-semibold text-(--lr-accent-text)' : 'text-muted'">{{ formatPrice(o.priceFen) }}</span>
    </NuxtLink>
  </nav>
</template>
