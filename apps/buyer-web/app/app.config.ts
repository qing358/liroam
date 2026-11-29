export default defineAppConfig({
  ui: {
    // 主色实际取 main.css 里的 --ui-primary（品牌令牌）；这里只决定 Nuxt UI 生成的辅助色阶
    colors: { primary: 'teal', neutral: 'slate' },
    // 块级直角：覆盖组件默认 rounded-*，避免只降 --ui-radius 仍被 slot 类撑出圆角
    button: {
      slots: {
        base: 'rounded-none',
      },
    },
    input: {
      slots: {
        root: 'rounded-none',
        base: 'rounded-none',
      },
    },
    textarea: {
      slots: {
        root: 'rounded-none',
        base: 'rounded-none',
      },
    },
    card: {
      slots: {
        root: 'rounded-none',
        header: 'rounded-none',
        body: 'rounded-none',
        footer: 'rounded-none',
      },
    },
    badge: {
      slots: {
        base: 'rounded-none',
      },
    },
    select: {
      slots: {
        base: 'rounded-none',
      },
    },
    selectMenu: {
      slots: {
        base: 'rounded-none',
        content: 'rounded-none',
      },
    },
    pinInput: {
      slots: {
        base: 'rounded-none',
      },
    },
    inputNumber: {
      slots: {
        base: 'rounded-none',
      },
    },
    alert: {
      slots: {
        root: 'rounded-none',
      },
    },
    empty: {
      slots: {
        root: 'rounded-none',
      },
    },
    skeleton: {
      base: 'rounded-none',
    },
    modal: {
      slots: {
        content: 'rounded-none',
      },
    },
    drawer: {
      slots: {
        content: 'rounded-none',
      },
    },
  },
})
