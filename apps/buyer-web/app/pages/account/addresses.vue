<script setup lang="ts">
// 收货地址：实体卡寄送用；与收银台同一个地址组件
definePageMeta({ middleware: 'auth', hideTabs: true })
useHead({ title: '收货地址' })
</script>

<template>
  <div>
    <BackBar title="收货地址" fallback="/account" />
    <UContainer class="max-w-2xl py-6 md:py-10 space-y-4">
      <h1 class="text-2xl font-semibold text-highlighted max-md:hidden">
        收货地址
      </h1>
      <UCard>
        <AddressPicker manage />
      </UCard>
    </UContainer>
  </div>
</template>
