<script setup lang="ts">
// 手机 /account 的菜单列表；项目取 utils/account-nav.ts，与壳左菜单同源
import { accountNav } from '~/utils/account-nav'

const props = defineProps<{ agent: boolean, unread: number }>()

const items = computed(() => accountNav({ agent: props.agent, unread: props.unread }))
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
