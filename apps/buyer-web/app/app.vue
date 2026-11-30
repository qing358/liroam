<script setup lang="ts">
useSiteSeoDefaults()
</script>

<template>
  <UApp :toaster="{ position: 'top-center' }">
    <NuxtRouteAnnouncer />
    <NuxtLoadingIndicator color="var(--lr-primary)" :height="2" />
    <NuxtLayout>
      <NuxtPage :transition="{ name: 'lr-page', mode: 'out-in' }" />
    </NuxtLayout>
  </UApp>
</template>
