<script setup lang="ts">
import type { CardView } from '~/services/cards'
import { cardGroup, cardRowAction } from '~/utils/cards'

// 一张卡的紧凑行：订单详情等处复用，卡名与状态都来自卡投影
const props = defineProps<{ card: CardView }>()
const action = computed(() => cardRowAction(props.card))
const active = computed(() => cardGroup(props.card) === 'active')
</script>

<template>
  <div class="flex items-center gap-3 py-3">
    <span class="grid size-10 shrink-0 place-items-center bg-accented text-primary"><UIcon name="i-lucide-card-sim" class="size-5" /></span>
    <div class="min-w-0 flex-1">
      <p class="truncate font-medium text-highlighted">
        {{ card.displayName }}
      </p>
      <p class="flex flex-wrap gap-x-3 text-sm text-muted">
        <span v-if="card.iccidLast4">尾号 {{ card.iccidLast4 }}</span>
        <span>{{ card.statusText }}</span>
        <span v-if="active">剩余 {{ card.remainingText }}</span>
      </p>
    </div>
    <UButton
      size="sm"
      :to="action.to"
      :variant="action.tone === 'primary' ? 'solid' : 'outline'"
      :color="action.tone === 'primary' ? 'primary' : 'neutral'"
      :label="action.label"
    />
  </div>
</template>
