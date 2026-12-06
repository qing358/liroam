# BRIEF（短基线）

> 产品意图草稿见 `docs/project.md`。选型与边界拍板后，把稳定口径收敛进本文件，并保持短小。

## 文档地图

| 文档 | 用途 |
|------|------|
| `project.md` | 立项草稿 / 功能意向 |
| `upstream.md` | 上游 Lilishop 来源、版本、改动清单、已知上游问题与升级方法 |
| `launch-checklist.md` | 首次上生产前逐项核对（P4 门禁） |
| `ops-runbook.md` | 值班：告警分级与逐码处置、供应商故障、备份恢复、数据密钥轮换、新渠道接入、演练记录（拉卡拉与多通道支付专项见 `runbooks/lakala-payment.md`） |
| `../README.md` | 目录、本机一键启停、端口、演示数据、密钥变量名、测试命令 |
| `../logo/README.md` | 品牌标识规范：图形标与组合标、色值、字体授权、安全区、禁用示例；源文件与导出在 `logo/` |
| `../AGENTS.md` | Agent 强制约束 |
| Cursor Project `preferences.md` | 跨项目开发偏好 |

## 工程基线（P0 已落地）

- 单仓：`shop/` 为 Lilishop v5.0.6（后端 + 前端 subtree，docker 仓摘取文件），`modules/` 为自研 Maven 模块（P1 起）。
- 栈：Java 21 / Spring Boot 4 / MyBatis-Plus；MySQL 8.0.30、Redis 7.0.4（本机专用 compose，端口唯一登记 `deploy/ports.env`，39xxx 段）。
- 验证：`node scripts/dev.mjs health`；测试见 README「测试」，CI 为 `.github/workflows/ci.yml`。

## 领域骨架（P1 已落地）

- 仓根 `pom.xml` 聚合 `shop/lilishop` 与 `modules/`；模块清单与存储口径见 `modules/README.md`。
- 履约触发：支付事务内同步监听 `OrderPaidEvent` 只幂等落 `lr_fulfillment_line`（失败一律 `ServiceException`，保证余额支付退款）＋ manager-api 每分钟补偿扫描；不用壳 Redis 队列。
- 卡资产只经 `FulfillmentEntry.accept` 写入；SKU 上架锁、卡属主只写一次、卡不换供应商由 DB 触发器兜底。
- 供应商只经 `SupplierAdapter` + 能力声明接入，过 `SupplierAdapterContractTest`；生产 profile 装到 `@Simulated` 实现即启动失败。架构规则在 `modules/liroam-architecture-tests`。
- 供应商后台（P8 B1）：「商品 › 旅行卡配置 › 供应商」（`/manager/liroam/suppliers`，`SupplierAdmin` 唯一写入口）新增、改名称 / 限流 / 对接人 / 结算备注、启停与可否上架（启用须适配器已装配；停用一并关上架；关了即该供应商 SKU 不能上架、不能下单）、切换适配器（须输入供应商代号确认）；每次改动写 `lr_audit_log`（`SUPPLIER_CREATE / PROFILE / STATUS / ADAPTER_SWITCH`）。适配器下拉只列本进程已装配的 `SupplierAdapter` Bean，`@Simulated` 实现只在 dev / test profile 列出。新增的供应商停用、不开放上架。

## Demo 竖切（P2 已落地，mock 上游）

- 模块：`liroam-supplier-mock`（两种形状模拟供应商，只 dev/test）、`liroam-pricing`（资费导入、使用区域、汇率、成本/售价版本、调价建议、订单行快照）、`liroam-fulfillment` worker（拆卡、指令、限流、池卡、交码、轮询、卡投影）、`liroam-refund`（退款最小闭环）。
- 买家可见串不透出供应商：卡名只取卡投影 `CardView.displayName`（「日本 eSIM 7 天 5GB」= 使用区域 + 形态 + 首购套餐规格；`productName` 是上游资源码，只给后台）；使用区域说明里资费原文的资源码、供应商名由 `UsageRegionDescriber` 统一清洗（资源码 →「本卡」，供应商 →「本站」），详情、下单快照、老 PC 同一份。
- 壳挂接：H2 下单校验与快照、H5 交码后无物流发货、H7 售价写回，登记在 `upstream.md`。旅行卡只走普通订单（`NORMAL`）：前端加购用 `BUY_NOW`/购物车，后端拒绝核销型虚拟订单。
- 演示：`node scripts/dev.mjs demo` 建两家供应商目录与 SKU（README「演示数据」）；上线前必做项见 `launch-checklist.md`。

