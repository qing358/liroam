<script setup lang="ts">
import type { Destination } from '~/services/destinations'

defineProps<{ destination: Destination, line: string, chevron?: boolean, dense?: boolean }>()
</script>

<template>
  <NuxtLink
    :to="`/esim/${destination.code.toLowerCase()}`"
    class="lr-press flex items-center gap-3 bg-default p-3 hover:bg-elevated"
    :class="dense ? 'border-b border-r border-muted' : 'border border-muted hover:border-(--lr-primary-light-5)'"
  >
    <DestinationCover :destination="destination" :size="dense ? 'sm' : 'md'" :alt="destination.nameZh" />
    <DestinationCode :code="destination.code" :kind="destination.kind" />
    <span class="min-w-0 flex-1">
      <b class="block truncate font-semibold text-highlighted">{{ destination.nameZh }}</b>
      <span class="block truncate text-sm text-muted">{{ line }}</span>
    </span>
    <UIcon v-if="chevron" name="i-lucide-chevron-right" class="size-4 text-dimmed" />
  </NuxtLink>
</template>
