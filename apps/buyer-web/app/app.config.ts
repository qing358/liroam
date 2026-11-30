export default defineAppConfig({
  ui: {
    // 主色实际取 main.css 里的 --ui-primary（品牌令牌）；这里只决定 Nuxt UI 生成的辅助色阶
    colors: { primary: 'teal', neutral: 'slate' },
    // 块级直角：覆盖组件默认 rounded-*，避免只降 --ui-radius 仍被 slot 类撑出圆角；
    // 提示类小件（badge、alert、toast、tooltip）取 main.css 的 --lr-radius-tip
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
    // 字号档自带 rounded-*，会盖过 slots.base，所以每档都写
    badge: {
      slots: {
        base: 'rounded-(--lr-radius-tip)',
      },
      variants: {
        size: {
          xs: { base: 'rounded-(--lr-radius-tip)' },
          sm: { base: 'rounded-(--lr-radius-tip)' },
          md: { base: 'rounded-(--lr-radius-tip)' },
          lg: { base: 'rounded-(--lr-radius-tip)' },
          xl: { base: 'rounded-(--lr-radius-tip)' },
        },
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
        root: 'rounded-(--lr-radius-tip)',
      },
    },
    toast: {
      slots: {
        root: 'rounded-(--lr-radius-tip)',
      },
    },
    tooltip: {
      slots: {
        content: 'rounded-(--lr-radius-tip)',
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