## 真供应商（P3 已落地）

- `liroam-supplier-quadcell`：按 Open API v1.3.3 实现 `SupplierAdapter`（池卡开订阅 / 查档 / 加包 / 停复机 / 终止；无回调、无幂等键、无交码接口，交码走导入或人工）。只有配了 `LIROAM_SUPPLIER_QUADCELL_APIKEY` 才装配；供应商把 `lr_supplier.adapter_key` 设为 `quadcell` 即切换，履约链路不变。
- 验证：契约套件 + 按文档报文回放的 HTTP 桩（无密钥可跑）；真沙箱测试有密钥才跑。接入参数与待供应商确认项见 README「供应商接入」。

## 主路径全卡型（P4 已落地，mock 上游）

- 卡型：纯流量 / 语音短信（投影出分钟、条数，无能力为空）/ 实名（`KycGateMode` NONE·PROMPT·BLOCK_DELIVERY；买家自报或后台核验后自动交付）/ 实体卡（后台录物流 = SHIPMENT 交码，同一 `CredentialDelivered`）。含号码 SKU 受全局开关 `sell.numbered_sku_enabled` 控制（默认关）。
- 壳发货分流 `ShellShipping`：纯 eSIM/软卡 → 无物流发货；实体卡同一运单 → 壳 `WHOLE` 发货；多运单按开关 `shipping.multi_waybill_mode`（默认 MANUAL 转人工，SPLIT 按运单分包发货）；缺物流、含非旅行卡商品 → 人工待办。
- 后台「商品 › 旅行卡配置」（接口 `/manager/liroam/catalog`）分三页：「旅行卡上架」（上架向导 + SKU 绑定、售价、实名/号码闸、上下架）、「套餐模板与映射」、「卡产品与资费」（卡产品含号码 / 开卖软卡 + 资费表导入与使用区域）；绑定形状由映射推导，形态须与壳商品类型一致。
- 旅行卡上架向导（「旅行卡上架」页首个 Tab，`/manager/liroam/catalog/listing`）：一个壳商品 = 卡产品 ×（单国使用区域 `regionId` 或跨国/全球区域组 `regionGroupId`）× 形态，每个所选套餐映射一个 SKU 规格。选供应商 → 卡产品与形态 → 使用区域或区域组（当前生效资费表）→ 套餐与售价 → 标题、分类、图文、运费模板（实体卡必填）→ 保存；一次提交在同一事务里以自营店身份（`SelfStoreOperator`，店 id 只在配置 `listing.self_store_id`）建壳商品与 SKU、写 `lr_sku_binding`、激活手动售价版本，可选立即上架，任一步失败整单回滚；同一 `requestKey` 重复提交返回首次结果（`lr_listing_request`）。首购与加包分开上架；同一套餐同一形态只能有一个商品。自营商品须免审（壳商品设置），否则拒绝保存。平台商品列表里自营店商品的「编辑」跳该页「SKU 绑定」。
- 生产基线：运营告警 `/manager/liroam/ops/alerts`（各模块 `OpsAlertSource`，阈值 `alert.*`，worker 进程每 5 分钟 WARN 日志）；版本迁移只增不改（`AdditiveMigrationsTest`）；`dev.mjs backup` / `restore-drill`。支付不改壳：本机余额支付，真沙箱待商户号（上线清单）。

## 渠道（P5 已落地，mock 渠道）

- `liroam-channel`：渠道只经 `ChannelAdapter`（拉单 / 回传 / 日对账单）接入，`lr_channel.adapter_key` 选实现；渠道单走唯一履约入口（CHANNEL 行，不建壳订单），交码后回传渠道，`CHANNEL_DAILY` 日对账；买家凭订单号 + 绑定手机号认领到「我的卡」。后台「订单 › 外部渠道」。
- `liroam-channel-jd`：现只有模拟适配器 `mock-jd`（dev/test）；`node scripts/dev.mjs demo` 建渠道 `JD` 与一条 SKU 映射。真开放平台适配器待资质、AppKey/Secret 与 SKU 映射表。渠道退款 / 取消（§9.4）未做；买家不能在本站对渠道卡整卡申请退款（「我的卡」不出按钮、接口拒绝），在本站买的加包照常可退。

## 运营闭环（P5 已落地，mock 渠道 / 假支付对账单）

