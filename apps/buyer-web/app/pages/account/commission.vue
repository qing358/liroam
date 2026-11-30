<script setup lang="ts">
import {
  agentSummary, applyWithdrawal, commissionEntries, myDistribution, myWithdrawals,
  type AgentSummary, type CommissionEntry, type Withdrawal,
} from '~/services/account'
import { WITHDRAW_METHODS, promotionLink, withdrawFormError, type WithdrawForm } from '~/utils/account'
import { formatFen } from '~/utils/money'
import { pageError } from '~/utils/error-view'

// 我的佣金（稿 20）：入壳；金额与状态只取佣金台账接口；提现为申请、审批、线下打款。菜单只给分销员，直达时遇功能关闭走 403
definePageMeta({ middleware: 'auth', hideTabs: true, account: true, accountTitle: '我的佣金' })
useHead({ title: '我的佣金' })

const { $buyerApi } = useNuxtApp()
const toast = useToast()
const requestUrl = useRequestURL()

const summary = ref<AgentSummary | null>(null)
const link = ref('')
const tab = ref('entries')
const entries = ref<CommissionEntry[]>([])
const entriesTotal = ref(0)
const entriesPage = ref(1)
const withdrawals = ref<Withdrawal[]>([])
const error = ref('')

const withdrawing = ref(false)
const submitting = ref(false)
const form = reactive<WithdrawForm>({ amountYuan: '', method: 'ALIPAY', name: '', account: '' })
const formError = ref('')

const signed = (e: CommissionEntry) => `${e.amountFen < 0 ? '-' : '+'}${formatFen(Math.abs(e.amountFen)).slice(1)}`

async function moreEntries() {
  entriesPage.value += 1
  const page = await commissionEntries($buyerApi, entriesPage.value)
  entries.value = [...entries.value, ...page.records]
}

async function copyLink() {
  await navigator.clipboard.writeText(link.value)
  toast.add({ title: '推广链接已复制', color: 'primary' })
}

async function submitWithdraw() {
  if (!summary.value) return
  formError.value = withdrawFormError(form, summary.value)
  if (formError.value) return
  submitting.value = true
  try {
    await applyWithdrawal($buyerApi, form)
    withdrawing.value = false
    Object.assign(form, { amountYuan: '', name: '', account: '' })
    toast.add({ title: summary.value.approvalRequired ? '提现申请已提交，审核后打款' : '提现申请已提交', color: 'primary' })
    ;[summary.value, withdrawals.value] = await Promise.all([agentSummary($buyerApi), myWithdrawals($buyerApi)])
    tab.value = 'withdrawals'
  }
  catch (e) {
    formError.value = (e as Error).message
  }
  finally {
    submitting.value = false
  }
}

onMounted(async () => {
  try {
    summary.value = await agentSummary($buyerApi)
    if (!summary.value.agent) return
    const [page, list, distribution] = await Promise.all([
      commissionEntries($buyerApi), myWithdrawals($buyerApi), myDistribution($buyerApi).catch(() => null),
    ])
    entries.value = page.records
    entriesTotal.value = page.total
    withdrawals.value = list
    if (distribution?.id) link.value = promotionLink(requestUrl.origin, distribution.id)
  }
  catch (e) {
    const page = pageError(e)
    if (page.statusCode === 403) showError(page)
    else error.value = (e as Error).message
  }
})
</script>

