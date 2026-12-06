<script setup lang="ts">
import { getCard, openTopUpIntent, topUpCheckoutPath, topUpOptions, type CardView, type TopUpOption } from '~/services/cards'
import { hasValidExpiry } from '~/utils/cards'
import { formatFen } from '~/utils/money'

// 加包（稿 11）：只列这张卡可用的加包；登记选卡意图后走立即购买与收银台
definePageMeta({ middleware: 'auth', hideTabs: true })
useHead({ title: '加包' })

const { $buyerApi } = useNuxtApp()
const route = useRoute()
const toast = useToast()
const id = String(route.params.id)

const card = ref<CardView | null>(null)
const options = ref<TopUpOption[] | null>(null)
const selected = ref<string>()
const error = ref('')
const submitting = ref(false)
const chosen = computed(() => options.value?.find((o) => o.skuId === selected.value))

async function submit() {
  if (!chosen.value) return
  submitting.value = true
  try {
    const intent = await openTopUpIntent($buyerApi, id, chosen.value.skuId)
    await navigateTo(topUpCheckoutPath(intent))
  }
  catch (e) {
    toast.add({ title: (e as Error).message, color: 'neutral' })
  }
  finally {
    submitting.value = false
  }
}

onMounted(async () => {
  try {
    [card.value, options.value] = await Promise.all([getCard($buyerApi, id), topUpOptions($buyerApi, id)])
    selected.value = options.value[0]?.skuId
  }
  catch (e) {
    error.value = (e as Error).message
  }
})
</script>

<template>
  <div>
    <BackBar title="加包" :fallback="`/cards/${id}`" />
    <UContainer class="max-w-3xl py-6 md:py-10 space-y-4 max-md:pb-28">
      <h1 class="text-2xl font-semibold text-highlighted max-md:hidden">
        加包
      </h1>
      <UEmpty v-if="error" icon="i-lucide-info" :title="error" :actions="[{ label: '回到卡详情', to: `/cards/${id}` }]" />
      <USkeleton v-else-if="!card || !options" class="h-48" />
      <template v-else>
        <UCard>
          <p class="font-semibold text-highlighted">
            为 {{ card.displayName }} 加包
          </p>
          <p class="text-sm text-muted">
            <template v-if="card.iccidLast4">
              卡号尾号 {{ card.iccidLast4 }}，
            </template>剩余 {{ card.remainingText }}<template v-if="hasValidExpiry(card.expiresText)">
              ，{{ card.expiresText }} 到期
            </template>
          </p>
        </UCard>
        <p class="text-sm text-muted">
          加包直接充到这张卡上，不用重新安装。
        </p>

        <UEmpty v-if="!options.length" icon="i-lucide-package" title="这张卡暂时没有可加的包" description="卡到期、退款处理中或未开通时不能加包" />
        <div v-else class="grid gap-3 sm:grid-cols-3">
          <button
            v-for="o in options"
            :key="o.skuId"
            type="button"
            class="p-4 text-left ring transition"
            :class="o.skuId === selected ? 'ring-2 ring-primary bg-accented' : 'ring-default hover:ring-accented'"
            @click="selected = o.skuId"
          >
            <p class="font-semibold text-highlighted">
              {{ o.name }}
            </p>
            <p class="mt-2 text-lg font-semibold tabular-nums text-primary">
              {{ formatFen(o.priceFen) }}
            </p>
          </button>
        </div>
        <p v-if="options.length" class="text-sm text-muted">
          只列出这张卡可用的加包。
        </p>

        <div v-if="chosen" class="flex items-center justify-between gap-3 border-default bg-default max-md:fixed max-md:inset-x-0 max-md:bottom-0 max-md:z-50 max-md:border-t max-md:p-3 max-md:pb-[calc(0.75rem+env(safe-area-inset-bottom))] md:p-4 md:ring md:ring-default">
          <span>应付 <b class="text-xl tabular-nums text-highlighted">{{ formatFen(chosen.priceFen) }}</b></span>
          <UButton size="lg" :loading="submitting" label="支付并加包" @click="submit" />
        </div>
      </template>
    </UContainer>
  </div>
</template>
