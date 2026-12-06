import { existsSync } from 'node:fs'
import { join } from 'node:path'
import { describe, expect, it } from 'vitest'
import { FOOTER_COLUMNS, FOOTER_INTRO } from '../../app/utils/footer'
import { SITE } from '../../app/utils/site'
import { HELP_CATEGORY } from '../../app/services/help'

const pagesDir = join(import.meta.dirname, '../../app/pages')

/** 静态页面文件是否存在：pages/<路径>.vue 或 pages/<路径>/index.vue（页脚只链静态页，不含动态段） */
function hasPage(path: string): boolean {
  const base = join(pagesDir, ...path.split('/').filter(Boolean))
  return existsSync(`${base}.vue`) || existsSync(join(base, 'index.vue'))
}

const links = FOOTER_COLUMNS.flatMap((c) => c.links)

describe('页脚', () => {
  it('四列，每列都有标题与链接', () => {
    expect(FOOTER_COLUMNS.map((c) => c.title)).toEqual(['选购指南', '开卡与使用', '续费与加包', '售后服务'])
    for (const c of FOOTER_COLUMNS) expect(c.links.length, c.title).toBeGreaterThan(0)
    expect(FOOTER_INTRO.length).toBeGreaterThan(10)
  })

  it('每个链接指向存在的页面；帮助分类链接的 id 是已登记的分类', () => {
    const known = new Set<string>(Object.values(HELP_CATEGORY))
    for (const l of links) {
      const url = new URL(l.to, 'https://x.test')
      expect(hasPage(url.pathname), `${l.label} -> ${l.to}`).toBe(true)
      if (url.pathname === '/help' && url.searchParams.has('category')) {
        expect(known.has(url.searchParams.get('category')!), `${l.label} -> ${l.to}`).toBe(true)
      }
    }
  })

  it('链接不重复；文案无圆点、破折号与 emoji', () => {
    expect(new Set(links.map((l) => l.to)).size).toBe(links.length)
    const text = [FOOTER_INTRO, ...FOOTER_COLUMNS.flatMap((c) => [c.title, ...c.links.map((l) => l.label)])].join('')
    expect(text).not.toMatch(/[·—]|\p{Extended_Pictographic}/u)
  })

  it('ICP 备案号与工信部链接已对接鲁ICP备2026053558号-2', () => {
    expect(SITE.icp).toBe('鲁ICP备2026053558号-2')
    expect(SITE.icpUrl).toBe('https://beian.miit.gov.cn/')
  })
})
