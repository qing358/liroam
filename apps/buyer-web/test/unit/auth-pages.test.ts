import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { describe, expect, it } from 'vitest'

const pagesDir = join(import.meta.dirname, '../../app/pages')

function walk(dir: string): string[] {
  return readdirSync(dir).flatMap((name) => {
    const p = join(dir, name)
    return statSync(p).isDirectory() ? walk(p) : [p]
  })
}

// 账户类页面依赖本地会话：必须走 auth 中间件，且只在浏览器渲染（routeRules 里 ssr: false）
describe('需登录页面', () => {
  it('我的卡、订单、账户下的每个页面都声明 auth 中间件', () => {
    const pages = ['cards', 'orders', 'account'].flatMap((d) => walk(join(pagesDir, d)))
    expect(pages.length).toBeGreaterThan(10)
    const missing = pages.filter((f) => !/middleware:\s*'auth'/.test(readFileSync(f, 'utf8'))).map((f) => relative(pagesDir, f))
    expect(missing).toEqual([])
  })
})
