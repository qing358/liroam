// 目的地页右栏链接：问题与手机检查入口的唯一来源。目标只用固定 id 的帮助分类页（迁移建好，文章是运营数据，不写文章 id）
import { HELP_CATEGORY, categoryPath } from '~/services/help'

export const DESTINATION_FAQ = [
  { question: '什么时候安装最合适？', to: categoryPath(HELP_CATEGORY.install) },
  { question: '流量用完了怎么办？', to: categoryPath(HELP_CATEGORY.usage) },
  { question: '可以和国内手机号同时使用吗？', to: categoryPath(HELP_CATEGORY.roaming) },
]

export const DEVICE_CHECK = { label: '查看我的手机是否支持 eSIM', to: categoryPath(HELP_CATEGORY.devices) }
