<script setup lang="ts">
import { claimChannelOrder } from '~/services/account'
import { claimInputError } from '~/utils/account'

// 认领渠道订单（稿 19）：在其他平台买的卡，用订单号 + 下单手机号认领到本账号
definePageMeta({ middleware: 'auth', hideTabs: true })
useHead({ title: '认领渠道订单' })

const { $buyerApi } = useNuxtApp()
const orderNo = ref('')
const phone = ref('')
const error = ref('')
const submitting = ref(false)
const claimed = ref<{ cardCount: number }>()

async function submit() {
  error.value = claimInputError(orderNo.value, phone.value) ?? ''
  if (error.value) return
  submitting.value = true
  try {
    claimed.value = await claimChannelOrder($buyerApi, orderNo.value, phone.value)
  }
  catch (e) {
    error.value = (e as Error).message
  }
  finally {
    submitting.value = false
  }
}
</script>

<template>
  <div>
    <BackBar title="认领渠道订单" fallback="/account" />
    <UContainer class="max-w-lg py-6 md:py-10 space-y-4">
      <h1 class="text-2xl font-semibold text-highlighted max-md:hidden">
        认领渠道订单
      </h1>
      <p class="text-sm text-muted">
        在其他平台购买的轻游旅行卡，认领后可在「我的卡」安装、查用量和加包。
      </p>

      <UCard v-if="claimed">
        <div class="space-y-3 text-center">
          <UIcon name="i-lucide-circle-check" class="size-10 text-primary" />
          <p class="font-semibold text-highlighted">
            认领成功
          </p>
          <p class="text-sm text-muted">
            {{ claimed.cardCount }} 张卡已加入「我的卡」
          </p>
          <UButton to="/cards" label="去我的卡" />
        </div>
      </UCard>

      <UCard v-else>
        <form class="space-y-4" @submit.prevent="submit">
          <UFormField label="渠道订单号">
            <UInput v-model="orderNo" class="w-full" placeholder="在购买平台的订单详情里复制" />
          </UFormField>
          <UFormField label="下单手机号" hint="需与当前账号绑定的手机号一致">
            <UInput v-model="phone" inputmode="numeric" class="w-full" />
          </UFormField>
          <UAlert v-if="error" icon="i-lucide-info" color="neutral" variant="subtle" :title="error" />
          <UButton type="submit" block size="lg" :loading="submitting" label="认领" />
          <p class="text-sm text-muted">
            每个订单只能认领到一个账号。认领的卡不能在本站整卡退款，请回原渠道办理；在本站加购的加包可在本站退款。
          </p>
        </form>
      </UCard>
    </UContainer>
  </div>
</template>
