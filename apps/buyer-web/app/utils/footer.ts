// 页脚：简介 + 四列链接（设计稿 01）。帮助类链接走 categoryPath，只链静态页，不写文章 id
import { HELP_CATEGORY, categoryPath } from '~/services/help'

export interface FooterLink {
  label: string
  to: string
}

export interface FooterColumn {
  title: string
  links: FooterLink[]
}

export const FOOTER_INTRO = '按目的地选购出境旅行通信卡，eSIM 付款后在线发码，每张卡用量随时可查。'

export const FOOTER_COLUMNS: FooterColumn[] = [
  {
    title: '选购指南',
    links: [
      { label: '选目的地', to: '/esim' },
      { label: '设备兼容', to: categoryPath(HELP_CATEGORY.devices) },
      { label: '常见问题', to: categoryPath(HELP_CATEGORY.faq) },
    ],
  },
  {
    title: '开卡与使用',
    links: [
      { label: '安装与开卡', to: categoryPath(HELP_CATEGORY.install) },
      { label: '境外上网设置', to: categoryPath(HELP_CATEGORY.roaming) },
    ],
  },
  {
    title: '续费与加包',
    links: [
      { label: '用量与加包', to: categoryPath(HELP_CATEGORY.usage) },
      { label: '我的卡', to: '/cards' },
    ],
  },
  {
    title: '售后服务',
    links: [
      { label: '退款与售后', to: categoryPath(HELP_CATEGORY.refund) },
      { label: '渠道订单认领', to: categoryPath(HELP_CATEGORY.channel) },
      { label: '我的订单', to: '/orders' },
    ],
  },
]
