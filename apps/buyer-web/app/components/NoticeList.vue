<script setup lang="ts">
import { EXPIRY_REMIND, type Inbox } from '~/utils/cards'

// 站内消息列表；到期提醒带去加包，其余跳卡详情
defineProps<{ inbox: Inbox | null }>()
</script>

<template>
  <USkeleton v-if="!inbox" class="h-32" />
  <UEmpty v-else-if="!inbox.items.length" icon="i-lucide-bell" title="暂无消息" />
  <ul v-else class="divide-y divide-default">
    <li v-for="n in inbox.items" :key="n.id" class="flex items-start gap-3 py-3">
      <span class="mt-2 size-2 shrink-0 rounded-full" :class="n.read ? 'bg-transparent' : 'bg-primary'" />
      <div class="min-w-0 flex-1">
        <p class="font-medium text-highlighted">
          {{ n.title }}
        </p>
        <p class="text-sm text-muted">
          {{ n.body }}
        </p>
        <p class="text-xs text-dimmed">
          {{ n.createdAt }}
        </p>
      </div>
      <UButton
        v-if="n.cardAssetId"
        size="sm"
        variant="outline"
        color="neutral"
        :to="n.kind === EXPIRY_REMIND ? `/cards/${n.cardAssetId}/topup` : `/cards/${n.cardAssetId}`"
        :label="n.kind === EXPIRY_REMIND ? '去加包' : '查看'"
      />
    </li>
  </ul>
</template>
