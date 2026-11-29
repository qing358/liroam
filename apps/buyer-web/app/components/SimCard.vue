<script setup lang="ts">
import type { CardView } from '~/services/cards'
import { cardGroup } from '~/utils/cards'

// 我的卡列表里的一张卡：按分组给安装 / 物流 / 加包入口
const props = defineProps<{ card: CardView }>()
const group = computed(() => cardGroup(props.card))
const detail = computed(() => `/cards/${props.card.id}`)
const badgeClass = computed(() => (group.value === 'install' ? 'text-(--lr-accent-text)' : ''))
</script>

<template>
  <UCard :ui="{ body: 'space-y-3' }">
    <div class="flex items-center gap-3">
      <span class="grid size-10 shrink-0 place-items-center rounded-full bg-accented text-primary">
        <UIcon name="i-lucide-card-sim" class="size-5" />
      </span>
      <div class="min-w-0 flex-1">
        <p class="truncate font-semibold text-highlighted">
          {{ card.productName }}
        </p>
        <p class="text-sm text-muted">
          <template v-if="card.fromChannel">
            来自渠道订单
          </template>
          <template v-if="card.fromChannel && card.iccidLast4">
            ·
          </template>
          <template v-if="card.iccidLast4">
            卡号尾号 {{ card.iccidLast4 }}
          </template>
          <template v-else>
            {{ card.formText }}
          </template>
        </p>
      </div>
      <UBadge :label="card.statusText" :color="group === 'active' ? 'primary' : 'neutral'" :variant="group === 'ended' ? 'outline' : 'subtle'" :class="badgeClass" />
    </div>

    <template v-if="group === 'active'">
      <CardUsage :card="card" />
      <p class="text-xs text-muted">
        更新于 {{ card.updatedText }}<template v-if="card.expiresText !== '—'">
          · {{ card.expiresText }} 到期
        </template>
      </p>
    </template>
    <p v-else-if="group === 'install'" class="text-sm text-muted">
      {{ card.kycBlocking ? '完成实名后即可安装' : '出发前连上 Wi-Fi 扫码安装，到达后开启数据漫游' }}
    </p>
    <p v-else-if="group === 'ended'" class="text-sm text-muted">
      {{ card.expiresText !== '—' ? `${card.expiresText} 到期` : card.statusText }}
    </p>

    <div class="flex gap-2">
      <template v-if="group === 'active'">
        <UButton
          v-if="card.canTopUp"
          class="flex-1 justify-center"
          size="sm"
          :to="`${detail}/topup`"
          :variant="card.lowData ? 'solid' : 'soft'"
          :label="card.lowData ? '流量不多了，去加包' : '加包'"
        />
        <UButton class="flex-1 justify-center" size="sm" variant="outline" color="neutral" :to="detail" label="详情" />
      </template>
      <UButton v-else-if="group === 'install'" class="flex-1 justify-center" size="sm" :to="detail" :label="card.kycBlocking ? '去实名' : '安装'" />
      <UButton v-else-if="group === 'shipping'" class="flex-1 justify-center" size="sm" variant="outline" color="neutral" :to="detail" label="查看物流" />
      <UButton v-else class="flex-1 justify-center" size="sm" variant="outline" color="neutral" :to="detail" label="详情" />
    </div>
  </UCard>
</template>
