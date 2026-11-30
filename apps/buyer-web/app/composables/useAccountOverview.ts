import { agentSummary, notifications } from '~/services/account'
import { listCards } from '~/services/cards'
import { listOrders } from '~/services/orders'
import type { Inbox } from '~/utils/cards'

/** 用户中心概览：卡数、待付款数、站内消息、是否分销员。AccountShell 与手机 /account 列表共用，沿用现有接口 */
export function useAccountOverview() {
  const { $buyerApi } = useNuxtApp()
  const cards = useState<number | undefined>('account:cards', () => undefined)
  const unpaid = useState<number | undefined>('account:unpaid', () => undefined)
  const inbox = useState<Inbox | null>('account:inbox', () => null)
  const agent = useState('account:agent', () => false)

  async function refresh() {
    const [c, u, box, summary] = await Promise.allSettled([
      listCards($buyerApi),
      listOrders($buyerApi, { tag: 'WAIT_PAY' }),
      notifications($buyerApi),
      agentSummary($buyerApi),
    ])
    if (c.status === 'fulfilled') cards.value = c.value.length
    if (u.status === 'fulfilled') unpaid.value = u.value.total
    inbox.value = box.status === 'fulfilled' ? box.value : { unread: 0, items: [] }
    agent.value = summary.status === 'fulfilled' && summary.value.agent
  }

  return { cards, unpaid, inbox, agent, refresh }
}
