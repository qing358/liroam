<script setup lang="ts">
import { getCard, type CardView } from '~/services/cards'
import { refundTargets } from '~/utils/cards'

// 卡详情与安装（稿 10）：左侧安装区，右侧用量、套餐记录与订单 / 退款入口
definePageMeta({ middleware: 'auth', hideTabs: true })
useHead({ title: '卡详情' })

const { $buyerApi } = useNuxtApp()
const route = useRoute()
const id = String(route.params.id)
const card = ref<CardView | null>(null)
const error = ref('')

const canApplyRefund = computed(() => (card.value ? refundTargets(card.value).length > 0 : false))

onMounted(async () => {
  try {
    card.value = await getCard($buyerApi, id)
  }
  catch (e) {
    error.value = (e as Error).message
  }
})
</script>

<template>
  <div>
    <BackBar title="卡详情" fallback="/cards" />
    <UContainer class="py-6 md:py-10">
      <UEmpty v-if="error" icon="i-lucide-info" :title="error" :actions="[{ label: '回到我的卡', to: '/cards' }]" />
      <div v-else-if="!card" class="grid gap-4 lg:grid-cols-[1fr_22rem]">
        <USkeleton class="h-96" />
        <USkeleton class="h-64" />
      </div>

      <div v-else class="grid items-start gap-4 lg:grid-cols-[1fr_22rem]">
        <div class="space-y-4">
          <UCard>
            <div class="flex items-center gap-3">
              <span class="grid size-11 shrink-0 place-items-center rounded-full bg-accented text-primary">
                <UIcon name="i-lucide-card-sim" class="size-5" />
              </span>
              <div class="min-w-0 flex-1">
                <h1 class="text-xl font-semibold text-highlighted">
                  {{ card.productName }}
                </h1>
                <p class="text-sm text-muted">
                  {{ card.formText }}<template v-if="card.iccidLast4">
                    · 卡号尾号 {{ card.iccidLast4 }}
                  </template><template v-if="card.orderSn && !card.fromChannel">
                    · 订单 {{ card.orderSn }}
                  </template><template v-if="card.fromChannel">
                    · 来自渠道订单
                  </template>
                </p>
              </div>
              <UBadge :label="card.statusText" variant="subtle" />
            </div>
          </UCard>
          <CardInstall :card="card" @updated="card = $event" />
        </div>

        <aside class="space-y-4 lg:sticky lg:top-20">
          <UCard :ui="{ body: 'space-y-3' }">
            <h3 class="font-semibold text-highlighted">
              用量
            </h3>
            <CardUsage :card="card" />
            <p class="text-xs text-muted">
              更新于 {{ card.updatedText }} · {{ card.expiresText === '—' ? '安装后开始使用时计时' : `${card.expiresText} 到期` }}
            </p>
            <UButton v-if="card.canTopUp" block variant="soft" icon="i-lucide-plus" label="加包" :to="`/cards/${card.id}/topup`" />
          </UCard>

          <UCard v-if="card.plans.length">
            <h3 class="font-semibold text-highlighted">
              套餐记录
            </h3>
            <ul class="mt-2 divide-y divide-default">
              <li v-for="p in card.plans" :key="p.id" class="flex items-start gap-2 py-2">
                <div class="flex-1 text-sm">
                  <p class="text-highlighted">
                    {{ p.topUp ? `加包 ${p.name}` : p.name }}
                  </p>
                  <p class="text-muted">
                    剩余 {{ p.remainingText }} · {{ p.expiresText }}
                  </p>
                  <p v-if="p.voiceUsageText || p.smsUsageText" class="text-muted">
                    {{ [p.voiceUsageText && `语音${p.voiceUsageText}`, p.smsUsageText && `短信${p.smsUsageText}`].filter(Boolean).join(' · ') }}
                  </p>
                </div>
                <UBadge :label="p.statusText" color="neutral" variant="outline" size="sm" />
              </li>
            </ul>
          </UCard>

          <UCard :ui="{ body: 'p-0 sm:p-0' }">
            <nav class="divide-y divide-default">
              <NuxtLink v-if="card.orderSn && !card.fromChannel" :to="`/orders/${encodeURIComponent(card.orderSn)}`" class="flex items-center gap-3 px-4 py-3">
                <UIcon name="i-lucide-receipt-text" class="size-5 text-muted" /><span class="flex-1">查看订单</span><UIcon name="i-lucide-chevron-right" class="size-4 text-muted" />
              </NuxtLink>
              <NuxtLink v-if="canApplyRefund || card.refundHold" :to="`/cards/${card.id}/refund`" class="flex items-center gap-3 px-4 py-3">
                <UIcon name="i-lucide-undo-2" class="size-5 text-muted" /><span class="flex-1">{{ card.refundHold ? '退款进度' : '申请退款' }}</span><UIcon name="i-lucide-chevron-right" class="size-4 text-muted" />
              </NuxtLink>
              <NuxtLink to="/help" class="flex items-center gap-3 px-4 py-3">
                <UIcon name="i-lucide-message-circle" class="size-5 text-muted" /><span class="flex-1">安装遇到问题</span><UIcon name="i-lucide-chevron-right" class="size-4 text-muted" />
              </NuxtLink>
            </nav>
          </UCard>
        </aside>
      </div>
    </UContainer>
  </div>
</template>
