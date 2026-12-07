<script setup lang="ts">
import { bindDistribution } from '~/services/account'
import { extractDistributionIdFromRoute } from '~/utils/account'

useHead({ title: '轻游出境通信卡' })

const route = useRoute()
const { $buyerApi, $session } = useNuxtApp()
const member = useState('member')

onMounted(async () => {
  const distId = extractDistributionIdFromRoute(route)
  if (distId) {
    $session.rememberDistribution(distId)
    if (member.value) {
      const id = $session.takeDistribution()
      if (id) bindDistribution($buyerApi, id).catch(() => undefined)
    }
  }
  await navigateTo('/', { replace: true })
})
</script>

<template>
  <div class="mx-auto max-w-md px-4 py-16 text-center">
    <USkeleton class="mx-auto h-8 w-48" />
  </div>
</template>
