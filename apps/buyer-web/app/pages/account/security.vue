<script setup lang="ts">
import { z } from 'zod'
import {
  VERIFICATION_BIND_EMAIL,
  VERIFICATION_BIND_MOBILE,
  bindEmail,
  bindMobile,
  canInitPassword,
  initPassword,
  modifyPassword,
  sendBindEmail,
  sendBindSms,
} from '~/services/account'
import type { VerificationScene } from '~/services/passport'
import { isValidEmail, isValidMobile, maskEmail, maskMobile } from '~/utils/account'

// 账号与安全：展示手机号与电子邮箱状态并支持滑块发码绑定或换绑；验证码注册未设密码的直接设置，否则用原密码改
definePageMeta({ middleware: 'auth', hideTabs: true, account: true, accountTitle: '账号与安全' })
useHead({ title: '账号与安全' })

const { $buyerApi } = useNuxtApp()
const { member, load, signOut } = useMember()
const toast = useToast()

const initial = ref<boolean>()
const saving = ref(false)
const form = reactive({ oldPassword: '', newPassword: '', confirm: '' })
const passwordRule = z.string().min(6, '密码至少 6 位').max(20, '密码最多 20 位')
const schema = computed(() => z.object({
  oldPassword: initial.value ? z.string().optional() : z.string().min(1, '请输入原密码'),
  newPassword: passwordRule,
  confirm: z.string(),
}).refine((v) => v.confirm === v.newPassword, { path: ['confirm'], message: '两次输入的密码不一致' }))

const activeBind = ref<'mobile' | 'email' | null>(null)
const bindForm = reactive({ target: '', code: [] as string[] })
const bindCountdown = ref(0)
const binding = ref(false)
const sliderOpen = ref(false)
const sliderScene = computed<VerificationScene>(() =>
  activeBind.value === 'email' ? VERIFICATION_BIND_EMAIL : VERIFICATION_BIND_MOBILE,
)
let bindTimer: ReturnType<typeof setInterval> | undefined
let afterSlider: (() => Promise<void>) | null = null

const bindSchema = computed(() => z.object({
  target: activeBind.value === 'email'
    ? z.string().refine(isValidEmail, '请输入有效的电子邮箱')
    : z.string().refine(isValidMobile, '请输入 11 位手机号'),
  code: z.array(z.string()).transform((c) => c.join('')).pipe(z.string().regex(/^\d{6}$/, '请输入 6 位验证码')),
}))

function openBind(kind: 'mobile' | 'email') {
  activeBind.value = kind
  bindForm.target = ''
  bindForm.code = []
  bindCountdown.value = 0
  clearInterval(bindTimer)
}

function closeBind() {
  activeBind.value = null
  bindForm.target = ''
  bindForm.code = []
  bindCountdown.value = 0
  clearInterval(bindTimer)
}

function requestBindCode() {
  if (activeBind.value === 'email') {
    if (!isValidEmail(bindForm.target)) {
      toast.add({ title: '请输入有效的电子邮箱', color: 'warning' })
      return
    }
  }
  else if (!isValidMobile(bindForm.target)) {
    toast.add({ title: '请输入 11 位手机号', color: 'warning' })
    return
  }

  afterSlider = async () => {
    try {
      const target = bindForm.target.trim()
      if (activeBind.value === 'email') await sendBindEmail($buyerApi, target.toLowerCase())
      else await sendBindSms($buyerApi, target)
      toast.add({ title: '验证码已发送', color: 'success' })
      bindCountdown.value = 60
      clearInterval(bindTimer)
      bindTimer = setInterval(() => {
        bindCountdown.value -= 1
        if (bindCountdown.value <= 0) clearInterval(bindTimer)
      }, 1000)
    }
    catch (e) {
      toast.add({ title: (e as Error).message, color: 'error' })
    }
  }
  sliderOpen.value = true
}

async function onSliderPassed() {
  sliderOpen.value = false
  await afterSlider?.()
  afterSlider = null
}

async function submitBind() {
  if (!activeBind.value) return
  binding.value = true
  try {
    const code = bindForm.code.join('')
    const target = bindForm.target.trim()
    if (activeBind.value === 'email') {
      await bindEmail($buyerApi, target.toLowerCase(), code)
      toast.add({ title: '电子邮箱已绑定', color: 'primary' })
    }
    else {
      await bindMobile($buyerApi, target, code)
      toast.add({ title: '手机号已绑定', color: 'primary' })
    }
    await load()
    closeBind()
  }
  catch (e) {
    toast.add({ title: (e as Error).message, color: 'error' })
  }
  finally {
    binding.value = false
  }
}