- `liroam-commission`：佣金策略版本化（`PAID_RATE` 实付抽成 / `FLOOR_DIFF` 底价差价 / `NONE`；SKU > 代理等级 > 全局；两级分成、T+N 结算、提现是否审批），比例只在后台配置。自建台账 `lr_commission_entry`（不用壳分销商品），分销员与订单归属只读壳 `li_distribution` / `li_order.distribution_id`（H9）。交码后计提（按交付时刻生效的策略版本；交付时还没有生效策略的行不回补），到期转可提现；退款按比例冲回（已结算可为负，后续抵扣）；提现 = 申请 → 审批 → 线下打款登记凭证。买家「我的佣金」、后台「运营 › 分销管理 › 佣金策略 / 佣金与提现」。
- 退款原路退回（K6）：退款单批准且卡动作落定 → 「退款中」（`REFUNDING`），shell-bridge `ShellOriginalRefunds` 按退款单建壳售后单并调壳支付插件按原支付方式退款（幂等键 = 退款单号，单号 `LRF<id>`）；余额 / 支付宝同步出结果，微信等回调；到账即卡收尾 + 佣金冲正 → DONE。失败、无订单实付快照或提交后无结果 → 人工待办 `REFUND_FAILED` + 告警，不自动重试；运营核对支付平台后「重试原路退款」或手工退款后「确认已退」（兜底）。买家 `GET /buyer/liroam/refunds`（`cardId` 可选，不传为本人全部） 查进度。本期不做真实退款：本机验余额全链，支付宝 / 微信只有验签单测。
- `liroam-ops`：卡到期站内提醒（阈值 `notify.expiry_remind_before`，买家「我的卡」顶部提示；短信端口 `MemberSms` 未接，开关默认关）；日对账共用 `lr_recon_run` / `lr_recon_diff`（支付日对账 = 上传支付渠道 CSV 对壳已支付订单，供应商日对账 = 上传账单对成功开卡/加包成本，渠道日对账见下节），差异可标已处理/忽略；按日经营报表；后台「统计 › 经营毛利」「财务 › 日对账」。真实对账单格式【待核实】。

## 卡型与履约扩展（P6 已落地，mock 上游 / mock 快递）

- 语音短信用量：SPI `PlanUsage` 带语音秒数、短信条数总量与已用；套餐「用完」= 所有有额度的维度都用尽；买家「我的卡」与后台台账出「已用 / 总量」。
- 实体卡物流轨迹：端口 `CourierTracking`（按 `logistics.tracking_source` 选来源，默认 `shell` = 壳物流插件快递鸟/快递100；`mock` 只 dev/test）；买家卡详情与后台台账看轨迹，查不到给「凭运单号到快递官网查」兜底。后台台账「发货设置」改多运单开关与轨迹来源。
- 纯软卡：资费表「纯软件卡 Profile」卡费解析为 SOFT；卡产品默认不卖软卡，运营在「卡产品与资费」按卡产品「开卖软卡」（资费表无软卡卡费不能开、有在售软卡 SKU 不能关）；资费表注明不支持软卡的区域拒绝建软卡 SKU；买家端交码弹窗出软卡写卡指引。
- 调价：后台「调价」页 = 调价报表（售价 / 最近成本 / 毛利率 / 最低毛利 / 待确认建议 + 当前汇率）、建议批量确认 / 驳回（逐条独立，部分失败列原因）、按涨跌幅或目标毛利率批量改价（先预览，执行同口径重算，任一 SKU 低于最低毛利整批拒绝）；有待确认建议即出告警 `REPRICE_PENDING`。调价开关默认仍 `MANUAL_CONFIRM`。

## 渠道放大与运维稳态（P7 已落地，mock 渠道）

