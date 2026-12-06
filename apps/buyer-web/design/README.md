# 新买家站设计稿（WS8）

状态：**已冻结（2026-11-28 协调者审阅通过）**。WS11～WS13 以本目录为准；之后只接受实现时提出的具体问题，改稿在本目录改旧文件，不另开版本。

## 怎么看

浏览器打开 `index.html`：每页左侧手机（390 宽）、右侧 PC（1280 宽，缩放 75%）。`pages/*.html` 是同一份响应式页面，断点用真实媒体查询（与 Tailwind / Nuxt UI 默认一致：`md` 768、`lg` 1024），可以直接拖窗口看过渡。截图在 store `media/p9/ws8-design/`（`NN-页名-m.png` / `-pc.png`）。

- 颜色只引用品牌令牌 `shop/lilishop-ui/brand/theme.css` 的 `--lr-*`；中性色（正文二三级、分隔线、浅底）由夜航墨与白混合得到，不写色值。状态色不用红绿：进行中用漫游青，需注意用日出橙文字版，结束用中性灰。
- 字体：系统字体栈，PingFang SC / Noto Sans SC 优先，数字等宽；不从远程字体服务加载。
- 图标：`kit.js` 里是示意线稿，实现用 lucide 同名图标（`@iconify-json/lucide` 本地打包）。
- 目的地用两字母代码圆标（区域与全球用夜航墨底、日光黄字），不用旗帜图与 emoji。封面是例外（第二轮改为无字品牌图案）：`public/decorate/goods-*.svg` 由 `logo/tools/assets.py` 生成，不含任何文字，经 `app/utils/destination-cover.ts` 映射（精确国家码、区域规则、大洲兜底，最后才是 placeholder）；首页 hero 右侧用 `banner-1.svg`，楼层竖幅用 `floor-banner.svg`。封面替代圆标、缩略图与名称的三重标记，有封面的地方不再同时出现圆标。
- 橙色虚线框与小字为设计标注，只说明数据来源与分支，不进实现。

## 信息架构与路由

手机：底部四个标签「选卡 / 我的卡 / 帮助 / 我的」，下单与详情页换成顶部返回栏，并在底部固定操作条。PC：顶栏「选目的地 / 我的卡 / 订单 / 帮助中心」加右侧账户，底部深色页脚（简介加四列链接：选购指南、开卡与使用、续费与加包、售后服务，链接只指向 `/esim`、`/cards`、`/orders` 和帮助分类，来源 `app/utils/footer.ts`）。

| 稿 | 页面 | 路由 | 渲染 | 主要数据 |
|----|------|------|------|----------|
| 01 | 首页 | `/` | SSR + 短时缓存 | K3 目的地列表（`hot`、`kind`、`fromPriceFen`） |
| 02 | 全部目的地与搜索 | `/esim` | SSR | 全量列表与首页同一份（联想与浏览共用，`utils/destination-suggest.ts`）；K3 `?q=`（中文、拼音、英文别名；搜国家同时列出覆盖它的多国套餐）；格子复用首页 `DestinationTile`（国家封面在上，多国与全球封面在左）；`continent`、`tab`、`q` 在 URL query，键名与 `utils/home-floors.ts` 的「全部目的地」入口一致 |
| 03 | 目的地页 | `/esim/[code]` | SSR + 短时缓存 | K3 `destinations/{code}/plans`；筛选（形态、天数、流量、特性）与排序只存在 URL query（`?form=esim&days=7&sort=price`），解析、过滤、排序、往返全在 `app/utils/plan-filter.ts`，首屏按条件渲染 |
| 04 | 套餐详情 | `/esim/[code]/[skuId]` | SSR | K3 套餐字段（同目的地同形态的规格切换取同一份）+ 使用区域说明接口；左封面右购买框，下方套餐说明 / 使用须知 / 售后三个分区（PC 页签，手机手风琴），购买前确认提示条并入购买框一行字 |
| 05 | 登录 | `/login` | 客户端 | buyer-api 短信或邮箱验证码 / 密码（手机号、邮箱或用户名）登录；微信内授权登录由开关打开 |
| 06 | 确认订单 | `/checkout` | 客户端 | 立即购买 + 数量；实名须知（`kycRequired`）；地址（实体卡）；按终端列支付方式 |
| 07 | 支付 | `/pay/[sn]` | 客户端 | 壳收银台；PC 微信扫码、手机从支付应用返回的等待态，轮询支付状态 |
| 08 | 支付结果 | `/pay/result` | 客户端 | 轮询 `/buyer/liroam/cards` 交码进度 |
| 09 | 我的卡 | `/cards` | 客户端 | 卡投影列表（卡名取展示名）、到期提醒（notifications）；使用中 / 待安装 / 配送中 / 已结束，页签带数量；低流量与到期合成一条预警 |
| 10 | 卡详情与安装 | `/cards/[id]` | 客户端 | 二维码与 SM-DP+ / 激活码、iPhone / 安卓分步、用量、套餐记录；实名、物流、软卡写卡按卡型替换安装区 |
| 11 | 加包 | `/cards/[id]/topup` | 客户端 | 只列这张卡可用的加包 SKU（选卡意图） |
| 12 | 申请退款与进度 | `/cards/[id]/refund` | 客户端 | 整卡或单个加包；状态含「退款中」（K6）；渠道卡不出整卡退款 |
| 13 | 我的订单 | `/orders` | 客户端 | buyer-api 订单；页签带数量并写在地址；取消订单先确认 |
| 14 | 订单详情 | `/orders/[sn]` | 客户端 | 订单 + 卡区块（K4 `cards?orderSn=`） |
| 15 | 帮助中心 | `/help` | SSR | 壳文章分类与文章；客服方式为运营配置 |
| 16 | 设备兼容 | `/help/devices` | SSR | 壳文章（机型清单由运营维护） |
| 17 | 帮助文章 | `/help/[id]` | SSR | 壳文章 |
| 18 | 我的 | `/account` | 客户端 | 只有手机用：计数加菜单列表；PC（768 起）直接进 `/cards`。我的佣金只对分销员显示；不含消息面板 |
| 19 | 认领渠道订单 | `/account/claim` | 客户端 | 渠道认领接口 |
| 20 | 我的佣金 | `/account/commission` | 客户端 | 佣金台账、提现申请与记录、推广链接 |
| 21 | 空态、异常与抽屉 | — | — | 无卡、搜不到、404、功能未开放（K1）、网络异常、加载骨架、筛选抽屉 |

