<script setup lang="ts">
defineProps<{ label: string, value: string }>()
const toast = useToast()

async function copy(text: string) {
  try {
    await navigator.clipboard.writeText(text)
    toast.add({ title: '已复制', color: 'primary' })
  }
  catch {
    toast.add({ title: '复制失败', color: 'neutral' })
  }
}
</script>

<template>
  <div>
    <p class="text-sm text-muted">
      {{ label }}
    </p>
    <div class="mt-1 flex items-center gap-2 border border-muted bg-accented px-3 py-2">
      <span class="flex-1 break-all font-mono text-sm text-highlighted">{{ value }}</span>
      <UButton size="xs" variant="ghost" color="neutral" icon="i-lucide-copy" :aria-label="`复制${label}`" @click="copy(value)" />
    </div>
  </div>
</template>
