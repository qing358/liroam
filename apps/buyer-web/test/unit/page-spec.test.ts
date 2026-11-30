import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative } from 'node:path'
import { describe, expect, it } from 'vitest'

const root = join(import.meta.dirname, '../..')
const appDir = join(root, 'app')
const read = (rel: string) => readFileSync(join(root, rel), 'utf8')
const walk = (dir: string): string[] =>
  readdirSync(dir).flatMap((n) => {
    const p = join(dir, n)
    return statSync(p).isDirectory() ? walk(p) : [p]
  })
const rel = (f: string) => relative(root, f)
const sources = walk(appDir).filter((f) => /\.(vue|ts)$/.test(f))

// 注释行不算界面文案
const codeLines = (file: string) => readFileSync(file, 'utf8').split('\n')
  .map((text, i) => ({ text, line: i + 1 }))
  .filter(({ text }) => !/^\s*(\/\/|\/\*|\*|<!--)/.test(text))

describe('字号阶：只用 Tailwind 阶，不写任意像素', () => {
  it('app 里没有 text-[Npx]', () => {
    const bad = sources.flatMap((f) => codeLines(f).filter(({ text }) => /text-\[\d+(\.\d+)?px\]/.test(text)).map(({ line }) => `${rel(f)}:${line}`))
    expect(bad).toEqual([])
  })

  it('金额三档：支付大额 3xl、结算与详情合计 2xl、手机底栏 xl', () => {
    expect(read('app/pages/pay/[sn].vue')).toMatch(/text-3xl[^"]*"[^>]*>\s*\{\{ formatYuan\(detail\.price\) \}\}/)
    expect(read('app/pages/checkout.vue')).toMatch(/text-2xl font-semibold text-\(--lr-accent-text\)">\s*\{\{ formatYuan\(data\.priceDetailDTO\.flowPrice\)/)
    expect(read('app/pages/checkout.vue')).toMatch(/ml-1 text-xl font-semibold text-\(--lr-accent-text\)">\{\{ formatYuan/)
  })
})

describe('文案：分隔点只许出现在注释里', () => {
  it('模板与字符串里没有「·」', () => {
    const bad = sources.flatMap((f) => codeLines(f).filter(({ text }) => text.includes('·')).map(({ line }) => `${rel(f)}:${line}`))
    expect(bad).toEqual([])
  })
})

describe('容器宽度阶：同类页同一个版心', () => {
  const widths: Array<[string, string, string[]]> = [
    ['窄流程 max-w-xl', 'max-w-xl', ['app/pages/pay/[sn].vue', 'app/pages/pay/result.vue']],
    ['阅读 max-w-3xl', 'max-w-3xl', ['app/pages/help/index.vue', 'app/pages/help/devices.vue']],
    ['结算 max-w-5xl', 'max-w-5xl', ['app/pages/checkout.vue']],
  ]
  for (const [name, cls, files] of widths) {
    it(`${name}`, () => {
      for (const f of files) expect(read(f), f).toMatch(new RegExp(`<UContainer[^>]*class="[^"]*\\b${cls}\\b`))
    })
  }

  it('帮助首页的搜索头与正文同宽，不再头窄身宽', () => {
    const src = read('app/pages/help/index.vue')
    expect([...src.matchAll(/<UContainer[^>]*class="([^"]*)"/g)].map((m) => m[1]).every((c) => /\bmax-w-3xl\b/.test(c!))).toBe(true)
  })

  it('登录：PC 左品牌右表单，手机只见表单；卡不自带宽度', () => {
    const src = read('app/pages/login.vue')
    expect(src).toMatch(/<UContainer[^>]*class="[^"]*\bpy-6\b/)
    expect(src).not.toMatch(/<UContainer[^>]*class="[^"]*\bmax-w-xl\b/)
    expect(src).toMatch(/lg:grid-cols-\[minmax\(0,1fr\)_420px\]/)
    expect(src).toMatch(/hidden lg:flex[\s\S]*bg-\(--lr-ink\)/)
    expect(src).toContain('/brand/liroam-horizontal-reverse.svg')
    expect(src).toContain('出境上网，出发前备好')
    expect(src).toContain('登录轻游')
    expect(src).toContain('验证码登录')
    expect(src).toContain('密码登录')
    expect(src).toContain('smsLogin')
    expect(src).toContain('passwordLogin')
    expect(src).toContain('SliderVerify')
    expect(src).not.toMatch(/<UCard[^>]*max-w-/)
  })
})

describe('反馈：出错有去处', () => {
  it.each(['app/pages/checkout.vue', 'app/pages/pay/[sn].vue'])('%s 的错误提示带操作', (f) => {
    expect(read(f)).toMatch(/<UAlert v-if="error"[^>]*:actions=/)
  })
})

describe('搜索只有一份实现', () => {
  it('页面里不直接写 UInputMenu，首页与 /esim 都用 DestinationSearch', () => {
    const direct = walk(join(appDir, 'pages')).filter((f) => read(rel(f)).includes('UInputMenu')).map(rel)
    expect(direct).toEqual([])
    expect(read('app/pages/index.vue')).toContain('<DestinationSearch')
    expect(read('app/pages/esim/index.vue')).toContain('<DestinationSearch')
  })
})

describe('自动导入：utils 与 composables 的导出不重名', () => {
  it('同名导出会让其中一个悄悄劫持另一个（1-B 的 PlanOption 就出过）', () => {
    const owners = new Map<string, string[]>()
    for (const dir of ['app/utils', 'app/composables']) {
      for (const f of readdirSync(join(root, dir)).filter((n) => n.endsWith('.ts'))) {
        const src = read(`${dir}/${f}`)
        const names = [
          ...[...src.matchAll(/^export\s+(?:default\s+)?(?:async\s+)?(?:const|let|function\*?|class|interface|type|enum)\s+([\w$]+)/gm)].map((m) => m[1]!),
          ...[...src.matchAll(/^export\s*\{([^}]*)\}/gm)].flatMap((m) => m[1]!.split(',').map((s) => s.trim().split(/\s+as\s+/).pop()!).filter(Boolean)),
        ]
        for (const n of names) owners.set(n, [...(owners.get(n) ?? []), `${dir}/${f}`])
      }
    }
    const dup = [...owners].filter(([, files]) => files.length > 1).map(([n, files]) => `${n}: ${files.join(', ')}`)
    expect(dup).toEqual([])
  })
})
