import { bindDistribution } from '~/services/account'

// 推广链接 /?distributionId=：先记下，买家登录后绑定到该分销员（壳规则：已绑定或绑自己由后端拒绝，静默忽略）
export default defineNuxtPlugin((nuxtApp) => {
  const { $buyerApi, $session } = nuxtApp
  const fromLink = useRoute().query.distributionId
  if (typeof fromLink === 'string') $session.rememberDistribution(fromLink)

  watch(useState('member'), (m) => {
    if (!m) return
    const id = $session.takeDistribution()
    if (id) bindDistribution($buyerApi, id).catch(() => undefined)
  }, { immediate: true })
})
