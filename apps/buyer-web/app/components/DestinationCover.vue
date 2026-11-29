<script setup lang="ts">
import { destinationCover, type CoverInput } from '~/utils/destination-cover'

const props = withDefaults(defineProps<{
  destination: CoverInput
  size?: 'sm' | 'md' | 'lg' | 'xl'
  alt?: string
}>(), { size: 'md', alt: '' })

const src = computed(() => destinationCover(props.destination))
const box = computed(() => ({
  sm: 'size-10',
  md: 'size-12',
  lg: 'size-24',
  xl: 'size-[7.5rem]',
}[props.size]))
</script>

<template>
  <img
    :src="src"
    :alt="alt"
    loading="lazy"
    decoding="async"
    class="shrink-0 object-cover"
    :class="box"
  >
</template>
