<script setup lang="ts">
import { PLAN_SECTIONS, type PlanSectionKey } from '~/utils/plan-detail'

// 说明分区：PC 是页签，手机是手风琴；三块内容都在 HTML 里，只靠样式显隐（关 JS 与搜索引擎都能读到）
const tab = ref<PlanSectionKey>('intro')
const opened = ref<PlanSectionKey[]>(['intro'])

const toggle = (key: PlanSectionKey) => {
  opened.value = opened.value.includes(key) ? opened.value.filter((k) => k !== key) : [...opened.value, key]
}
</script>

<template>
  <section aria-label="套餐详细说明">
    <div role="tablist" class="flex gap-6 border-b border-muted max-lg:hidden">
      <button
        v-for="s in PLAN_SECTIONS"
        :id="`plan-tab-${s.key}`"
        :key="s.key"
        type="button"
        role="tab"
        :aria-selected="tab === s.key"
        :aria-controls="`plan-panel-${s.key}`"
        class="-mb-px border-b-2 py-2.5 transition-colors duration-150"
        :class="tab === s.key ? 'border-primary font-semibold text-highlighted' : 'border-transparent text-toned hover:text-highlighted'"
        @click="tab = s.key"
      >
        {{ s.title }}
      </button>
    </div>
    <div v-for="s in PLAN_SECTIONS" :key="s.key" class="border-b border-muted lg:border-b-0">
      <button
        type="button"
        class="flex w-full items-center justify-between py-3 text-left font-semibold text-highlighted lg:hidden"
        :aria-expanded="opened.includes(s.key)"
        :aria-controls="`plan-panel-${s.key}`"
        @click="toggle(s.key)"
      >
        {{ s.title }}
        <UIcon name="i-lucide-chevron-down" class="size-4 text-muted transition-transform duration-150" :class="opened.includes(s.key) && 'rotate-180'" />
      </button>
      <div
        :id="`plan-panel-${s.key}`"
        role="tabpanel"
        :aria-labelledby="`plan-tab-${s.key}`"
        class="pb-4 lg:pt-5 lg:pb-0"
        :class="[opened.includes(s.key) ? '' : 'max-lg:hidden', tab === s.key ? '' : 'lg:hidden']"
      >
        <slot :name="s.key" />
      </div>
    </div>
  </section>
</template>