- 新渠道 = 适配器模块 + `lr_channel` 行 + SKU 映射，渠道核心与履约零改动：`liroam-channel-mock` 提供模拟渠道基类与通用 dev 控制台，`liroam-channel-xhs`（`mock-xhs`，小红书报文形状【待核实】）按此接入，`demo` 建渠道 `XHS` 与映射 `XHS-SKU-1001`；真适配器待资质、密钥与报文样例。
- 运维：后台「运维 › 运维概览」看库容量（`alert.db_capacity_mb`，`DB_CAPACITY`）、各类积压、数据密钥版本分布并分批重加密；旧密钥版本数据清零后可下线（`DATA_KEY_STALE` / `DATA_KEY_UNREADABLE`）。值班与逐码处置见 `ops-runbook.md`，告警码缺条目构建失败（`RunbookCoverageTest`）。
- 运营看板（WS7）：管理端首页（`home_index`）与「统计 › 运营看板」是同一页 `views/liroam/ops/OpsDashboard.vue`。待交码 / 人工待办取「运维概览」积压（`PENDING_CREDENTIAL` / `MANUAL_TASKS`），告警取「运营告警」，经 `GET /manager/liroam/ops/dashboard`（`OpsDashboard`，不含金额，菜单授权只放行此接口）；今日订单行 / 实付 / 毛利与近 7 / 14 / 30 日经营趋势（柱实付、线毛利，G2 双轴）读 `GET /manager/liroam/reports/overview`，缺失日期前端补零，只对有「经营毛利」菜单的角色显示（无此授权时看板头改为三项待办数、趋势隐藏），后端按菜单授权拦截。版式为墨色看板头 + 趋势 / 告警（左）+ 待处理 / 快捷入口（右）；60 秒静默自动刷新，页面不可见暂停，头部开关可关。不加新指标、不改接口。
- 演练（本机 dev 栈）：供应商故障（mock 故障注入接口）、`backup` / `restore-drill`、`rotate-data-key` / `retire-data-key`（只动本机 `.env` 假密钥）；记录在 `ops-runbook.md`。

## 新买家站（P9，设计与选型已定，骨架已落地）

- 目录 `apps/buyer-web/`（不是 Maven 模块），端口 `LIROAM_BUYER_WEB_PORT`（39010，`deploy/ports.env`）。设计稿、信息架构与路由表在 `apps/buyer-web/design/`（`index.html` 手机 / PC 对照，`README.md` 页面清单与组件对应）；页面文案在 store `docs/brand-copy.md`「新买家站」一节。
- 选型（2026-11-28 核实 npm 当前版本、下载包读 LICENSE 原文）：

| 用途 | 选用 | 版本 | 许可 |
|------|------|------|------|
| 框架 | Nuxt（官方脚手架 `npm create nuxt@latest`，create-nuxt 4.1.0） | 4.7.0，Node `^22.22.3 \|\| ^24.15.0` | MIT |
| 组件库 | Nuxt UI（底层 Reka UI 2.12、Tailwind CSS 4.3、tailwind-variants、vaul-vue 抽屉） | 4.13.1 | 均 MIT（vaul-vue 包内缺许可证文件，读仓库 LICENSE 原文为 MIT） |
| 图标 | `@nuxt/icon` + 本地 `@iconify-json/lucide` | 2.6.3 / 1.2.x | MIT / ISC |
| 字体模块 | `@nuxt/fonts`（Nuxt UI 自带） | 1.2.1 | MIT |
| 站点地图 | `@nuxtjs/sitemap`（带 `nuxt-site-config` 5） | 9.2.0 | MIT |
| 帮助文章 HTML 解析与清洗 | `ultrahtml` | 1.7.0 | MIT |
| 测试 / lint / 表单校验 | `@nuxt/test-utils` + vitest、`@nuxt/eslint`、zod | 4.4.0 / 5.1.2、1.17.0、4.x | MIT（npm 声明） |

