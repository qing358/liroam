<script setup lang="ts">
// 入壳页的内容容器：手机留页边距，PC 贴着壳右侧面板（壳已给标题与左菜单），不再包 UContainer。需要限宽时在使用处加 md:max-w-*
</script>

<template>
  <div class="space-y-4 px-4 py-6 md:p-0">
    <slot />
  </div>
</template>