不做的入口：购物车、店铺、优惠券、秒杀、积分、评价、收藏、足迹、礼品卡（集成方案 §2.5）。

## 首页（稿 01）

实现 `app/pages/index.vue`。hero：一行 h1、搜索（`UInputMenu` 联想，纯函数 `app/utils/destination-suggest.ts`，只在已加载的目的地里匹配，回车仍去 `/esim?q=`）、热门词、手机是否支持 eSIM 的入口；右侧 `banner-1.svg` 无字图案，高约 320px。楼层：大洲页签条（热门、有在售国家的洲、多国与全球，就地切换不跳页，页签与楼层内容由 `app/utils/home-floors.ts` 出，洲分组沿用目的地列表的 `continentGroups`），PC 左竖幅 `floor-banner.svg` 加右侧 4 列封面格，最多 8 格，格数随数据，不留空格框；手机无竖幅，2 列。格 = 封面（4:3）、名称、起价，不再叠圆标与缩略图（`DestinationTile` 的 `cover` 与 `row` 两种排法，`row` 用于多国与全球与 `/esim`）。多国与全球一排 3 宽格，副文写覆盖数或款数，起价另放右侧，不拼分隔点。页底信任条三条单行（发码、退款、客服）。不做三步用上与卖点块。

## 用户中心外壳

`/cards`、`/orders`、`/account/*` 在 PC（768 起）共用左菜单加右内容的外壳（稿 09、10、13、14、19、20 已带外壳；`kit.js` 的 `data-shell` 注入），URL 不变。壳是 `app/components/AccountShell.vue`，放在 `layouts/default.vue` 里，页面用 `definePageMeta({ middleware: 'auth', account: true, accountTitle: '标题' })` 入壳；菜单项与高亮来自 `app/utils/account-nav.ts`（手机 `/account` 列表同源）。手机不显示左菜单，也不做抽屉。流程页（加包、退款、结算、支付、登录）不入壳。入壳页的内容容器是 `app/components/AccountPanel.vue`（手机留页边距，PC 贴右侧面板），页面不再自带 `UContainer` 与 PC 标题，手机仍用 `BackBar`。

## 反馈与过渡

顶部导航进度条（品牌主色，2px，`NuxtLoadingIndicator`）；页面切换只做 120ms 淡入，减少动效偏好下关闭。页面模板必须单根。

## 页面规格（字号阶、容器宽度、反馈）

实现在各页面的 Tailwind 类里，`test/unit/page-spec.test.ts` 守着；设计稿用 `styles.css` 的同名阶（`.price-xl|lg|md`、`.container-narrow|read|flow`）。

