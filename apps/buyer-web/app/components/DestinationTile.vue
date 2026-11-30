<script setup lang="ts">
import type { Destination } from '~/services/destinations'

// 目的地块：封面替代圆标与缩略图，只留封面加名称一处标记。
// cover：封面在上（4:3），名称与副文在下，用于首页楼层；row：封面在左，用于列表与多国与全球。
// price 给了就在副文旁单独右对齐，不拼进副文（不用分隔点）。
withDefaults(defineProps<{
  destination: Destination
  line?: string
  price?: string
  layout?: 'cover' | 'row'
  chevron?: boolean
}>(), { line: '', price: '', layout: 'row' })
</script>

<template>
  <NuxtLink
    :to="`/esim/${destination.code.toLowerCase()}`"
    class="lr-press group bg-default border border-muted hover:border-(--lr-primary-light-5) hover:bg-elevated"
    :class="layout === 'cover' ? 'block' : 'flex items-center gap-3 p-3'"
  >
    <div v-if="layout === 'cover'" class="aspect-[4/3] overflow-hidden bg-muted">
      <DestinationCover :destination="destination" size="fill" :alt="destination.nameZh" class="transition-transform duration-200 group-hover:scale-[1.03] motion-reduce:transition-none" />
    </div>
    <DestinationCover v-else :destination="destination" size="md" :alt="destination.nameZh" />
    <span class="min-w-0" :class="layout === 'cover' ? 'block p-3' : 'flex-1'">
      <b class="block truncate font-semibold text-highlighted">{{ destination.nameZh }}</b>
      <span class="flex items-baseline gap-2 text-sm" :class="line ? 'justify-between' : ''">
        <span v-if="line" class="truncate text-muted">{{ line }}</span>
        <span v-if="price" class="shrink-0 font-medium text-(--lr-accent-text)">{{ price }}</span>
      </span>
    </span>
    <UIcon v-if="chevron" name="i-lucide-chevron-right" class="size-4 shrink-0 text-dimmed" />
  </NuxtLink>
</template>
