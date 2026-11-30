<script setup lang="ts">
// 收货地址：实体卡寄送用；与收银台同一个地址组件
definePageMeta({ middleware: 'auth', hideTabs: true, account: true, accountTitle: '收货地址' })
useHead({ title: '收货地址' })
</script>

<template>
  <div>
    <BackBar title="收货地址" fallback="/account" />
    <AccountPanel class="md:max-w-2xl">
      <UCard>
        <AddressPicker manage />
      </UCard>
    </AccountPanel>
  </div>
</template>
