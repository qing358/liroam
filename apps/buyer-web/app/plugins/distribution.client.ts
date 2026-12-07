import { bindDistribution } from '~/services/account'
import { extractDistributionIdFromRoute } from '~/utils/account'

// 推广链接 /r/:distributionId 与旧版 /?distributionId=：先记下，买家登录后绑定到该分销员（壳规则：已绑定或绑自己由后端拒绝，静默忽略）
export default defineNuxtPlugin((nuxtApp) => {
  const { $buyerApi, $session } = nuxtApp
  const route = useRoute()
  const member = useState('member')

  function syncDistributionFromRoute() {
    const fromLink = extractDistributionIdFromRoute(route)
    if (fromLink) {
      $session.rememberDistribution(fromLink)
      if (member.value) {
        const id = $session.takeDistribution()
        if (id) bindDistribution($buyerApi, id).catch(() => undefined)
      }
    }
  }

  syncDistributionFromRoute()
  watch(() => route.fullPath, syncDistributionFromRoute)

  watch(member, (m) => {
    if (!m) return
    const id = $session.takeDistribution()
    if (id) bindDistribution($buyerApi, id).catch(() => undefined)
  }, { immediate: true })
})
