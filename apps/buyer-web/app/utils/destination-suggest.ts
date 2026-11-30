// 目的地搜索联想：在已加载的目的地列表里按中文、拼音别名、英文名、代码匹配；全量结果仍走 /esim?q=（服务端搜索）
import type { Destination } from '~/services/destinations'

export const SUGGEST_LIMIT = 6

/** 0 全等，1 前缀，2 包含，没命中为 Infinity */
function rank(d: Destination, needle: string): number {
  let best = Infinity
  for (const field of [d.nameZh, d.nameEn ?? '', d.code, ...d.aliases]) {
    const text = field.toLowerCase()
    if (!text) continue
    best = Math.min(best, text === needle ? 0 : text.startsWith(needle) ? 1 : text.includes(needle) ? 2 : Infinity)
  }
  return best
}

export function suggestDestinations(list: Destination[], keyword: string, limit = SUGGEST_LIMIT): Destination[] {
  const needle = keyword.trim().toLowerCase()
  if (!needle) return []
  return list
    .map((d, order) => ({ d, order, score: rank(d, needle) }))
    .filter((x) => x.score < Infinity)
    .sort((a, b) => a.score - b.score || Number(a.d.kind !== 'COUNTRY') - Number(b.d.kind !== 'COUNTRY') || a.order - b.order)
    .slice(0, limit)
    .map((x) => x.d)
}