<template>
  <div>
    <BackBar title="我的佣金" fallback="/account" />
    <AccountPanel class="md:max-w-3xl">
      <UEmpty v-if="error" icon="i-lucide-globe" title="网络不太稳定" :description="error" />
      <USkeleton v-else-if="!summary" class="h-40" />
      <UEmpty v-else-if="!summary.agent" icon="i-lucide-hand-coins" title="你还不是分销员" description="成为分销员后可在这里查看佣金和提现" :actions="[{ label: '联系客服', to: '/help', variant: 'outline', color: 'neutral' }]" />
      <template v-else>
        <UCard>
          <p class="text-sm text-muted">
            可提现（元）
          </p>
          <div class="mt-1 flex items-center justify-between gap-3">
            <b class="text-3xl tabular-nums text-highlighted">{{ formatFen(summary.availableFen).slice(1) }}</b>
            <UButton label="申请提现" :disabled="summary.availableFen < summary.minWithdrawFen" @click="withdrawing = true" />
          </div>
          <p class="mt-2 flex flex-wrap gap-x-4 text-sm text-muted">
            <span>待结算 {{ formatFen(summary.pendingFen).slice(1) }}</span>
            <span v-if="summary.inFlightFen">提现中 {{ formatFen(summary.inFlightFen).slice(1) }}</span>
            <span>已提现 {{ formatFen(summary.withdrawnFen).slice(1) }}</span>
          </p>
        </UCard>

        <UCard v-if="link">
          <div class="flex items-center justify-between gap-3">
            <div class="min-w-0">
              <p class="font-semibold text-highlighted">
                分享给朋友
              </p>
              <p class="text-sm text-muted">
                朋友通过你的链接下单，交付后计入你的佣金。
              </p>
            </div>
            <UButton variant="outline" color="neutral" icon="i-lucide-copy" label="复制推广链接" @click="copyLink" />
          </div>
        </UCard>

        <UTabs v-model="tab" :items="[{ label: '佣金明细', value: 'entries' }, { label: '提现记录', value: 'withdrawals' }]" :content="false" variant="link" />
        <UCard v-if="tab === 'entries'">
          <UEmpty v-if="!entries.length" icon="i-lucide-list" title="还没有佣金记录" />
          <ul class="divide-y divide-default">
            <li v-for="e in entries" :key="e.id" class="flex items-center gap-3 py-3">
              <div class="min-w-0 flex-1">
                <p class="text-highlighted">
                  {{ e.typeText }}
                </p>
                <p class="flex flex-wrap gap-x-3 text-sm text-muted">
                  <span>订单尾号 {{ e.sourceLineRef.slice(-4) }}</span>
                  <span>{{ e.createdAt }}</span>
                  <span>{{ e.statusText }}</span>
                </p>
              </div>
              <b class="tabular-nums" :class="e.amountFen < 0 ? 'text-muted' : 'text-highlighted'">{{ signed(e) }}</b>
            </li>
          </ul>
          <UButton v-if="entries.length < entriesTotal" block variant="ghost" color="neutral" label="加载更多" @click="moreEntries" />
        </UCard>
        <UCard v-else>
          <UEmpty v-if="!withdrawals.length" icon="i-lucide-wallet" title="还没有提现记录" />
          <ul class="divide-y divide-default">
            <li v-for="w in withdrawals" :key="w.id" class="flex items-center gap-3 py-3">
              <div class="min-w-0 flex-1">
                <p class="text-highlighted">
                  {{ w.payeeMasked }}
                </p>
                <p class="flex flex-wrap gap-x-3 text-sm text-muted">
                  <span>{{ w.createdAt }}</span>
                  <span>{{ w.statusText }}</span>
                  <span v-if="w.paidAt">{{ w.paidAt }} 已打款</span>
                  <span v-if="w.note">{{ w.note }}</span>
                </p>
              </div>
              <b class="tabular-nums text-highlighted">{{ formatFen(w.amountFen).slice(1) }}</b>
            </li>
          </ul>
        </UCard>

        <UModal v-model:open="withdrawing" title="申请提现">
          <template #body>
            <form class="space-y-4" @submit.prevent="submitWithdraw">
              <UFormField label="提现金额（元）" :hint="`可提 ${formatFen(summary.availableFen).slice(1)}，最低 ${formatFen(summary.minWithdrawFen).slice(1)}`">
                <UInput v-model="form.amountYuan" inputmode="decimal" class="w-full" />
              </UFormField>
              <UFormField label="收款方式">
                <URadioGroup v-model="form.method" :items="WITHDRAW_METHODS" orientation="horizontal" />
              </UFormField>
              <UFormField label="收款人姓名">
                <UInput v-model="form.name" class="w-full" />
              </UFormField>
              <UFormField label="收款账号">
                <UInput v-model="form.account" class="w-full" />
              </UFormField>
              <UAlert v-if="formError" icon="i-lucide-info" color="neutral" variant="subtle" :title="formError" />
              <p class="text-sm text-muted">
                提现经审核后线下打款，请确认收款信息无误。
              </p>
              <UButton type="submit" block :loading="submitting" label="提交申请" />
            </form>
          </template>
        </UModal>
      </template>
    </AccountPanel>
  </div>
</template>