- 落选：Element Plus 2.14（MIT，四端在用，但以 PC 为主、缺手机交互）；Vant 4.10（MIT，只适合手机）；PrimeVue 5.0（LICENSE 改为 PrimeUI 商业许可，有营收 / 人数门槛并需许可证密钥，不并入）。
- 传递依赖（nuxt + @nuxt/ui + sitemap 全量安装后 license-checker 汇总）：MIT 553、ISC 20、Apache-2.0 19、BlueOak-1.0.0 11、BSD 10，其余为 0BSD / CC0；需留意的只有构建期工具：`lightningcss`（MPL-2.0，Tailwind / 字体模块的 CSS 编译器，不修改其源码即无额外义务，也不进浏览器产物）、`caniuse-lite`（CC-BY-4.0 数据）、`node-forge`（BSD-3-Clause 或 GPL-2.0 双许可，取 BSD，只在开发服务器 HTTPS 用）。新增依赖时复跑同一汇总。
- 渲染：首页、`/esim/**`、`/help/**` 服务端渲染 + 短时缓存（`routeRules` swr）；结算、支付、我的卡、订单、账户关 SSR 纯客户端。退路：目的地页构建时预渲染，整站静态部署。
- 骨架（WS9，计划 K7，并经多通道路由升级）：会话键只在 `app/utils/session.ts`（localStorage，服务端渲染不带登录态）；终端类型 PC / H5 / 微信内与壳 `clientType`（微信内按 `H5`）只在 `app/utils/terminal.ts`；可用支付方式（`WECHAT` / `ALIPAY` / `UNIONPAY` / `WALLET`）由 `GET /buyer/payment/cashier/tradeDetail` 按当前终端路由矩阵动态下发（C 端只呈现「微信支付 / 支付宝 / 云闪付 / 余额支付」，零底层收单机构字样），发起支付统一调 `POST /buyer/payment/cashier/launch` 按返回的动态 `action`（`qrcode` 扫码 / `redirect` 跳转 / `form_html` 表单 / `mp_pay` JSAPI / `direct` 直付）渲染，并凭 `attemptNo` 调 `GET /buyer/payment/cashier/attempt/{attemptNo}/status` 精准轮询单笔支付尝试终态。下单只走立即购买 `BUY_NOW`（`/checkout?skuId=&num=[&code=目的地]` → `/pay/<交易单号>?method=预选方式` → `/pay/result?sn=<交易单号>`）。登录前的拼图滑块与短信验证码同壳 `LOGIN` 场景、按 `uuid` 头关联。API 基址只经运行时配置 `NUXT_PUBLIC_BUYER_API_URL`，本机由 `dev.mjs up` 默认注入（亦可 `--ui=buyer-web` 点名）按 `ports.env`。支付宝电脑网站支付付款后回跳 `BASE_SETTING.staticPageAddress` + `/payDone`。
- 选卡与下单（WS11）：首页（hero 搜索联想、大洲页签与楼层 `app/utils/home-floors.ts`、多国与全球一排、页底信任条三条：付款后在线发码 / 退款原路退回 / 联系客服，格 = 封面 + 名称 + 起价）、`/esim`（搜索与按洲分组，关键词 / 分段 / 洲在查询串）、`/esim/[code]`、`/esim/[code]/[skuId]` 服务端渲染 + swr，数据只来自 K3（`app/services/destinations.ts` 是接口与展示口径的唯一出处：流量与天数文案、标签、天数分段、筛选、洲分组）；套餐详情的使用区域说明取 `/buyer/goods/liroam/usage-region` 原文。确认订单页按终端预选支付方式（建交易前拿不到壳 `support`），收银台对预选方式只自动调起一次（标签页 `sessionStorage`），从支付应用返回显示等待态。支付结果页先确认已付款，再按壳订单状态显示进度；逐张开卡进度依赖 K4（服务端 `cards?orderSn=` 过滤已就绪（WS5），卡投影的 `orderSn` 由 WS12 加），开关 `NUXT_PUBLIC_CARDS_BY_ORDER` 默认开，按订单取卡只认服务端过滤。订单详情只经 `services/orders.ts`、按订单取卡只经 `services/cards.ts`。`npm run test:ssr` 断言选卡页内容在 HTML 源码里（关 JS 可见）。
- 页面规格（买家站二轮 Batch 2）：字号只用 Tailwind 阶，金额三档 `text-3xl` / `2xl` / `xl`；容器宽度阶为窄流程 `max-w-xl`（支付、支付结果）、登录为默认版心 + PC 左品牌右表单分栏（稿 05，表单列 420px）、阅读 `max-w-3xl`（帮助、设备兼容）、结算 `max-w-5xl`；界面字符串不用「·」；目的地搜索只有 `DestinationSearch.vue` 一份（首页与 `/esim` 共用，页面里不直接写 `UInputMenu`）；`utils` 与 `composables` 的导出不得重名（自动导入会悄悄劫持）。`test/unit/page-spec.test.ts` 守着，细则见 `apps/buyer-web/design/README.md`「页面规格」。
- 帮助中心与 SEO（WS13）：内容只来自壳文章（`/buyer/other/article`），迁移 `*__help_article_categories.sql` 建固定 id 的「帮助中心」分类及子分类（设备兼容 / 安装与开卡 / 用量与加包 / 退款与售后 / 渠道订单认领 / 境外上网设置 / 常见问题），运营在后台「文章管理」发布正文；分类 id、话题图标、正文清洗与纯文本、设备清单解析只在 `app/services/help.ts`。`/help`（首页、`?category=` 分类列表、`?q=` 标题搜索）、`/help/devices`、`/help/[id]` 服务端渲染 + swr；未发布或不在帮助中心的文章 404。设备兼容一篇文章 = 一个品牌，每行「机型 | 支持情况 | 说明」，没有发布就只显示确认方法，不编机型。客服时间 / 电话 / 在线客服链接壳里没有设置项，走运行时配置 `NUXT_PUBLIC_SUPPORT_HOURS` / `_PHONE` / `_CHAT_URL`，未配不显示。SEO 只经 `app/composables/usePageSeo.ts`（标题、描述、canonical、Open Graph、JSON-LD：目的地页 Product + AggregateOffer、套餐页 Product + Offer、帮助页 FAQPage），站点名与描述在 `app/utils/site.ts`，对外地址只来自 `NUXT_SITE_URL`。`sitemap.xml` 由 `@nuxtjs/sitemap` 出，动态页来源 `server/api/__sitemap__/urls.ts`；`robots.txt` 由 `server/routes/robots.txt.ts` 出，拦 `routeRules` 里 `sitemap: false` 的账户与下单页。错误页 `app/error.vue`：404「页面不存在」、K1 关闭功能「该功能暂未开放」、其余（含 buyer-api 不可用时页面回 503）「网络不太稳定」可重试。壳文章分类树缓存在 Redis `{ARTICLE_CATEGORY}_` 且不过期，迁移后要删（`dev.mjs up` / `demo` 自动删）。
- 老买家 PC 端（WS2，切站前过渡）：读 `GET /buyer/liroam/features` 的 `buyerRoutes`（K1 契约），关掉的功能在顶栏、会员菜单、会员首页、右侧悬浮栏、商品详情与首页装修链接里都不出现，直达地址回首页；判定只在 `shop/lilishop-ui/buyer/src/utils/features.js`，取数与 60 秒缓存在 `composables/useFeatures.js`，接口失败按全开（金钱与数据接口由后端 91001 拦），收到 91001 即清缓存。平台首页默认是目的地楼层（`V202611290047__buyer_home_destination_floors.sql`，兜底页 `liroamPreset.js` 同值）。
<<<<<<< HEAD
- 我的卡与账户（WS12）：`/cards`（使用中 / 待安装 / 配送中 / 已结束，顶部到期提醒）、`/cards/[id]`（激活码与二维码、iPhone / 安卓分步、实名自报、实体卡物流、用量、套餐记录，以及按邮箱绑定状态提示二维码已同步发至邮箱或引导绑定）、`/cards/[id]/topup`（登记选卡意图后走立即购买）、`/cards/[id]/refund`（整卡或单个加包；渠道卡只能退本站加包；进度含 K6「退款中」）、`/orders`、`/orders/[sn]`（嵌卡）、`/account`（消息、地址、账号与安全［支持手机号与电子邮箱滑块发码绑定/换绑及登录密码设置］、认领渠道订单、我的佣金与提现，佣金只给分销员）；`/login` 验证码登录支持手机号或邮箱自动识别分流，密码登录支持手机号 / 邮箱 / 用户名；页脚默认展示已过审备案号 `鲁ICP备2026053558号-2`。用量条、剩余天数、流量不足（< 20%）、订单号、是否渠道卡都由卡投影 `CardViewProjector` 给出。iOS 一键安装只给 iOS 17.4+：`https://esimsetup.apple.com/esim_qrcode_provisioning?carddata=<LPA>`（Apple iOS 17.5 Release Notes · eSIM）。推广链接 `/?distributionId=` 进站先记下，登录后绑定壳分销员一次。退款单列表 `GET /buyer/liroam/refunds[?cardId=]` 由 WS6 提供，未上线时退款页只显示刚提交的那一单。
=======
- 我的卡与账户（WS12）：`/cards`（使用中 / 待安装 / 配送中 / 已结束，顶部到期提醒）、`/cards/[id]`（激活码与二维码、iPhone / 安卓分步、实名自报、实体卡物流、用量、套餐记录）、`/cards/[id]/topup`（登记选卡意图后走立即购买）、`/cards/[id]/refund`（整卡或单个加包；渠道卡只能退本站加包；进度含 K6「退款中」）、`/orders`、`/orders/[sn]`（嵌卡）、`/account`（消息、地址、账号与安全、认领渠道订单、我的佣金与提现，佣金只给分销员）。会员支持「手机号 + 电子邮箱」双通行标识（`li_member.email` + `uk_li_member_email`）：滑块核验后可发短信或邮箱验证码（`GET /buyer/common/email/{LOGIN|BIND_EMAIL|FIND_USER}/{email}`，底层由 `EmailUtilSmtpImplService` 对接 `smtp.qq.com:465` SSL 或 `LIROAM_MAIL_*` 环境变量覆盖），支持邮箱验证码免密登录（`POST /buyer/passport/member/emailLogin`，新邮箱自动建号）、密码登录（`findMember` 同时匹配手机号 / 邮箱 / 用户名）、已登录绑定/换绑邮箱（`POST /buyer/passport/member/bindEmail`）与补绑手机号（`POST /buyer/passport/member/bindMobile`）。当会员绑定了邮箱且 eSIM 交码完成（非实名拦截态）时，`liroam-ops` 的 `CardDeliveryEmails` 自动向绑定邮箱发送含套餐名、订单号、ICCID 尾号、内联二维码图片（`cid:esim-qr`）、LPA 激活码文本与 iOS 一键安装链接的 HTML 邮件，到期提醒 `ExpiryReminders` 同步发邮件，并记录 `lr_notification.email_status`（`NONE`/`SENT`/`FAILED`）。用量条、剩余天数、流量不足（< 20%）、订单号、是否渠道卡都由卡投影 `CardViewProjector` 给出。iOS 一键安装只给 iOS 17.4+：`https://esimsetup.apple.com/esim_qrcode_provisioning?carddata=<LPA>`（Apple iOS 17.5 Release Notes · eSIM）。推广链接 `/?distributionId=` 进站先记下，登录后绑定壳分销员一次。退款单列表 `GET /buyer/liroam/refunds[?cardId=]` 由 WS6 提供，未上线时退款页只显示刚提交的那一单。
>>>>>>> d1825974e (新增会员邮箱通行标识、QQ SMTP 发码底座与交码二维码邮件通知)
- 主题：只用浅色（关闭 color mode）；颜色只引 `shop/lilishop-ui/brand/theme.css` 的 `--lr-*`，`--ui-primary` → `--lr-primary`、`--ui-text` → `--lr-ink`，Tailwind 不另写色值；品牌闸 `scripts/brand.test.mjs` 扫描范围须含 `apps/buyer-web`（WS9 落地）。
- 国内可达性：图标本地打包，不走 Iconify 在线接口；`@nuxt/fonts` 关闭远程字体源，用系统字体栈（PingFang SC / Noto Sans SC 优先）。
- 目的地聚合（K3）：`GET /buyer/liroam/destinations?q=`、`GET /buyer/liroam/destinations/{code}/plans?form=&voice=&kyc=`，匿名可读、`Cache-Control: max-age=60`。唯一出口 `liroam-pricing` 的 `Destinations`：目的地 = 有在售新卡 SKU 的国家（`lr_usage_region`）与区域组 / 全球（`lr_region_group.kind`，携带按热门度排序的中文成员列表 `coveredRegions`）；在售 = LISTED、供应商可上架、含号码受 `sell.numbered_sku_enabled`、壳 SKU 审核通过且上架；价格只读 `li_goods_sku.price`（端口 `ShellSkuShelf`）；资费表运营商原始名经 `CarrierNames` 统一剥离批发侧 `(& ALL)` 等后缀并按大小写不敏感去重，响应（含 `/buyer/goods/liroam/usage-region` 各国 `networks`）不含任何供应商信息与批发标记。国家英文名与拼音在地区字典 `regions-zh.txt`，区域组别名在表里；热门目的地 `destination.hot_codes`（后台 `DestinationAdmin` + 管理端「旅行卡配置 › 目的地」维护区域组与热门排序）。无在售套餐的代码返回 `success=false`。国家页另带 `regionPlans`：覆盖该国的区域组 / 全球套餐按组分块，`plans` 仍只含绑在该国的套餐。

