<script setup lang="ts">
// 取消订单前的确认：订单列表与订单详情共用
const open = defineModel<boolean>('open', { required: true })
defineProps<{ busy?: boolean }>()
defineEmits<{ confirm: [] }>()
</script>

<template>
  <UModal v-model:open="open" title="取消订单" description="取消后订单关闭，需要时可以重新下单。">
    <template #footer>
      <div class="flex w-full justify-end gap-2">
        <UButton variant="outline" color="neutral" label="再想想" @click="open = false" />
        <UButton label="确认取消" :loading="busy" @click="$emit('confirm')" />
      </div>
    </template>
  </UModal>
</template>
