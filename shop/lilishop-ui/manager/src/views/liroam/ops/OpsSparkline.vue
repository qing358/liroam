<template>
  <svg class="spark" :viewBox="`0 0 ${WIDTH} ${HEIGHT}`" preserveAspectRatio="none" aria-hidden="true">
    <polyline v-if="points" :points="points" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round" stroke-linecap="round" vector-effect="non-scaling-stroke" />
  </svg>
</template>

<script setup>
import { computed } from "vue";
import { sparkPoints } from "./ops-dashboard";

defineOptions({ name: "liroam-ops-sparkline" });

const props = defineProps({ values: { type: Array, default: () => [] } });

const WIDTH = 120;
const HEIGHT = 32;
const points = computed(() => sparkPoints(props.values, WIDTH, HEIGHT, 3));
</script>

<style scoped>
.spark {
  display: block;
  width: 100%;
  height: 32px;
  color: var(--lr-primary-light-3);
}
</style>