## 入口归位与功能开关（P8 WS1）

- **迭代门禁**：新开页/接口/菜单前先查 store `docs/feature-map.md` 与本节开关；能复用或只改开关/归位的不造平行入口；入库写清挂点与开关键（硬约束见 `AGENTS.md`「功能与开关」；口径同 store `docs/project-context.md` §5 与 `preferences.md`「统一出口与表面」）。
- 导航：自研页面挂底座顶栏（`R__liroam_menu.sql`，号段 `9100000000000000100–299` 按工作流分段，见脚本头）；「店铺」→「财务」、「日志」→「运维」、「关联管理」→「基础资料」，流水组进财务。
- 功能开关（`liroam-ops` 的 `ShellFeatures`）：`lr_shell_feature` + `lr_shell_feature_binding`（`MANAGER_MENU` / `STORE_MENU` / `BUYER_ROUTE` / `BUYER_API`），种子 `R__liroam_shell_features.sql`（重放不改运营选的开关，绑定按文件覆盖）。关闭 = 后台 / 商家菜单行整行移到 `lr_menu_parking`（连子孙、变空的分组一并移；打开移回；manager-api 启动时按开关再同步一次）+ buyer-api 前缀拦截（HTTP 200、`code=91001`「该功能暂未开放」，`ApiResult.FEATURE_DISABLED`）+ `GET /buyer/liroam/features` 匿名给已关的功能与买家路由名（老买家端 / 新站据此隐藏入口）。切换只许平台管理员，写 `lr_audit_log`。后台「设置 › 系统设置 › 功能开关」。
- 下单类型：交易购物车 `/buyer/trade/carts` 系列按壳购物车类型拦（绑定 `BUYER_CART_TYPE`：拼团、砍价归「营销活动」，积分归「积分商城」；参数 `cartType` / `way`，下单体里的 `way`），秒杀按加购 SKU 此刻的壳促销拦（`BUYER_PROMOTION`，读 `li_promotion_goods`），判定统一在 `ShellFeatures.blocksBuyer`；壳售后申请与投诉接口已拦。

