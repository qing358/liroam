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

describe('设计稿对齐守卫：顶栏、首页搜索热门 tag 与无纵向滚动、/esim 双层筛选', () => {
  it('顶栏：主导航菜单紧贴品牌 Logo 在 #left 插槽靠左排列，右侧未登录按钮文案为「登录 / 注册」', () => {
    const layout = read('app/layouts/default.vue')
    const headerBlock = layout.slice(layout.indexOf('<UHeader'), layout.indexOf('</UHeader>'))
    const leftStart = headerBlock.indexOf('<template #left>')
    const leftEnd = headerBlock.indexOf('</template>', leftStart)
    expect(leftStart).toBeGreaterThan(-1)
    const leftSlot = headerBlock.slice(leftStart, leftEnd)
    expect(leftSlot).toContain('liroam-horizontal-ink.svg')
    expect(leftSlot).toContain('<UNavigationMenu')
    expect(leftSlot.indexOf('liroam-horizontal-ink.svg')).toBeLessThan(leftSlot.indexOf('<UNavigationMenu'))
    expect(headerBlock).toContain('label="登录 / 注册"')
    expect(headerBlock).not.toMatch(/label="登录"\s*\/>/)
  })

  it('全站搜索框（首页、/esim、/help）：统一紧凑高度（移动 38px / 桌面 40px，约原 60px 的 2/3），不用 xl 大尺寸控件', () => {
    const home = read('app/pages/index.vue')
    const searchComp = read('app/components/DestinationSearch.vue')
    const help = read('app/pages/help/index.vue')
    const css = read('app/assets/css/main.css')
    const designCss = read('design/styles.css')
    expect(home).toContain('热门：')
    expect(home).toContain('lr-hot')
    expect(home).toContain('lr-hot-tag')
    expect(home).not.toContain('border-inverted')
    expect(home).not.toContain('hover:bg-inverted')
    expect(help).toContain('class="lr-search"')
    expect(searchComp).not.toContain('size="xl"')
    expect(help).not.toContain('size="xl"')
    expect(css).toMatch(/\.lr-search\s*\{[^}]*height:\s*2\.375rem/)
    expect(css).toMatch(/@media\s*\(min-width:\s*1024px\)\s*\{\s*\.lr-search\s*\{[^}]*height:\s*2\.5rem/)
    expect(designCss).toMatch(/\.search\s*\{[^}]*height:\s*38px/)
    expect(designCss).toMatch(/@media\s*\(min-width:\s*1024px\)\s*\{\s*\.search\s*\{\s*height:\s*40px/)
    expect(css).toMatch(/\.lr-hot\s*\{[^}]*margin-top:\s*0\.(?:75|875)rem/)
    expect(css).toMatch(/\.lr-hot-tag\s*\{[^}]*background:\s*color-mix\(in srgb,\s*white\s+12%,\s*var\(--lr-ink\)\)/)
    expect(css).toMatch(/\.lr-hot-tag:hover\s*\{[^}]*background:\s*color-mix\(in srgb,\s*white\s+\d+%,\s*var\(--lr-ink\)\)/)
  })

  it('首页热门目的地：大洲页签与封面网格不产生内层纵向滚动条', () => {
    const home = read('app/pages/index.vue')
    const floorSection = home.slice(home.indexOf('<UContainer class="space-y-10'), home.indexOf('暂时没有在售的目的地'))
    expect(floorSection).not.toMatch(/\boverflow-y-(auto|scroll)\b/)
    expect(floorSection).not.toMatch(/\bmax-h-/)
    // 横向滚动容器须显式关闭纵向溢出并留出底线像素，防止 CSS 将 overflow-y 计算为 auto 产生 1px 纵向滚动条
    for (const m of floorSection.matchAll(/class="([^"]*\boverflow-x-auto\b[^"]*)"/g)) {
      expect(m[1]).toContain('overflow-y-hidden')
    }
  })

  it('/esim：双层筛选（第一层块状切换 lr-seg + 第二层边框选中态 lr-chip）与单国分洲/多国平铺结构', () => {
    const esim = read('app/pages/esim/index.vue')
    const css = read('app/assets/css/main.css')
    expect(esim).toContain('lr-seg')
    expect(esim).toContain('lr-chips')
    expect(esim).toContain('lr-chip')
    expect(esim).not.toContain('groups.length > 1')
    expect(css).toMatch(/\.lr-seg\s*\{[^}]*background:\s*color-mix\(in srgb,\s*var\(--lr-ink\)\s+7%,\s*white\)/)
    expect(css).toMatch(/\.lr-chip\.is-active\s*\{[^}]*border-color:\s*var\(--lr-primary\)/)
    expect(css).toMatch(/\.lr-chip\.is-active\s*\{[^}]*background:\s*var\(--lr-mist\)/)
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
