<script setup lang="ts">
import { applyRefund, getCard, listRefunds, type CardView, type RefundCaseView } from '~/services/cards'
import { REFUND_REASONS, refundProgress, refundTargets } from '~/utils/cards'

// 申请退款与进度（稿 12）：整卡或单个加包；有进行中的退款单时只显示进度
definePageMeta({ middleware: 'auth', hideTabs: true })
useHead({ title: '申请退款' })

const { $buyerApi } = useNuxtApp()
const route = useRoute()
const toast = useToast()
const id = String(route.params.id)

const card = ref<CardView | null>(null)
const refunds = ref<RefundCaseView[]>([])
const error = ref('')
const target = ref<number | null>()
const reason = ref<string>(REFUND_REASONS[0])
const note = ref('')
const submitting = ref(false)

const targets = computed(() => (card.value ? refundTargets(card.value) : []))
const latest = computed(() => refunds.value[0])
const inProgress = computed(() => Boolean(card.value?.refundHold || (latest.value && !refundProgress(latest.value).finished)))

async function load() {
  const [c, r] = await Promise.all([getCard($buyerApi, id), listRefunds($buyerApi, id).catch(() => [])])
  card.value = c
  refunds.value = r
  target.value = targets.value[0]?.cardPlanId
}

async function submit() {
  if (target.value === undefined) return
  submitting.value = true
  try {
    const text = note.value.trim() ? `${reason.value}：${note.value.trim()}` : reason.value
    const created = await applyRefund($buyerApi, id, target.value === null ? { reason: text } : { reason: text, cardPlanId: target.value })
    refunds.value = [created, ...refunds.value.filter((r) => r.id !== created.id)]
    card.value = await getCard($buyerApi, id)
    toast.add({ title: '退款申请已提交', color: 'primary' })
  }
  catch (e) {
    toast.add({ title: (e as Error).message, color: 'neutral' })
  }
  finally {
    submitting.value = false
  }
}

onMounted(() => load().catch((e) => { error.value = (e as Error).message }))
</script>

<template>
  <div>
    <BackBar :title="inProgress ? '退款进度' : '申请退款'" :fallback="`/cards/${id}`" />
    <UContainer class="max-w-2xl py-6 md:py-10 space-y-4">
      <h1 class="text-2xl font-semibold text-highlighted max-md:hidden">
        {{ inProgress ? '退款进度' : '申请退款' }}
      </h1>
      <UEmpty v-if="error" icon="i-lucide-info" :title="error" :actions="[{ label: '回到卡详情', to: `/cards/${id}` }]" />
      <USkeleton v-else-if="!card" class="h-64" />
      <template v-else>
        <UCard>
          <p class="font-semibold text-highlighted">
            {{ card.productName }}
          </p>
          <p class="text-sm text-muted">
            {{ card.statusText }}<template v-if="card.iccidLast4">
              · 卡号尾号 {{ card.iccidLast4 }}
            </template>
          </p>
        </UCard>

        <RefundProgress v-if="latest && inProgress" :refund="latest" />
        <UAlert v-else-if="inProgress" icon="i-lucide-info" color="neutral" variant="subtle" title="这张卡有退款在处理中" description="审核通过后原路退回，到账时间以支付渠道为准。" />

        <template v-else>
          <UEmpty v-if="!targets.length" icon="i-lucide-undo-2" title="这张卡暂不能在本站申请退款" :description="card.fromChannel ? '渠道订单的卡请回原渠道办理售后' : '可以联系客服了解原因'" :actions="[{ label: '联系客服', to: '/help', variant: 'outline', color: 'neutral' }]" />
          <template v-else>
            <UCard :ui="{ body: 'space-y-3' }">
              <h3 class="font-semibold text-highlighted">
                退款内容
              </h3>
              <URadioGroup
                v-model="target"
                :items="targets.map((t) => ({ value: t.cardPlanId, label: t.label, description: t.hint }))"
                variant="card"
              />
            </UCard>
            <UCard :ui="{ body: 'space-y-3' }">
              <h3 class="font-semibold text-highlighted">
                退款原因
              </h3>
              <div class="flex flex-wrap gap-2">
                <UButton
                  v-for="r in REFUND_REASONS"
                  :key="r"
                  size="sm"
                  :variant="reason === r ? 'solid' : 'outline'"
                  :color="reason === r ? 'primary' : 'neutral'"
                  :label="r"
                  @click="reason = r"
                />
              </div>
              <UTextarea v-model="note" class="w-full" :rows="3" :maxlength="200" placeholder="补充说明（选填）" />
            </UCard>
            <UAlert icon="i-lucide-info" color="neutral" variant="subtle" title="提交后这张卡暂停加包，审核通过后原路退回，到账时间以支付渠道为准。" />
            <UButton block size="lg" :loading="submitting" label="提交退款申请" @click="submit" />
          </template>

          <RefundProgress v-if="latest" :refund="latest" />
        </template>
      </template>
    </UContainer>
  </div>
</template>