## 多通道支付路由与拉卡拉聚合收单（已落地）

- 领域与收单隔离：前台支付方式（`WECHAT` / `ALIPAY` / `UNIONPAY` / `WALLET`）与底层收单通道（央行持牌一清机构拉卡拉 `LAKALA`、官方直连 `WECHAT_DIRECT` / `ALIPAY_DIRECT`、余额 `WALLET`、仅 dev/test 模拟 `MOCK`）解耦。路由与尝试单状态机在 `modules/liroam-payment`，拉卡拉 V3 协议（`LKLAPI-SHA256withRSA` 签名与 `.cer` 响应/通知强制验签、14 位 `channel_log_no`）仅限 `modules/liroam-payment-lakala`（`VendorNameScanTest` 守门）。
- 管理端管控：「设置 › 系统设置 › 支付通道与路由」（菜单 `9100000000000000250`，`views/liroam/payment/PaymentRouting.vue`）管理通道加密密钥（`lr_payment_channel_config.secret_cipher` AES-256-GCM 落库，前端只回掩码）、网关实时探针（`POST /probe`）、`PC` / `H5` / `WECHAT_MP` × 支付方式路由矩阵（`WECHAT_MP` 后端硬性拦截开启 `ALIPAY` 或 `UNIONPAY`）及支付/退款尝试流水检索；「财务 › 对账 › 日对账」支持按 `channelCode` 对账。
- 防掉单、防重付与原路退款：每次发起生成独立 `attempt_no`（`lr_payment_attempt`）；查询状态带 3 秒节流主动反查网关；订单取消/超时关单前先反查网关防误关已付单；关单后补付或多通道重复付自动写入 `lr_payment_refund_attempt` 触发原通道全额退回；售后原路退款强制锁定该订单唯一成功收款通道，绝不串通道。买家可见接口与三端界面零「拉卡拉 / lakala」字样。

