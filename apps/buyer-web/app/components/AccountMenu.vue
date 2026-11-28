<script setup lang="ts">
// 账户导航：PC 为左侧菜单，手机为列表；「我的佣金」只给分销员
const props = defineProps<{ agent: boolean, unread: number }>()

const items = computed(() => [
  { label: '我的订单', icon: 'i-lucide-receipt-text', to: '/orders' },
  { label: '认领渠道订单', icon: 'i-lucide-ticket-check', to: '/account/claim' },
  ...(props.agent ? [{ label: '我的佣金', icon: 'i-lucide-hand-coins', to: '/account/commission' }] : []),
  { label: '消息', icon: 'i-lucide-bell', to: '/account/messages', badge: props.unread || undefined },
  { label: '收货地址', icon: 'i-lucide-map-pin', to: '/account/addresses' },
  { label: '账号与安全', icon: 'i-lucide-shield-check', to: '/account/security' },
  { label: '帮助与客服', icon: 'i-lucide-life-buoy', to: '/help' },
])
</script>

<template>
  <nav>
    <ul class="divide-y divide-default">
      <li v-for="item in items" :key="item.to">
        <NuxtLink :to="item.to" class="flex items-center gap-3 px-1 py-3 text-default hover:text-primary">
          <UIcon :name="item.icon" class="size-5 text-muted" />
          <span class="flex-1">{{ item.label }}</span>
          <UBadge v-if="item.badge" :label="String(item.badge)" size="sm" />
          <UIcon name="i-lucide-chevron-right" class="size-4 text-dimmed" />
        </NuxtLink>
      </li>
    </ul>
  </nav>
</template>
