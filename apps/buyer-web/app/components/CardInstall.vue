<script setup lang="ts">
import { renderSVG } from 'uqr'
import { cardCredential, cardTracking, declareKyc, type CardView, type TrackingView } from '~/services/cards'
import { deliveryEmailHint } from '~/utils/account'
import { installOpensByDefault, installPlatform, iosInstallLink, parseCredential, type Credential } from '~/utils/cards'

// 卡详情的安装区（稿 10）：待安装直接展开二维码与分步指引，使用中收起成重新查看；实名闸拦着时换成实名确认；实体卡换成物流轨迹；纯软卡换成写卡说明
const props = defineProps<{ card: CardView }>()
const emit = defineEmits<{ updated: [card: CardView] }>()

const { $buyerApi } = useNuxtApp()
const { member, load: loadMember } = useMember()
const toast = useToast()

const emailHint = computed(() => deliveryEmailHint(member.value?.email))

const physical = computed(() => props.card.form === 'PHYSICAL')
const soft = computed(() => props.card.form === 'SOFT')

const credential = ref<Credential | null>(null)
const tracking = ref<TrackingView | null>(null)
const loaded = ref(false)
const loading = ref(false)
const error = ref('')
const platform = ref<'ios' | 'android'>(import.meta.client ? installPlatform(navigator.userAgent) : 'ios')
const declaring = ref(false)

const qrcode = computed(() => (credential.value?.lpa ? renderSVG(credential.value.lpa) : ''))
const oneTap = computed(() => (credential.value && import.meta.client ? iosInstallLink(credential.value.lpa, navigator.userAgent) : null))

const steps = {
  ios: [
    { title: '打开 设置 → 蜂窝网络 → 添加 eSIM', body: '选择使用二维码，扫描二维码' },
    { title: '给这张卡起名，如 ' + (props.card.usageRegionName ?? '出行'), body: '默认线路保留国内号码，蜂窝数据选择这张卡' },
    { title: '到达后开启这张卡的数据漫游', body: '出发前请先关闭，避免提前计时' },
  ],
  android: [
    { title: '打开 设置 → 移动网络 → SIM 卡管理 → 添加 eSIM', body: '不同品牌菜单名称略有差异，选择扫描二维码' },
    { title: '给这张卡起名，并设为移动数据卡', body: '通话与短信默认保留国内号码' },
    { title: '到达后开启这张卡的数据漫游', body: '出发前请先关闭，避免提前计时' },
  ],
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    if (physical.value) tracking.value = await cardTracking($buyerApi, props.card.id)
    else credential.value = parseCredential(await cardCredential($buyerApi, props.card.id))
  }
  catch (e) {
    error.value = (e as Error).message
  }
  finally {
    loaded.value = true
    loading.value = false
  }
}

async function declare() {
  declaring.value = true
  try {
    emit('updated', await declareKyc($buyerApi, props.card.id))
    toast.add({ title: '已提交实名确认', color: 'primary' })
  }
  catch (e) {
    toast.add({ title: (e as Error).message, color: 'neutral' })
  }
  finally {
    declaring.value = false
  }
}

// 查看激活码会留痕：待安装、配送中直接展示，其余点开再取
onMounted(() => {
  if (member.value === undefined) loadMember().catch(() => null)
  if (installOpensByDefault(props.card)) load()
})
</script>

