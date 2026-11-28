<script setup lang="ts">
import { z } from 'zod'
import { canInitPassword, initPassword, modifyPassword } from '~/services/account'

// 账号与安全：手机号只读；验证码注册还没设过密码的直接设置，否则用旧密码改
definePageMeta({ middleware: 'auth', hideTabs: true })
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
</script>

<template>
  <div>
    <BackBar title="账号与安全" fallback="/account" />
    <UContainer class="max-w-2xl py-6 md:py-10 space-y-4">
      <h1 class="text-2xl font-semibold text-highlighted max-md:hidden">
        账号与安全
      </h1>
      <UCard>
        <dl class="grid grid-cols-[5rem_1fr] gap-y-2 text-sm">
          <dt class="text-muted">
            手机号
          </dt><dd>{{ member?.mobile || '—' }}</dd>
          <dt class="text-muted">
            用户名
          </dt><dd>{{ member?.username || '—' }}</dd>
        </dl>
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
            你用验证码登录，还没有设过密码；设置后也可以用手机号 + 密码登录。
          </p>
          <UFormField v-else label="原密码" name="oldPassword">
            <UInput v-model="form.oldPassword" type="password" autocomplete="current-password" class="w-full" />
          </UFormField>
          <UFormField label="新密码" name="newPassword" hint="6–20 位">
            <UInput v-model="form.newPassword" type="password" autocomplete="new-password" class="w-full" />
          </UFormField>
          <UFormField label="确认新密码" name="confirm">
            <UInput v-model="form.confirm" type="password" autocomplete="new-password" class="w-full" />
          </UFormField>
          <UButton type="submit" :loading="saving" :label="initial ? '设置密码' : '修改密码'" />
        </UForm>
      </UCard>
    </UContainer>
  </div>
</template>