- 字号阶：只用 Tailwind 阶，不写任意像素（`text-[26px]` 一类）。页面标题手机 `text-xl`、PC `text-2xl`；首页与帮助首页 hero 标题 `text-3xl md:text-4xl`；金额三档：单独大额（支付、详情主价）`text-3xl`，合计 `text-2xl`，手机底栏 `text-xl`。
- 容器宽度阶：窄流程 `max-w-xl`（支付、支付结果）；登录为默认版心 + PC 左品牌右表单（稿 05，表单列 420px）；阅读 `max-w-3xl`（帮助首页的搜索头与正文同宽、设备兼容）；结算 `max-w-5xl`；其余页默认全宽。同类页同一版心，页间切换不跳。
- 反馈：可点的行与块带 `lr-press` 加 hover 底色（帮助话题块、文章链接行、文章页左菜单）；结算与支付出错的提示条带去处按钮（返回选卡、查看订单）；提交按钮用 `loading`，不另加遮罩。
- 文案：界面字符串里不用「·」，列项用逗号，状态拆行（支付页的订单号与倒计时各占一行）。
- 帮助首页话题块的图标是 lucide（`app/services/help.ts` 的 `TOPIC_LOOK`，运营新加的分类用 `book-open`），随图标包扫描 `.ts` 一并打包。
- 登录稿 05：**已实现分栏**（`app/pages/login.vue`）：PC（≥1024）左品牌区 + 右表单卡；手机只显示表单；验证码登录自动识别手机号或邮箱分流短信与邮件验证码，密码登录支持手机号、邮箱或用户名。
- 账号与安全（`app/pages/account/security.vue`）与交码邮件提示：展示手机号与电子邮箱绑定状态，支持滑块校验后发送 6 位验证码绑定或换绑手机号与电子邮箱；`/pay/result` 与 `/cards/[id]` 交码展示区按邮箱绑定状态提示二维码同步发至邮箱或引导绑定。页脚默认对接已过审 ICP 备案号 `鲁ICP备2026053558号-2`（链向 `https://beian.miit.gov.cn/`，支持 `NUXT_PUBLIC_ICP` 覆盖）。

## 组件对应（Nuxt UI 4）

| 设计稿 | Nuxt UI |
|--------|---------|
| 页头、标签栏、页脚 | `UHeader`、自写标签栏（固定底部）、自写页脚（`layouts/default.vue`） |
| 目的地搜索与联想 | `UInputMenu`（服务端搜索） |
| 天数分段、tabs | `UTabs` |
| 目的地页筛选 | PC 左栏 `UCheckbox`（`PlanFilterPanel`，≥1024 常驻）；手机顶部筛选按钮加 `UDrawer`（选项即时写进 URL，按钮写剩余款数）；排序 PC 是排序条、手机是 `USelect`；已选条件是可清除的小块 |
| 套餐卡片、目的地块、卡片 | `UCard` + 自有组件 `PlanCard`、`DestinationTile`、`SimCard` |
| 套餐详情的规格切换、说明分区 | 自有组件 `PlanSwitcher`（链接组）、`PlanSections`（页签加手风琴，内容全在 HTML 里，只靠样式显隐） |
| 状态徽标、标签 | `UBadge` |
| 剩余量 | `UProgress` |
| 安装步骤、退款 / 交码进度 | `UStepper` 或 `UTimeline` |
| 表单 | `UForm` + zod、`UInput`、`UPinInput`（验证码）、`UInputNumber`（数量）、`URadioGroup` |
| 提示条 | `UAlert` |
| 骨架 | `USkeleton` |

主题：`app.config.ts` 的 `ui.colors.primary` 指向由令牌生成的色阶；`main.css` 把 `--ui-primary` 设为 `var(--lr-primary)`、`--ui-text` 设为 `var(--lr-ink)`，只开浅色模式。半径阶梯（`main.css` 与 `design/styles.css` 各一份同值）：`--lr-radius-block: 0` 用于块、面板、输入、按钮（`--ui-radius` 与 Tailwind 半径都指向它）；`--lr-radius-tip: 4px` 只给提示类小件：徽标、提示条、toast、tooltip、状态标签。搜索/分段/筛选不做胶囊；仅状态圆点与 DestinationCode 保持圆形。

## 对标（只借结构，不搬素材）

Airalo：首页一个搜索框、本地 / 多国 / 全球分区、套餐卡片只写流量 · 天数 · 价格、「我的 eSIM」剩余量加加包。Holafly：按天数挑套餐、详情页把覆盖与常见问题写全。Saily：手机优先、步骤少、买完直接引导安装。文案、图片、图标、配色均为本站自有。

## 审阅清单

- [ ] 页面清单与路由覆盖集成方案 §2.4 全部页面
- [ ] 手机与 PC 两套断点每页可看
- [ ] 买家可见处没有供应商名，价格只出自壳 SKU 价
- [ ] 文案与 store `docs/brand-copy.md`「新买家站」一节一致
- [ ] 颜色只引用 `--lr-*` 令牌