<template>
  <UCard :ui="{ body: 'space-y-4' }">
    <div class="flex items-center justify-between gap-2">
      <h2 class="text-lg font-semibold text-highlighted">
        {{ physical ? '物流信息' : soft ? '写卡信息' : '安装 eSIM' }}
      </h2>
      <ULink v-if="!physical" to="/help/devices" class="text-sm text-primary">
        我的手机支持吗
      </ULink>
    </div>

    <UAlert v-if="card.refundHold" icon="i-lucide-info" color="neutral" variant="subtle" title="这张卡退款处理中，暂不能查看激活码" :actions="[{ label: '查看退款进度', to: `/cards/${card.id}/refund`, variant: 'link' }]" />

    <template v-else-if="card.canDeclareKyc">
      <UAlert
        icon="i-lucide-id-card"
        color="neutral"
        variant="subtle"
        :title="card.kycStatus === 'REJECTED' ? '实名未通过，请按要求重新完成实名后再次提交' : card.kycBlocking ? '这张卡按当地要求需要实名，完成实名并提交后即可安装' : '这张卡建议完成实名，完成后可在此提交'"
      />
      <UButton :loading="declaring" label="我已完成实名" @click="declare" />
    </template>

    <template v-if="!card.refundHold && !card.kycBlocking">
      <UButton v-if="!loaded" :loading="loading" variant="soft" :label="physical ? '重新查看物流' : '重新查看安装信息'" @click="load" />
      <p v-else-if="error" class="text-sm text-muted">
        {{ error }}
      </p>

      <template v-else-if="physical">
        <p v-if="!tracking" class="text-sm text-muted">
          实体卡尚未寄出，寄出后可在这里查看物流
        </p>
        <template v-else>
          <div class="grid gap-3 sm:grid-cols-2">
            <CopyField v-if="tracking.logisticsCompany" label="物流公司" :value="tracking.logisticsCompany" />
            <CopyField v-if="tracking.logisticsNo" label="运单号" :value="tracking.logisticsNo" />
          </div>
          <UTimeline
            v-if="tracking.events.length"
            :items="tracking.events.map((e) => ({ title: e.description, date: e.timeText }))"
            :default-value="0"
            size="xs"
          />
          <p v-else-if="tracking.message" class="text-sm text-muted">
            {{ tracking.message }}
          </p>
          <p class="text-sm text-muted">
            收到卡后按卡附说明插卡使用，到达后开启数据漫游。
          </p>
        </template>
      </template>

      <p v-else-if="!credential" class="text-sm text-muted">
        激活码还在准备中，完成后会通知你
      </p>

      <template v-else>
        <p v-if="card.formGuide" class=" bg-accented p-3 text-sm">
          {{ card.formGuide }}
        </p>
        <UTabs v-else v-model="platform" :items="[{ value: 'ios', label: 'iPhone' }, { value: 'android', label: '安卓手机' }]" :content="false" />

        <div class="flex flex-wrap items-start gap-6">
          <div v-if="qrcode" class="flex flex-col items-center gap-2">
            <!-- eslint-disable-next-line vue/no-v-html -- uqr 本地生成的二维码 SVG -->
            <div class="size-48  bg-default p-2 ring ring-default" v-html="qrcode" />
            <p class="text-xs text-muted">
              用要安装的这台手机以外的屏幕展示二维码
            </p>
          </div>
          <ol v-if="!card.formGuide" class="min-w-64 flex-1 space-y-3">
            <li v-for="(s, i) in steps[platform]" :key="i" class="flex gap-3">
              <span class="grid size-6 shrink-0 place-items-center rounded-full bg-primary text-xs text-inverted">{{ i + 1 }}</span>
              <div>
                <p class="font-medium text-highlighted">
                  {{ s.title }}
                </p>
                <p class="text-sm text-muted">
                  {{ s.body }}
                </p>
              </div>
            </li>
          </ol>
        </div>

        <UAlert
          v-if="oneTap && !card.formGuide"
          icon="i-lucide-smartphone"
          color="primary"
          variant="subtle"
          title="在这台 iPhone 上打开时，可直接一键安装"
          :actions="[{ label: '一键安装', to: oneTap, external: true }]"
        />

        <UCollapsible :default-open="!qrcode">
          <UButton variant="link" color="neutral" trailing-icon="i-lucide-chevron-down" :label="qrcode ? '无法扫码？手动输入' : '手动输入'" class="px-0" />
          <template #content>
            <div class="mt-2 space-y-3">
              <CopyField v-if="credential.smdpAddress" label="SM-DP+ 地址" :value="credential.smdpAddress" />
              <CopyField v-if="credential.activationCode" label="激活码" :value="credential.activationCode" />
              <CopyField v-if="credential.confirmationCode" label="确认码" :value="credential.confirmationCode" />
              <CopyField v-if="credential.lpa && !credential.smdpAddress" label="完整激活信息" :value="credential.lpa" />
            </div>
          </template>
        </UCollapsible>
        <p class="text-xs text-muted">
          激活码仅限本人使用，请勿外传；一张 eSIM 通常只能安装一次。
        </p>
        <UAlert
          v-if="!soft"
          icon="i-lucide-mail"
          color="neutral"
          variant="subtle"
          :title="emailHint.title"
          :actions="emailHint.actionTo ? [{ label: emailHint.actionLabel!, to: emailHint.actionTo, variant: 'link' }] : undefined"
        />
      </template>
    </template>
  </UCard>
</template>