async function save() {
  saving.value = true
  try {
    if (initial.value) await initPassword($buyerApi, form.newPassword)
    else await modifyPassword($buyerApi, form.oldPassword, form.newPassword)
    toast.add({ title: '密码已更新，请重新登录', color: 'primary' })
    await signOut()
    await navigateTo('/login?redirect=/account', { replace: true })
  }
  catch (e) {
    toast.add({ title: (e as Error).message, color: 'neutral' })
  }
  finally {
    saving.value = false
  }
}

onMounted(async () => {
  if (!member.value) await load()
  initial.value = await canInitPassword($buyerApi).catch(() => false)
})

onBeforeUnmount(() => {
  clearInterval(bindTimer)
})
</script>

<template>
  <div>
    <BackBar title="账号与安全" fallback="/account" />
    <AccountPanel class="md:max-w-2xl">
      <UCard>
        <dl class="divide-y divide-default text-sm">
          <div class="flex flex-wrap items-center justify-between gap-3 py-3 first:pt-0">
            <div class="flex items-center gap-4">
              <dt class="w-20 text-muted">
                手机号
              </dt>
              <dd class="text-highlighted">
                {{ maskMobile(member?.mobile) || '未绑定' }}
              </dd>
            </div>
            <UButton
              size="xs"
              variant="soft"
              color="neutral"
              :label="member?.mobile ? '更换' : '绑定手机号'"
              @click="openBind('mobile')"
            />
          </div>

          <div class="flex flex-wrap items-center justify-between gap-3 py-3">
            <div class="flex items-center gap-4">
              <dt class="w-20 text-muted">
                电子邮箱
              </dt>
              <dd class="text-highlighted">
                {{ maskEmail(member?.email) || '未绑定' }}
              </dd>
            </div>
            <UButton
              size="xs"
              variant="soft"
              color="neutral"
              :label="member?.email ? '更换' : '绑定邮箱'"
              @click="openBind('email')"
            />
          </div>

          <div class="flex flex-wrap items-center justify-between gap-3 py-3 last:pb-0">
            <div class="flex items-center gap-4">
              <dt class="w-20 text-muted">
                用户名
              </dt>
              <dd class="text-highlighted">
                {{ member?.username || '-' }}
              </dd>
            </div>
          </div>
        </dl>

        <UForm
          v-if="activeBind"
          :schema="bindSchema"
          :state="bindForm"
          class="mt-4 space-y-3 border-t border-default pt-4"
          @submit="submitBind"
        >
          <UFormField :label="activeBind === 'email' ? '新电子邮箱' : '新手机号'" name="target">
            <UInput
              v-model="bindForm.target"
              :placeholder="activeBind === 'email' ? '请输入常用电子邮箱' : '请输入 11 位手机号'"
              class="w-full"
            />
          </UFormField>
          <UFormField label="验证码" name="code">
            <div class="flex flex-wrap items-center gap-3">
              <UPinInput v-model="bindForm.code" :length="6" otp />
              <UButton
                color="neutral"
                variant="subtle"
                :disabled="bindCountdown > 0"
                :label="bindCountdown > 0 ? `${bindCountdown} 秒后重发` : '获取验证码'"
                @click="requestBindCode"
              />
            </div>
          </UFormField>
          <div class="flex items-center gap-3">
            <UButton type="submit" :loading="binding" :label="activeBind === 'email' ? '保存邮箱' : '保存手机号'" />
            <UButton variant="ghost" color="neutral" label="取消" @click="closeBind" />
          </div>
        </UForm>
      </UCard>

      <UCard>
        <template #header>
          <h2 class="font-semibold text-highlighted">
            {{ initial ? '设置登录密码' : '修改登录密码' }}
          </h2>
        </template>
        <USkeleton v-if="initial === undefined" class="h-40" />
        <UForm v-else :schema="schema" :state="form" class="space-y-3" @submit="save">
          <p v-if="initial" class="text-sm text-muted">
            你用验证码登录，还没有设过密码；设置后也可以用手机号、邮箱或用户名加密码登录。
          </p>
          <UFormField v-else label="原密码" name="oldPassword">
            <UInput v-model="form.oldPassword" type="password" autocomplete="current-password" class="w-full" />
          </UFormField>
          <UFormField label="新密码" name="newPassword" hint="6 到 20 位">
            <UInput v-model="form.newPassword" type="password" autocomplete="new-password" class="w-full" />
          </UFormField>
          <UFormField label="确认新密码" name="confirm">
            <UInput v-model="form.confirm" type="password" autocomplete="new-password" class="w-full" />
          </UFormField>
          <UButton type="submit" :loading="saving" :label="initial ? '设置密码' : '修改密码'" />
        </UForm>
      </UCard>
    </AccountPanel>

    <UModal v-model:open="sliderOpen" title="安全验证" description="拖动滑块完成拼图">
      <template #body>
        <SliderVerify v-if="sliderOpen" :scene="sliderScene" @passed="onSliderPassed" />
      </template>
    </UModal>
  </div>
</template>
