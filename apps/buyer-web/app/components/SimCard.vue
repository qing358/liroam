<script setup lang="ts">
import type { CardView } from '~/services/cards'
import { cardActions, cardGroup, hasValidExpiry } from '~/utils/cards'

// 我的卡列表里的一张卡：卡名取卡投影的展示名；按钮由 cardActions 按状态给，流量不多时加包升为主按钮
const props = defineProps<{ card: CardView, highlight?: boolean }>()
const group = computed(() => cardGroup(props.card))
const actions = computed(() => cardActions(props.card))
const sub = computed(() => [props.card.fromChannel && '来自渠道订单', props.card.iccidLast4 ? `卡号尾号 ${props.card.iccidLast4}` : props.card.formText].filter(Boolean).join('，'))
const badgeClass = computed(() => (group.value === 'install' ? 'text-(--lr-accent-text)' : ''))
</script>

<template>
  <UCard
    :id="`card-${card.id}`"
    class="transition-shadow duration-300"
    :class="highlight ? 'ring-2 ring-(--lr-accent)' : ''"
    :ui="{ body: 'flex h-full flex-col gap-3 p-4 sm:p-4' }"
  >
    <div class="flex items-start gap-3">
      <span class="grid size-10 shrink-0 place-items-center bg-accented text-primary">
        <UIcon name="i-lucide-card-sim" class="size-5" />
      </span>
      <div class="min-w-0 flex-1">
        <p class="truncate font-semibold text-highlighted">
          {{ card.displayName }}
        </p>
        <p class="truncate text-sm text-muted">
          {{ sub }}
        </p>
      </div>
      <UBadge :label="card.statusText" :color="group === 'active' ? 'primary' : 'neutral'" :variant="group === 'ended' ? 'outline' : 'subtle'" :class="badgeClass" />
    </div>

    <div class="flex-1">
      <template v-if="group === 'active'">
        <CardUsage :card="card" />
        <p class="mt-2 text-xs text-muted">
          更新于 {{ card.updatedText }}<template v-if="hasValidExpiry(card.expiresText)">，{{ card.expiresText }} 到期</template>
        </p>
      </template>
      <p v-else-if="group === 'install'" class="text-sm text-muted">
        {{ card.kycBlocking ? '完成实名后即可安装' : '出发前连上 Wi-Fi 扫码安装，到达后开启数据漫游' }}
      </p>
      <p v-else-if="group === 'shipping'" class="text-sm text-muted">
        实体卡寄出后可查看物流
      </p>
      <p v-else class="text-sm text-muted">
        {{ hasValidExpiry(card.expiresText) ? `${card.expiresText} 到期` : card.statusText }}
      </p>
    </div>

    <div class="flex gap-2">
      <UButton
        v-for="a in actions"
        :key="a.key"
        class="flex-1 justify-center"
        size="sm"
        :to="a.to"
        :variant="a.tone === 'primary' ? 'solid' : a.tone === 'soft' ? 'soft' : 'outline'"
        :color="a.tone === 'outline' ? 'neutral' : 'primary'"
        :label="a.label"
      />
    </div>
  </UCard>
</template>
