import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { parse } from 'vue/compiler-sfc'
import { describe, expect, it } from 'vitest'

const root = join(import.meta.dirname, '../..')
const read = (rel: string) => readFileSync(join(root, rel), 'utf8')

describe('半径阶梯：块与控件直角，提示类小件 4px', () => {
  const css = read('app/assets/css/main.css')
  const design = read('design/styles.css')
  const config = read('app/app.config.ts')

  it('main.css 与设计稿各有一份同值令牌', () => {
    expect(css).toMatch(/--lr-radius-block:\s*0\s*;/)
    expect(css).toMatch(/--lr-radius-tip:\s*4px\s*;/)
    expect(design).toMatch(/--lr-radius-block:\s*0\s*;/)
    expect(design).toMatch(/--lr-radius-tip:\s*4px\s*;/)
  })

  it('块级半径阶梯与 --ui-radius 都指向块令牌，不再写死 0', () => {
    expect(css).toMatch(/--radius-md:\s*var\(--lr-radius-block\)/)
    expect(css).toMatch(/--ui-radius:\s*var\(--lr-radius-block\)/)
    expect(design).toMatch(/--radius:\s*var\(--lr-radius-block\)/)
  })

  it('设计稿的徽标、提示条、标签取提示类半径', () => {
    for (const sel of ['\\.badge', '\\.tag', '\\.notice']) {
      expect(design, sel).toMatch(new RegExp(`${sel}\\s*\\{[^}]*border-radius:\\s*var\\(--lr-radius-tip\\)`))
    }
  })

  it('app.config：徽标、提示条、toast、tooltip 用提示类半径', () => {
    const slot = (name: string) => {
      const start = config.indexOf(`\n    ${name}: {`)
      expect(start, `${name} 缺配置`).toBeGreaterThan(-1)
      const end = config.indexOf('\n    },', start)
      return config.slice(start, end)
    }
    for (const name of ['badge', 'alert', 'toast', 'tooltip']) expect(slot(name), name).toContain('rounded-(--lr-radius-tip)')
  })

  it('badge 各字号档也取提示类半径（字号档自带的 rounded-md 会盖过 base）', () => {
    const start = config.indexOf('\n    badge: {')
    const block = config.slice(start, config.indexOf('\n    },', start + 30) + 8)
    for (const size of ['xs', 'sm', 'md', 'lg', 'xl']) expect(block, size).toMatch(new RegExp(`${size}:\\s*\\{[^}]*rounded-\\(--lr-radius-tip\\)`))
  })

  it('块与控件仍然直角', () => {
    for (const name of ['button', 'input', 'textarea', 'card', 'select', 'modal', 'drawer']) {
      const start = config.indexOf(`\n    ${name}: {`)
      expect(start, name).toBeGreaterThan(-1)
      expect(config.slice(start, config.indexOf('\n    },', start)), name).toContain('rounded-none')
    }
  })
})

describe('app.vue：导航进度条与页面过渡', () => {
  const app = read('app/app.vue')
  const css = read('app/assets/css/main.css')

  it('进度条取品牌主色令牌，页面用 lr-page 过渡', () => {
    expect(app).toMatch(/<NuxtLoadingIndicator[^>]*var\(--lr-primary\)/)
    expect(app).toMatch(/<NuxtPage[^>]*lr-page/)
  })

  it('过渡 120ms 淡入，减少动效偏好下关闭', () => {
    expect(css).toMatch(/\.lr-page-enter-active\s*\{[^}]*opacity 120ms/)
    expect(css).toMatch(/@media \(prefers-reduced-motion: reduce\)[\s\S]*\.lr-page-enter-active[\s\S]*transition:\s*none/)
  })
})

describe('图标打包', () => {
  it('客户端图标包的扫描含 .ts：菜单与帮助话题的图标名写在 utils 与 services 里', () => {
    expect(read('nuxt.config.ts')).toMatch(/clientBundle:\s*\{\s*scan:\s*\{\s*globInclude:\s*\[[^\]]*\bts\b[^\]]*\]/)
  })
})

describe('页面过渡要求每个页面模板单根', () => {
  const walk = (dir: string): string[] =>
    readdirSync(dir).flatMap((n) => {
      const p = join(dir, n)
      return statSync(p).isDirectory() ? walk(p) : [p]
    })
  const pagesDir = join(root, 'app/pages')

  it('页面模板顶层只有一个元素', () => {
    const bad = walk(pagesDir).filter((f) => f.endsWith('.vue')).flatMap((f) => {
      const ast = parse(readFileSync(f, 'utf8')).descriptor.template?.ast
      const top = (ast?.children ?? []).filter((n) => n.type === 1 || (n.type === 2 && n.content.trim()))
      return top.length === 1 && top[0]!.type === 1 ? [] : [relative(pagesDir, f)]
    })
    expect(bad).toEqual([])
  })
})