## 微信小程序购买站（`liroam-miniprogram`，已落地）

- 独立仓库 `/mnt/c/Users/Administrator/Documents/liroam-miniprogram`（原生 WXML/WXSS + TypeScript + TDesign WeChat 1.13.0，WebView 渲染器兼容 `canvas 2d` 装卡图导出與 `rich-text`）：主包 3 Tab（`选卡` / `卡包` / `我的`）+ 三分包（`pkg-shop` / `pkg-card` / `pkg-user`）共 21 个页面，弃用上游 `lilishop-uniapp`。
- 统一账号与收银：免登录浏览全站目的地与套餐，下单/查卡时底部弹窗触发 `POST /buyer/liroam/mp/auth/session`（老客静默直登；新客签发 5 分钟一次性 Redis `sessionTicket` 后走微信手机号一键取号 `phone-login` 或滑块短信 `sms-login`，以手机号为唯一锚点归并 `li_member` 并同步写 `li_connect` `WECHAT_MP_OPEN_ID`）。小程序收银固定 `clientType=WECHAT_MP`、调 `POST /buyer/payment/cashier/launch`，自动适配直连 `wx.requestPayment`（`mp_pay`）与聚合收单半屏小程序 `wx.openEmbeddedMiniProgram`（`mp_embedded`，`wx889424d565967811`）；聚合通道收款时凭微信真实子单号 `acc_trade_no` 对接壳 `WechatMPServiceImpl` 完成小程序虚拟商品自动发货上报（功能开关 `mini-program` 已默认开启）。

## 工程方法

见 `.cursor/rules/cross-project-dev.mdc` 与知识库《跨项目开工约定》。
