<script setup lang="ts">
import { md5 } from 'js-md5'
import { z } from 'zod'
import type { TabsItem } from '@nuxt/ui'
import { emailLogin, passwordLogin, sendLoginEmail, sendLoginSms, smsLogin } from '~/services/passport'
import { detectLoginTarget, resolveLoginTab } from '~/utils/account'
import { shellClientType } from '~/utils/terminal'

useHead({ title: '登录' })

const { $buyerApi, $terminal } = useNuxtApp()
const { signIn } = useMember()
const route = useRoute()
const toast = useToast()

const tabs: TabsItem[] = [
  { label: '验证码登录', value: 'sms', slot: 'sms' },
  { label: '密码登录', value: 'password', slot: 'password' },
]
const mode = ref<'sms' | 'password'>(resolveLoginTab(route.query.tab))
watch(() => route.query.tab, (tab) => {
  mode.value = resolveLoginTab(tab)
})

const accountRule = z.string().refine((v) => detectLoginTarget(v) !== null, '请输入 11 位手机号或有效邮箱')
const smsSchema = z.object({
  mobile: accountRule,
  code: z.array(z.string()).transform((c) => c.join('')).pipe(z.string().regex(/^\d{6}$/, '请输入 6 位验证码')),
})
const passwordSchema = z.object({
  username: z.string().min(1, '请输入手机号、邮箱或用户名'),
  password: z.string().min(1, '请输入密码'),
})

const sms = reactive({ mobile: '', code: [] as string[] })
const password = reactive({ username: '', password: '' })
const countdown = ref(0)
const submitting = ref(false)

const brandPoints = [
  '按目的地和天数选套餐，eSIM 与实体卡可选',
  '一人多卡，每张卡单独查看用量与到期时间',
  '流量不够可续费加包，京东、小红书订单也能认领',
]

// 滑块通过后再做的那一步：发短信/邮件验证码或密码登录
const sliderOpen = ref(false)
let afterSlider: (() => Promise<void>) | null = null
function withSlider(next: () => Promise<void>) {
  afterSlider = next
  sliderOpen.value = true
}
async function onSliderPassed() {
  sliderOpen.value = false
  await afterSlider?.()
  afterSlider = null
}

const clientType = shellClientType($terminal)

function redirectTarget() {
  const target = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
  return target.startsWith('/') && !target.startsWith('//') ? target : '/'
}

async function finish(run: () => Promise<{ accessToken: string, refreshToken: string }>) {
  submitting.value = true
  try {
    await signIn(await run())
    await navigateTo(redirectTarget(), { replace: true })
  }
  catch (e) {
    toast.add({ title: (e as Error).message, color: 'error' })
  }
  finally {
    submitting.value = false
  }
}

function requestCode() {
  const target = detectLoginTarget(sms.mobile)
  if (!target) {
    toast.add({ title: '请输入 11 位手机号或有效邮箱', color: 'warning' })
    return
  }
  withSlider(async () => {
    try {
      if (target.kind === 'email') await sendLoginEmail($buyerApi, target.value)
      else await sendLoginSms($buyerApi, target.value)
      toast.add({ title: '验证码已发送', color: 'success' })
      countdown.value = 60
      const timer = setInterval(() => {
        countdown.value -= 1
        if (countdown.value <= 0) clearInterval(timer)
      }, 1000)
    }
    catch (e) {
      toast.add({ title: (e as Error).message, color: 'error' })
    }
  })
}

const submitSms = () => finish(() => {
  const target = detectLoginTarget(sms.mobile)
  const code = sms.code.join('')
  if (target?.kind === 'email') return emailLogin($buyerApi, clientType, target.value, code)
  return smsLogin($buyerApi, clientType, target?.value ?? sms.mobile.trim(), code)
})
const submitPassword = () => withSlider(() => finish(() => passwordLogin($buyerApi, clientType, password.username, md5(password.password))))
</script>

<template>
  <UContainer class="py-6 md:py-10">
    <div class="grid gap-6 lg:grid-cols-[minmax(0,1fr)_420px] lg:items-center lg:gap-16 lg:min-h-140">
      <aside class="hidden lg:flex min-h-full flex-col gap-6 bg-(--lr-ink) p-12 text-(--lr-mist)">
        <img src="/brand/liroam-horizontal-reverse.svg" alt="轻游 Liroam" class="h-10 w-auto self-start">
        <h1 class="text-3xl font-semibold text-inverted">
          出境上网，出发前备好
        </h1>
        <p class="text-inverted/75">
          按目的地选购旅行通信卡，开卡、用量、续费都在这里办理
        </p>
        <ul class="space-y-3 text-sm text-inverted/85">
          <li v-for="line in brandPoints" :key="line" class="flex items-start gap-2">
            <UIcon name="i-lucide-check" class="mt-0.5 size-4 flex-none text-primary" />
            <span>{{ line }}</span>
          </li>
        </ul>
      </aside>

      <UCard>
        <template #header>
          <h1 class="text-xl font-semibold text-highlighted md:text-2xl">
            登录轻游
          </h1>
          <p class="mt-1 text-sm text-muted">
            未注册的手机号或邮箱验证后自动创建账号
          </p>
        </template>

        <UTabs v-model="mode" :items="tabs" class="w-full">
          <template #sms>
            <UForm :schema="smsSchema" :state="sms" class="space-y-4 pt-4" @submit="submitSms">
              <UFormField label="手机号或邮箱" name="mobile">
                <UInput v-model="sms.mobile" autocomplete="username" placeholder="11 位手机号或常用邮箱" class="w-full" />
              </UFormField>
              <UFormField label="验证码" name="code">
                <div class="flex flex-wrap items-center gap-3">
                  <UPinInput v-model="sms.code" :length="6" otp />
                  <UButton color="neutral" variant="subtle" :disabled="countdown > 0" :label="countdown > 0 ? `${countdown} 秒后重发` : '获取验证码'" @click="requestCode" />
                </div>
              </UFormField>
              <UButton type="submit" block :loading="submitting" label="登录" />
            </UForm>
          </template>

          <template #password>
            <UForm :schema="passwordSchema" :state="password" class="space-y-4 pt-4" @submit="submitPassword">
              <UFormField label="手机号 / 邮箱 / 用户名" name="username">
                <UInput v-model="password.username" autocomplete="username" placeholder="请输入手机号、邮箱或用户名" class="w-full" />
              </UFormField>
              <UFormField label="密码" name="password">
                <UInput v-model="password.password" type="password" autocomplete="current-password" class="w-full" />
              </UFormField>
              <UButton type="submit" block :loading="submitting" label="登录" />
            </UForm>
          </template>
        </UTabs>
      </UCard>
    </div>

    <UModal v-model:open="sliderOpen" title="安全验证" description="拖动滑块完成拼图">
      <template #body>
        <SliderVerify v-if="sliderOpen" @passed="onSliderPassed" />
      </template>
    </UModal>
  </UContainer>
</template>
