<script setup lang="ts">
import type { RefundCaseView } from '~/services/cards'
import { refundProgress } from '~/utils/cards'
import { formatFen } from '~/utils/money'

defineProps<{ refund: RefundCaseView }>()
</script>

<template>
  <UCard :ui="{ body: 'space-y-4' }">
    <div class="flex items-center justify-between gap-2">
      <h3 class="font-semibold text-highlighted">
        退款进度
      </h3>
      <UBadge :label="refund.statusText" variant="subtle" />
    </div>
    <p class="text-sm text-muted">
      {{ refund.cardPlanId === null ? '整张卡' : '加包' }}<template v-if="refund.refundFen">
        · 退款金额 {{ formatFen(refund.refundFen) }}
      </template><template v-if="refund.reason">
        · {{ refund.reason }}
      </template>
    </p>
    <ol class="space-y-3">
      <li v-for="(s, i) in refundProgress(refund).steps" :key="i" class="flex gap-3">
        <span
          class="mt-1 size-3 shrink-0 rounded-full"
          :class="s.state === 'done' ? 'bg-primary' : s.state === 'now' ? 'bg-primary ring-4 ring-primary/25' : 'bg-accented'"
        />
        <div>
          <p :class="s.state === 'todo' ? 'text-muted' : 'font-medium text-highlighted'">
            {{ s.label }}
          </p>
          <p v-if="s.note" class="text-sm text-muted">
            {{ s.note }}
          </p>
        </div>
      </li>
    </ol>
    <div v-if="refundProgress(refund).rejected" class="flex items-center justify-between gap-2 text-sm">
      <span class="text-muted">对审核结果有疑问可以联系客服</span>
      <UButton to="/help" size="sm" variant="outline" color="neutral" label="联系客服" />
    </div>
  </UCard>
</template>
