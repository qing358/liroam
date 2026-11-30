<script setup lang="ts">
import { selectionChips, type PlanFacets, type PlanGroup, type PlanSelection } from '~/utils/plan-filter'

// 筛选栏内容：PC 左栏与手机抽屉共用；选中状态由页面从 URL 里读，这里只发出切换
const props = defineProps<{ facets: PlanFacets, selection: PlanSelection }>()
defineEmits<{ toggle: [group: PlanGroup, key: string] }>()

const groups = computed(() => [
  { group: 'form' as const, title: '形态', options: props.facets.forms },
  { group: 'days' as const, title: '天数', options: props.facets.days },
  { group: 'data' as const, title: '流量', options: props.facets.data },
  { group: 'feat' as const, title: '特性', options: props.facets.features },
].filter((g) => g.options.length))

const chips = computed(() => selectionChips(props.selection))
const on = (group: PlanGroup, key: string) => chips.value.some((c) => c.group === group && c.key === key)
</script>

<template>
  <div class="space-y-5">
    <fieldset v-for="g in groups" :key="g.group" class="space-y-1">
      <legend class="mb-1.5 font-semibold text-highlighted">
        {{ g.title }}
      </legend>
      <UCheckbox
        v-for="o in g.options"
        :key="o.key"
        :model-value="on(g.group, o.key)"
        :label="o.label"
        class="py-1"
        @update:model-value="$emit('toggle', g.group, o.key)"
      />
    </fieldset>
  </div>
</template>
