<script setup lang="ts">
import type { CardView } from '~/services/cards'

// 剩余量：文案、比例、天数都来自卡投影
defineProps<{ card: CardView }>()
</script>

<template>
  <div class="space-y-1.5">
    <div class="flex items-baseline justify-between gap-2 text-sm">
      <span>
        剩余 <b class="text-lg tabular-nums text-highlighted">{{ card.remainingText }}</b>
        <span v-if="card.totalText" class="text-muted"> / {{ card.totalText }}</span>
      </span>
      <span v-if="card.daysLeftText" class="text-muted">{{ card.daysLeftText }}</span>
    </div>
    <UProgress v-if="card.remainingPercent !== null" :model-value="card.remainingPercent" size="sm" :ui="{ indicator: card.lowData ? 'bg-(--lr-accent)' : '' }" />
    <p v-if="card.lowData" class="text-xs text-(--lr-accent-text)">
      流量不多了
    </p>
    <p v-if="card.voiceRemainingText || card.smsRemainingText" class="flex flex-wrap gap-x-3 text-xs text-muted">
      <span v-if="card.voiceRemainingText">语音剩余 {{ card.voiceRemainingText }}</span>
      <span v-if="card.smsRemainingText">短信剩余 {{ card.smsRemainingText }}</span>
    </p>
  </div>
</template>
